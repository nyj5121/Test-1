package app.paperscan

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.MlKit
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 스캔 한 건 = filesDir/scans/<id>/ 폴더 (page_1.jpg ..., scan.pdf, text.txt) */
class ScanItem(val dir: File) {
    val id: String get() = dir.name
    val pages: List<File>
        get() = (dir.listFiles { f -> f.name.startsWith("page_") && f.name.endsWith(".jpg") } ?: emptyArray())
            .sortedBy { it.name.removePrefix("page_").removeSuffix(".jpg").toIntOrNull() ?: 0 }
    val pdf: File get() = File(dir, "scan.pdf")
    val textFile: File get() = File(dir, "text.txt")
    fun text(): String = if (textFile.exists()) textFile.readText() else ""
    fun title(): String {
        val d = runCatching { SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).parse(id) }.getOrNull()
        val t = if (d != null) SimpleDateFormat("M월 d일 HH:mm", Locale.KOREA).format(d) else id
        return "$t · ${pages.size}장"
    }
}

fun scansRoot(ctx: Context) = File(ctx.filesDir, "scans").apply { mkdirs() }
fun listScans(ctx: Context): List<ScanItem> =
    (scansRoot(ctx).listFiles { f -> f.isDirectory } ?: emptyArray()).sortedByDescending { it.name }.map { ScanItem(it) }

