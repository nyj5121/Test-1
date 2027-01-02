package app.paperscan

import android.graphics.Bitmap
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.max

/** 종이 모서리 찾기, 반듯하게 펴기, 쪽 구분용 지문 */
object DocDetect {
    private var ready = false
    fun init(): Boolean {
        if (!ready) ready = OpenCVLoader.initLocal()
        return ready
    }

    private fun orderCorners(p: List<Point>): Array<Point> {
        val tl = p.minByOrNull { it.x + it.y }!!
        val br = p.maxByOrNull { it.x + it.y }!!
        val tr = p.maxByOrNull { it.x - it.y }!!
        val bl = p.minByOrNull { it.x - it.y }!!
        return arrayOf(tl, tr, br, bl)
    }

    /** 회색 영상에서 가장 큰 사각형(종이)을 찾는다. 없으면 null. 좌표는 입력 영상 기준 */
    fun findQuad(gray: Mat): Array<Point>? {
        val tmp = ArrayList<Mat>()
        fun <T : Mat> T.t(): T { tmp.add(this as Mat); return this }
        try {
            val total = gray.width().toDouble() * gray.height()
            val blur = Mat().t()
            Imgproc.GaussianBlur(gray, blur, Size(5.0, 5.0), 0.0)
            val masks = ArrayList<Mat>()
            // 1) 윤곽선
            val edges = Mat().t()
            Imgproc.Canny(blur, edges, 40.0, 120.0)
            Imgproc.dilate(edges, edges, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0)).t())
            masks.add(edges)
            // 2) 밝은 곳/어두운 곳 나누기
            val otsu = Mat().t()
            Imgproc.threshold(blur, otsu, 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
            Imgproc.morphologyEx(otsu, otsu, Imgproc.MORPH_CLOSE, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(9.0, 9.0)).t())
            masks.add(otsu)
            // 3) 주변보다 살짝 밝은 곳(흰 책상 위 흰 종이)
            val bg = Mat().t()
            Imgproc.GaussianBlur(gray, bg, Size(), 40.0)
            val d = Mat().t()
            Core.subtract(blur, bg, d)
            val bright = Mat().t()
            Imgproc.threshold(d, bright, 8.0, 255.0, Imgproc.THRESH_BINARY)
            Imgproc.morphologyEx(bright, bright, Imgproc.MORPH_CLOSE, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(15.0, 15.0)).t())
            masks.add(bright)

            var best: Array<Point>? = null
            var bestArea = total * 0.2
            for (m in masks) {
                val contours = ArrayList<MatOfPoint>()
                val work = m.clone().t()
                val hier = Mat().t()
                Imgproc.findContours(work, contours, hier, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
                for (c in contours) {
                    val area = Imgproc.contourArea(c)
                    if (area >= bestArea && area <= total * 0.97) {
                        val c2f = MatOfPoint2f(*c.toArray()); tmp.add(c2f)
                        val approx = MatOfPoint2f(); tmp.add(approx)
                        Imgproc.approxPolyDP(c2f, approx, 0.02 * Imgproc.arcLength(c2f, true), true)
                        if (approx.total() == 4L) {
                            val mp = MatOfPoint(*approx.toArray()); tmp.add(mp)
                            if (Imgproc.isContourConvex(mp)) { best = orderCorners(approx.toList()); bestArea = area }
                        }
                    }
                    c.release()
                }
            }
            return best
        } finally {
            tmp.forEach { it.release() }
        }
    }

    fun quadArea(q: Array<Point>): Double {
        var s = 0.0
        for (i in 0 until 4) { val a = q[i]; val b = q[(i + 1) % 4]; s += a.x * b.y - b.x * a.y }
        return kotlin.math.abs(s) / 2
    }

    /** 두 quad의 모서리가 가장 많이 움직인 거리(픽셀) */
    fun quadShift(a: Array<Point>, b: Array<Point>): Double {
        var m = 0.0
        for (i in 0 until 4) m = max(m, max(kotlin.math.abs(a[i].x - b[i].x), kotlin.math.abs(a[i].y - b[i].y)))
        return m
    }

    /** 움직임 판정용: 64픽셀 너비로 줄여 흐리게 하고 평균 밝기를 뺀 영상 */
    fun motionThumb(gray: Mat): Mat {
        val s = Mat()
        val h = (64.0 * gray.height() / gray.width()).toInt().coerceAtLeast(8)
        Imgproc.resize(gray, s, Size(64.0, h.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        Imgproc.GaussianBlur(s, s, Size(), 1.5)
        val f = Mat()
        s.convertTo(f, CvType.CV_32F)
        s.release()
        Core.subtract(f, Core.mean(f), f)
        return f
    }

    fun diff(a: Mat, b: Mat): Double {
        val d = Mat()
        Core.absdiff(a, b, d)
        val v = Core.mean(d).`val`[0]
        d.release()
        return v
    }

    /** 쪽 구분용 지문: 종이 안쪽만 42x54로 줄여 흐리게 하고 밝기를 맞춘 값(조명·자리 흔들림에 둔함) */
    fun signature(gray: Mat, q: Array<Point>?): Mat {
        val g = Mat()
        if (q != null) {
            val w = warp(gray, q, 100, 128)
            val inner = w.submat(Rect(8, 10, 84, 108))
            Imgproc.resize(inner, g, Size(42.0, 54.0), 0.0, 0.0, Imgproc.INTER_AREA)
            inner.release(); w.release()
        } else {
            Imgproc.resize(gray, g, Size(42.0, 54.0), 0.0, 0.0, Imgproc.INTER_AREA)
        }
        Imgproc.GaussianBlur(g, g, Size(), 1.5)
        val f = Mat()
        g.convertTo(f, CvType.CV_32F)
        g.release()
        val mean = MatOfDouble(); val sd = MatOfDouble()
        Core.meanStdDev(f, mean, sd)
        Core.subtract(f, Scalar(mean.toArray()[0]), f)
        Core.multiply(f, Scalar(1.0 / (sd.toArray()[0] + 1e-3)), f)
        mean.release(); sd.release()
        return f
    }

    /** 새 장으로 볼 기준. 같은 장은 0.3 아래, 다른 장은 0.6 위로 나왔다(합성 시험) */
    const val NEW_PAGE = 0.42

    /** quad 영역을 w x h 로 펴서 반환 */
    fun warp(src: Mat, q: Array<Point>, w: Int, h: Int): Mat {
        val from = MatOfPoint2f(*q)
        val to = MatOfPoint2f(Point(0.0, 0.0), Point(w - 1.0, 0.0), Point(w - 1.0, h - 1.0), Point(0.0, h - 1.0))
        val m = Imgproc.getPerspectiveTransform(from, to)
        val out = Mat()
        Imgproc.warpPerspective(src, out, m, Size(w.toDouble(), h.toDouble()), Imgproc.INTER_CUBIC)
        return out
    }

    /** 찍은 사진에서 종이를 찾아 반듯하게 편 비트맵을 돌려준다(못 찾으면 원본) */
    fun crop(bmp: Bitmap): Bitmap {
        val rgba = Mat()
        Utils.bitmapToMat(bmp, rgba)
        val gray = Mat()
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
        val scale = 900.0 / max(gray.width(), gray.height())
        val small = Mat()
        Imgproc.resize(gray, small, Size(), scale, scale, Imgproc.INTER_AREA)
        val q = findQuad(small)
        // 종이가 화면의 30%도 안 되면 종이가 아니라 다른 물체일 수 있으니 자르지 않는다
        if (q == null || quadArea(q) < 0.3 * small.width() * small.height()) return bmp
        val big = Array(4) { Point(q[it].x / scale, q[it].y / scale) }
        var w = max(hypot(big[1].x - big[0].x, big[1].y - big[0].y), hypot(big[2].x - big[3].x, big[2].y - big[3].y))
        var h = max(hypot(big[3].x - big[0].x, big[3].y - big[0].y), hypot(big[2].x - big[1].x, big[2].y - big[1].y))
        val k = 2400.0 / max(w, h)
        if (k < 1) { w *= k; h *= k }
        val out = warp(rgba, big, w.toInt().coerceAtLeast(16), h.toInt().coerceAtLeast(16))
        val res = Bitmap.createBitmap(out.width(), out.height(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(out, res)
        return res
    }
}
