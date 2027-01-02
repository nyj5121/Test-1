package app.paperscan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfDocument
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.HapticFeedbackConstants
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.LifecycleOwner
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.core.Core
import org.opencv.core.MatOfDouble
import org.opencv.imgproc.Imgproc
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** 사진 파일을 EXIF 회전 반영해서 읽기 */
fun readUpright(f: File, maxSide: Int = 3200): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, o)
    var s = 1
    while (o.outWidth / s > maxSide || o.outHeight / s > maxSide) s *= 2
    val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
    val deg = when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    return if (deg == 0f) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg) }, true)
}

/** 쪽 사진들로 PDF 만들기(쪽 가로 595pt) */
fun buildPdf(pages: List<File>, out: File) {
    val doc = PdfDocument()
    pages.forEachIndexed { i, f ->
        val b = readUpright(f, 1800) ?: return@forEachIndexed
        val h = (595f * b.height / b.width).toInt()
        val pg = doc.startPage(PdfDocument.PageInfo.Builder(595, h, i + 1).create())
        pg.canvas.drawBitmap(b, null, android.graphics.Rect(0, 0, 595, h), null)
        doc.finishPage(pg)
        b.recycle()
    }
    out.outputStream().use { doc.writeTo(it) }
    doc.close()
}

/** 연속 자동 스캔 화면: 카메라를 새 종이에 가져다 대면 알아서 찍혀 쌓인다 */
@Composable
fun AutoScanScreen(ctx: Context, dir: File, onDone: (Int) -> Unit) {
    val owner = ctx as LifecycleOwner
    var count by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("종이를 카메라에 보여 주세요") }
    var flash by remember { mutableStateOf(false) }
    val exec = remember { Executors.newSingleThreadExecutor() }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build() }
    val busy = remember { AtomicBoolean(false) }
    val dropSig = remember { AtomicBoolean(false) }   // 취소했으니 직전 장 기억을 지운다
    val adoptSig = remember { AtomicBoolean(false) }  // 수동 촬영한 장을 "이미 찍은 장"으로 기억한다
    val tone = remember { ToneGenerator(AudioManager.STREAM_MUSIC, 80) }
    val view = remember { PreviewView(ctx).apply { keepScreenOn = true } }

    fun shoot() {
        if (!busy.compareAndSet(false, true)) return
        status = "찍는 중... 가만히 계세요"
        val tmp = File(dir, "tmp.jpg")
        capture.takePicture(ImageCapture.OutputFileOptions.Builder(tmp).build(), exec, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                try {
                    val b = readUpright(tmp)
                    if (b != null) {
                        val c = DocDetect.crop(b)
                        val n = (dir.listFiles { f -> f.name.startsWith("page_") }?.size ?: 0) + 1
                        File(dir, "page_$n.jpg").outputStream().use { c.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                        count = n
                        status = "✓ ${n}장 저장됨 - 다음 장을 보여 주세요"
                        tone.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
                        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    }
                } catch (e: Exception) {
                    status = "저장 실패: ${e.message}"
                } finally {
                    tmp.delete()
                    // 바로 다시 찍히지 않도록 잠깐 쉰다
                    Thread.sleep(1200)
                    busy.set(false)
                }
            }
            override fun onError(e: ImageCaptureException) { status = "촬영 실패: ${e.message}"; busy.set(false) }
        })
    }

    DisposableEffect(Unit) {
        DocDetect.init()
        val provider = ProcessCameraProvider.getInstance(ctx)
        var prevThumb: Mat? = null
        var prevQuad: Array<org.opencv.core.Point>? = null
        var lastSig: Mat? = null
        var stable = 0
        var lastAt = 0L
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        analysis.setAnalyzer(exec) { img ->
            val mats = ArrayList<Mat>()
            try {
                val now = System.currentTimeMillis()
                if (busy.get() || now - lastAt < 100) return@setAnalyzer   // 초당 10번 정도만 본다
                lastAt = now
                val pl = img.planes[0]
                val buf = pl.buffer
                val bytes = ByteArray(buf.remaining()); buf.get(bytes)
                val full = Mat(img.height, pl.rowStride, org.opencv.core.CvType.CV_8UC1).also { mats.add(it) }
                full.put(0, 0, bytes)
                val gray = full.submat(0, img.height, 0, img.width).also { mats.add(it) }
                val small = Mat().also { mats.add(it) }
                val sc = 320.0 / img.width
                Imgproc.resize(gray, small, Size(), sc, sc, Imgproc.INTER_AREA)

                val q = DocDetect.findQuad(small)
                val thumb = DocDetect.motionThumb(small)
                // 멈췄는지: 종이가 보이면 모서리가 거의 안 움직였는지, 안 보이면 화면이 거의 안 변했는지
                val pq = prevQuad; val pt = prevThumb
                val still = if (q != null && pq != null) DocDetect.quadShift(q, pq) < 4.0
                            else if (q == null && pq == null && pt != null && pt.size() == thumb.size()) DocDetect.diff(pt, thumb) < 2.5
                            else false
                pt?.release(); prevThumb = thumb; prevQuad = q
                stable = if (still) stable + 1 else 0
                if (stable < 5) {
                    status = if (q == null) "종이를 카메라에 보여 주세요" else "종이 인식됨 - 잠깐 가만히..."
                    return@setAnalyzer
                }
                // 종이가 안 잡혀도 화면에 내용이 있으면(표면이 균일하지 않으면) 전체 화면을 한 장으로 본다
                if (q == null) {
                    val mean = MatOfDouble().also { mats.add(it) }; val sd = MatOfDouble().also { mats.add(it) }
                    Core.meanStdDev(small, mean, sd)
                    if (sd.toArray()[0] < 25.0) { status = "종이를 카메라에 보여 주세요"; return@setAnalyzer }
                }
                val sig = DocDetect.signature(small, q)
                if (dropSig.getAndSet(false)) { lastSig?.release(); lastSig = null }
                if (adoptSig.getAndSet(false)) { lastSig?.release(); lastSig = sig; return@setAnalyzer }
                val ls = lastSig
                if (ls == null || DocDetect.diff(ls, sig) > DocDetect.NEW_PAGE) {
                    ls?.release()
                    lastSig = sig
                    shoot()
                } else {
                    sig.release()
                    status = "✓ ${count}장 저장됨 - 다음 장을 보여 주세요"
                }
            } catch (e: Exception) {
                status = "오류: ${e.message}"
            } finally {
                mats.forEach { it.release() }
                img.close()
            }
        }
        provider.addListener({
            val p = provider.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
            p.unbindAll()
            p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture, analysis)
        }, ContextCompat.getMainExecutor(ctx))
        onDispose { runCatching { provider.get().unbindAll() }; tone.release(); exec.shutdown() }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ view }, Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color(0x99000000)).padding(12.dp)) {
            Text("${count}장", color = Color.White, style = MaterialTheme.typography.headlineSmall)
            Text(status, color = Color.White)
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99000000)).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { adoptSig.set(true); shoot() }, Modifier.weight(1f)) { Text("수동 촬영", color = Color.White) }
            OutlinedButton(onClick = {
                val last = File(dir, "page_$count.jpg")
                if (count > 0 && last.delete()) { count -= 1; dropSig.set(true); status = "마지막 장을 취소했어요" }
            }, Modifier.weight(1f)) { Text("↩ 취소", color = Color.White) }
            Button(onClick = { onDone(count) }, Modifier.weight(1f)) { Text("완료") }
        }
    }
}