class MainActivity : ComponentActivity() {
    private lateinit var launcher: ActivityResultLauncher<IntentSenderRequest>
    private var refresh by mutableIntStateOf(0)
    private var busy by mutableStateOf("")
    private var openId by mutableStateOf<String?>(null)
    private var autoDir by mutableStateOf<File?>(null)
    private lateinit var camPerm: ActivityResultLauncher<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        launcher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
            if (r.resultCode == Activity.RESULT_OK) {
                val res = GmsDocumentScanningResult.fromActivityResultIntent(r.data)
                if (res != null) importResult(res)
            }
        }
        recoverUnfinished()
        camPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) startAuto() else toast("카메라 권한이 필요해요")
        }
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF1E5BD8))) {
                Surface(Modifier.fillMaxSize()) {
                    val ctx = this
                    @Suppress("UNUSED_EXPRESSION") refresh
                    val cur = openId?.let { id -> File(scansRoot(ctx), id).takeIf { it.exists() }?.let { ScanItem(it) } }
                    Box(Modifier.fillMaxSize().systemBarsPadding()) {
                        val ad = autoDir
                        if (ad != null) AutoScanScreen(ctx, ad) { n -> finishAuto(ad, n) }
                        else if (cur == null) Home() else Detail(cur)
                        if (busy.isNotEmpty()) {
                            Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color(0xCC000000)) {
                                Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = androidx.compose.ui.graphics.Color.White)
                                    Spacer(Modifier.height(16.dp))
                                    Text(busy, color = androidx.compose.ui.graphics.Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun startScan() {
        val opts = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(30)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG, GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(opts).getStartScanIntent(this)
            .addOnSuccessListener { launcher.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { toast("스캐너를 열 수 없어요: ${it.message}") }
    }

    /** 앱이 중간에 꺼져서 PDF나 텍스트가 안 만들어진 스캔을 찾아 마저 만든다 */
    private fun recoverUnfinished() {
        Thread {
            listScans(this).forEach { s ->
                File(s.dir, "tmp.jpg").delete()
                if (s.pages.isEmpty()) { s.dir.deleteRecursively(); return@forEach }
                if (!s.pdf.exists() || !s.textFile.exists()) {
                    runCatching { finalizeScan(s.dir, !s.pdf.exists()) }
                }
            }
            runOnUiThread { refresh++ }
        }.start()
    }

    private fun startAuto() {
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            camPerm.launch(android.Manifest.permission.CAMERA); return
        }
        val id = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        autoDir = File(scansRoot(this), id).apply { mkdirs() }
    }

    private fun finishAuto(dir: File, n: Int) {
        autoDir = null
        if (n == 0) { dir.deleteRecursively(); return }
        busy = "PDF 만들고 글자를 읽는 중..."
        Thread {
            try { finalizeScan(dir, true) ; runOnUiThread { openId = dir.name; refresh++ } }
            catch (e: Exception) { runOnUiThread { toast("저장 실패: ${e.message}") } }
            finally { runOnUiThread { busy = "" } }
        }.start()
    }

    /** PDF(필요하면 직접 만들고)와 글자 인식 결과 text.txt 를 만든다 */
    private fun finalizeScan(dir: File, makePdf: Boolean) {
        val item = ScanItem(dir)
        if (makePdf) buildPdf(item.pages, item.pdf)
        val rec = TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        val sb = StringBuilder()
        val pages = item.pages
        pages.forEachIndexed { i, f ->
            runCatching {
                val r = Tasks.await(rec.process(InputImage.fromFilePath(this, Uri.fromFile(f))))
                if (pages.size > 1) sb.append("[${i + 1}쪽]\n")
                sb.append(r.text.trim()).append("\n\n")
            }
        }
        item.textFile.writeText(sb.toString().trim())
    }

    /** 스캔 결과를 앱 폴더로 복사하고 글자를 인식해 text.txt로 저장 */
    private fun importResult(res: GmsDocumentScanningResult) {
        busy = "저장하고 글자를 읽는 중..."
        Thread {
            try {
                val id = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val dir = File(scansRoot(this), id).apply { mkdirs() }
                val pages = res.pages ?: emptyList()
                pages.forEachIndexed { i, p ->
                    contentResolver.openInputStream(p.imageUri)?.use { ins ->
                        File(dir, "page_${i + 1}.jpg").outputStream().use { ins.copyTo(it) }
                    }
                }
                res.pdf?.uri?.let { u ->
                    contentResolver.openInputStream(u)?.use { ins ->
                        File(dir, "scan.pdf").outputStream().use { ins.copyTo(it) }
                    }
                }
                finalizeScan(dir, false)
                runOnUiThread { openId = id; refresh++ }
            } catch (e: Exception) {
                runOnUiThread { toast("저장 실패: ${e.message}") }
            } finally {
                runOnUiThread { busy = "" }
            }
        }.start()
    }

    private fun uriFor(f: File) = FileProvider.getUriForFile(this, "$packageName.files", f)

    private fun shareFiles(files: List<File>, mime: String) {
        if (files.isEmpty()) { toast("공유할 파일이 없어요"); return }
        val uris = ArrayList(files.map { uriFor(it) })
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        i.type = mime
        i.clipData = ClipData.newRawUri("scan", uris[0]).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, "공유"))
    }

    private fun shareText(t: String) {
        if (t.isBlank()) { toast("텍스트가 비어 있어요"); return }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), "텍스트 공유"))
    }

    /** 다운로드/종이스캔/<id>/ 로 복사해 파일 앱과 PC에서도 바로 보이게 한다 */
    private fun saveToDownloads(item: ScanItem) {
        busy = "다운로드 폴더에 저장 중..."
        Thread {
            var n = 0
            item.dir.listFiles()?.forEach { f ->
                val mime = when (f.extension) { "jpg" -> "image/jpeg"; "pdf" -> "application/pdf"; else -> "text/plain" }
                val v = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, "${item.id}_${f.name}")
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, "Download/종이스캔")
                }
                val u = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
                if (u != null) { contentResolver.openOutputStream(u)?.use { o -> f.inputStream().use { it.copyTo(o) } }; n++ }
            }
            runOnUiThread { busy = ""; toast("다운로드/종이스캔 폴더에 ${n}개 저장했어요") }
        }.start()
    }

    @Composable
    private fun Home() {
        val items = remember(refresh) { listScans(this) }
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text("종이스캔", style = MaterialTheme.typography.headlineMedium)
            Text("종이를 찍으면 사진·PDF·텍스트로 만들어 드려요", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(16.dp))
            Button(onClick = { startAuto() }, Modifier.fillMaxWidth().height(72.dp)) { Text("연속 자동 스캔 시작", style = MaterialTheme.typography.titleLarge) }
            Text("한 번 누르면 끝! 새 종이를 카메라에 대기만 하면 알아서 찍혀요", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { startScan() }, Modifier.fillMaxWidth()) { Text("수동 스캔 / 갤러리 사진 가져오기") }
            Spacer(Modifier.height(16.dp))
            if (items.isEmpty()) Text("아직 스캔한 게 없어요")
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items) { s ->
                    Card(Modifier.fillMaxWidth().clickable { openId = s.id }) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            thumb(s.pages.firstOrNull(), 64)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(s.title(), style = MaterialTheme.typography.titleMedium)
                                Text(s.text().lineSequence().firstOrNull { it.isNotBlank() && !it.startsWith("[") } ?: "(글자 없음)", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun thumb(f: File?, dp: Int) {
        val bmp = remember(f?.path) { f?.let { decode(it, 400) } }
        if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.size(dp.dp))
        else Spacer(Modifier.size(dp.dp))
    }

    private fun decode(f: File, max: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var s = 1
        while (o.outWidth / s > max * 2 || o.outHeight / s > max * 2) s *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
    }

    @Composable
    private fun Detail(item: ScanItem) {
        BackHandler { openId = null }
        var text by remember(item.id) { mutableStateOf(item.text()) }
        var confirmDel by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { openId = null }) { Text("← 목록") }
                Text(item.title(), style = MaterialTheme.typography.titleLarge)
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(item.pages) { thumb(it, 140) } }
            Button(onClick = { shareFiles(item.dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: emptyList(), "*/*") }, Modifier.fillMaxWidth()) { Text("전부 공유 (사진+PDF+텍스트) → Claude에게") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { shareFiles(item.pages, "image/jpeg") }, Modifier.weight(1f)) { Text("사진 공유") }
                OutlinedButton(onClick = { shareFiles(listOf(item.pdf).filter { it.exists() }, "application/pdf") }, Modifier.weight(1f)) { Text("PDF 공유") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { shareText(text) }, Modifier.weight(1f)) { Text("텍스트 공유") }
                OutlinedButton(onClick = {
                    (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("scan", text)); toast("복사했어요")
                }, Modifier.weight(1f)) { Text("텍스트 복사") }
            }
            OutlinedButton(onClick = { saveToDownloads(item) }, Modifier.fillMaxWidth()) { Text("다운로드 폴더에 저장") }
            Text("인식된 텍스트 (고칠 수 있어요)", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(text, { text = it; item.textFile.writeText(it) }, Modifier.fillMaxWidth().heightIn(min = 200.dp))
            TextButton(onClick = { confirmDel = true }) { Text("이 스캔 삭제", color = MaterialTheme.colorScheme.error) }
        }
        if (confirmDel) AlertDialog(
            onDismissRequest = { confirmDel = false },
            title = { Text("삭제할까요?") },
            confirmButton = { TextButton(onClick = { confirmDel = false; item.dir.deleteRecursively(); openId = null; refresh++ }) { Text("삭제") } },
            dismissButton = { TextButton(onClick = { confirmDel = false }) { Text("취소") } }
        )
    }
}
