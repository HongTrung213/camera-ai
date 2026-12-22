package com.trunks.cameraai.imaging

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

data class Corner(val x: Float, val y: Float)

/** Page corners relative to the image, 0..1, clockwise from the top left. */
data class Quad(val topLeft: Corner, val topRight: Corner, val bottomRight: Corner, val bottomLeft: Corner) {
    val corners get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    companion object {
        val INSET = Quad(Corner(.05f, .05f), Corner(.95f, .05f), Corner(.95f, .95f), Corner(.05f, .95f))
        fun of(c: List<Corner>) = Quad(c[0], c[1], c[2], c[3])
    }
}

enum class ScanStyle { ORIGINAL, COLOR, GRAY, BLACK_WHITE }

object DocumentScanner {
    /** Finds the page, or returns null when nothing in the picture looks like one. */
    fun findPage(rgb: Mat): Quad? {
        val small = shrink(rgb, 640)
        val smooth = Mat()
        Imgproc.GaussianBlur(small, smooth, Size(5.0, 5.0), 0.0)
        val planes = ArrayList<Mat>()
        Core.split(smooth, planes)
        val gray = Mat()
        Imgproc.cvtColor(smooth, gray, Imgproc.COLOR_RGB2GRAY)
        planes += gray

        val area = small.cols().toDouble() * small.rows()
        var best: Array<Point>? = null
        var bestScore = 0.0
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
        val mask = Mat()
        for (plane in planes) {
            for (attempt in 0..2) {
                when (attempt) {
                    0 -> { Imgproc.Canny(plane, mask, 30.0, 90.0); Imgproc.dilate(mask, mask, kernel) }
                    1 -> { Imgproc.Canny(plane, mask, 75.0, 200.0); Imgproc.dilate(mask, mask, kernel) }
                    else -> {
                        Imgproc.threshold(plane, mask, 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
                        Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, kernel)
                    }
                }
                val contours = ArrayList<MatOfPoint>()
                Imgproc.findContours(mask, contours, Mat(), Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
                for (contour in contours) {
                    val quad = asQuad(contour, area) ?: continue
                    val score = score(quad, area, small.cols(), small.rows())
                    if (score > bestScore) { bestScore = score; best = quad }
                }
                contours.forEach { it.release() }
            }
        }
        val w = small.cols().toFloat()
        val h = small.rows().toFloat()
        (planes + listOf(small, smooth, kernel, mask)).forEach { it.release() }
        return best?.let { q -> Quad.of(tighten(sortCorners(q)).map { Corner((it.x / w).toFloat(), (it.y / h).toFloat()) }) }
    }

    private fun asQuad(contour: MatOfPoint, area: Double): Array<Point>? {
        if (Imgproc.contourArea(contour) < area * 0.12) return null
        val curve = MatOfPoint2f(*contour.toArray())
        val approx = MatOfPoint2f()
        Imgproc.approxPolyDP(curve, approx, 0.02 * Imgproc.arcLength(curve, true), true)
        val points = approx.toArray()
        curve.release()
        approx.release()
        return points.takeIf { it.size == 4 && Imgproc.isContourConvex(MatOfPoint(*it)) }
    }

    private fun score(q: Array<Point>, area: Double, w: Int, h: Int): Double {
        var worst = 0.0
        for (i in 0..3) {
            val a = q[(i + 3) % 4]; val b = q[i]; val c = q[(i + 1) % 4]
            val dot = (a.x - b.x) * (c.x - b.x) + (a.y - b.y) * (c.y - b.y)
            worst = max(worst, abs(dot / (dist(a, b) * dist(c, b) + 1e-6)))
        }
        if (worst > 0.6) return 0.0
        // The picture's own border is not a page.
        val onBorder = q.count { (it.x < 4 || it.x > w - 5) && (it.y < 4 || it.y > h - 5) }
        if (onBorder >= 3) return 0.0
        return Imgproc.contourArea(MatOfPoint(*q)) / area * (1 - worst * 0.5)
    }

    private fun sortCorners(q: Array<Point>): List<Point> {
        val cx = q.sumOf { it.x } / 4
        val cy = q.sumOf { it.y } / 4
        val around = q.sortedBy { kotlin.math.atan2(it.y - cy, it.x - cx) }
        val first = around.indices.minBy { around[it].x + around[it].y }
        return List(4) { around[(first + it) % 4] }
    }

    /** The widened edge lines put the outline just outside the page, so pull it in to keep the table out. */
    private fun tighten(q: List<Point>): List<Point> {
        val cx = q.sumOf { it.x } / 4
        val cy = q.sumOf { it.y } / 4
        return q.map { p ->
            val d = hypot(p.x - cx, p.y - cy).coerceAtLeast(1.0)
            Point(p.x - (p.x - cx) / d * 3.5, p.y - (p.y - cy) / d * 3.5)
        }
    }

    /** Cuts the page out and straightens it. */
    fun flatten(rgb: Mat, quad: Quad, maxSide: Int = 3500): Mat {
        val p = quad.corners.map { Point(it.x.toDouble() * rgb.cols(), it.y.toDouble() * rgb.rows()) }
        var w = max(dist(p[0], p[1]), dist(p[3], p[2])).coerceAtLeast(16.0)
        var h = max(dist(p[0], p[3]), dist(p[1], p[2])).coerceAtLeast(16.0)
        val scale = (maxSide / max(w, h)).coerceAtMost(1.0)
        w = (w * scale).roundToInt().toDouble()
        h = (h * scale).roundToInt().toDouble()
        val from = MatOfPoint2f(*p.toTypedArray())
        val to = MatOfPoint2f(Point(0.0, 0.0), Point(w, 0.0), Point(w, h), Point(0.0, h))
        val m = Imgproc.getPerspectiveTransform(from, to)
        val out = Mat()
        Imgproc.warpPerspective(rgb, out, m, Size(w, h), Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE)
        listOf(from, to, m).forEach { it.release() }
        return out
    }

    /** Returns a new RGB image with shadows removed and the paper turned white. */
    fun enhance(page: Mat, style: ScanStyle): Mat {
        if (style == ScanStyle.ORIGINAL) return page.clone()
        val src = if (style == ScanStyle.COLOR) page.clone()
        else Mat().also { Imgproc.cvtColor(page, it, Imgproc.COLOR_RGB2GRAY) }
        val flat = removeShading(src)
        src.release()
        val out = Mat()
        when (style) {
            ScanStyle.BLACK_WHITE -> {
                val smooth = Mat()
                Imgproc.GaussianBlur(flat, smooth, Size(3.0, 3.0), 0.0)
                val block = (max(page.cols(), page.rows()) / 40).coerceAtLeast(15) or 1
                Imgproc.adaptiveThreshold(smooth, flat, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, block, 15.0)
                smooth.release()
                Imgproc.cvtColor(flat, out, Imgproc.COLOR_GRAY2RGB)
            }
            else -> {
                // Pull near-white up to white and deepen the ink.
                flat.convertTo(flat, -1, 1.35, -75.0)
                if (style == ScanStyle.GRAY) Imgproc.cvtColor(flat, out, Imgproc.COLOR_GRAY2RGB) else flat.copyTo(out)
            }
        }
        flat.release()
        return out
    }

    private fun removeShading(src: Mat): Mat {
        // The paper colour changes slowly, so a small copy is enough to estimate it.
        val small = shrink(src, 400)
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(13.0, 13.0))
        Imgproc.dilate(small, small, kernel)
        Imgproc.medianBlur(small, small, 21)
        val paper = Mat()
        Imgproc.resize(small, paper, src.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        Core.max(paper, Scalar.all(40.0), paper)
        val out = Mat()
        Core.divide(src, paper, out, 255.0, CvType.CV_8U)
        listOf(small, kernel, paper).forEach { it.release() }
        return out
    }

    private fun dist(a: Point, b: Point) = hypot(a.x - b.x, a.y - b.y)
}
