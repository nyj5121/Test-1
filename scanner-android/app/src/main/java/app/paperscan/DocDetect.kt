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
        val total = gray.width().toDouble() * gray.height()
        val blur = Mat()
        Imgproc.GaussianBlur(gray, blur, Size(5.0, 5.0), 0.0)
        val masks = ArrayList<Mat>()
        val edges = Mat()
        Imgproc.Canny(blur, edges, 40.0, 120.0)
        Imgproc.dilate(edges, edges, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0)))
        masks.add(edges)
        val otsu = Mat()
        Imgproc.threshold(blur, otsu, 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
        Imgproc.morphologyEx(otsu, otsu, Imgproc.MORPH_CLOSE, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(9.0, 9.0)))
        masks.add(otsu)
        var best: Array<Point>? = null
        var bestArea = total * 0.2
        for (m in masks) {
            val contours = ArrayList<MatOfPoint>()
            Imgproc.findContours(m.clone(), contours, Mat(), Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
            for (c in contours) {
                val area = Imgproc.contourArea(c)
                if (area < bestArea) continue
                val c2f = MatOfPoint2f(*c.toArray())
                val approx = MatOfPoint2f()
                Imgproc.approxPolyDP(c2f, approx, 0.02 * Imgproc.arcLength(c2f, true), true)
                if (approx.total() == 4L && Imgproc.isContourConvex(MatOfPoint(*approx.toArray()))) {
                    val q = orderCorners(approx.toList())
                    // 화면 전체 테두리를 잡은 경우는 종이가 아님
                    if (area > total * 0.97) continue
                    best = q; bestArea = area
                }
            }
        }
        return best
    }

    /** quad 영역을 w x h 로 펴서 반환 */
    fun warp(src: Mat, q: Array<Point>, w: Int, h: Int): Mat {
        val from = MatOfPoint2f(*q)
        val to = MatOfPoint2f(Point(0.0, 0.0), Point(w - 1.0, 0.0), Point(w - 1.0, h - 1.0), Point(0.0, h - 1.0))
        val m = Imgproc.getPerspectiveTransform(from, to)
        val out = Mat()
        Imgproc.warpPerspective(src, out, m, Size(w.toDouble(), h.toDouble()), Imgproc.INTER_CUBIC)
        return out
    }

    /** 쪽 구분용 작은 지문(48x64 회색) */
    fun signature(gray: Mat, q: Array<Point>?): Mat {
        val sig = Mat()
        if (q != null) {
            val w = warp(gray, q, 48, 64)
            w.copyTo(sig); w.release()
        } else {
            Imgproc.resize(gray, sig, Size(48.0, 64.0), 0.0, 0.0, Imgproc.INTER_AREA)
        }
        return sig
    }

    fun diff(a: Mat, b: Mat): Double {
        val d = Mat()
        Core.absdiff(a, b, d)
        val v = Core.mean(d).`val`[0]
        d.release()
        return v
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
        if (q == null) return bmp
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
