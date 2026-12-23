package com.trunks.cameraai.imaging

import kotlin.math.abs
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfFloat
import org.opencv.core.MatOfInt
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

object Assist {
    /** Brightness spread in [bins] steps, each 0..1 of the tallest. */
    fun histogram(rgb: Mat, bins: Int = 64): FloatArray {
        val gray = Mat()
        Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
        val hist = Mat()
        Imgproc.calcHist(listOf(gray), MatOfInt(0), Mat(), hist, MatOfInt(bins), MatOfFloat(0f, 256f))
        val out = FloatArray(bins).also { hist.get(0, 0, it) }
        gray.release()
        hist.release()
        val top = out.max().coerceAtLeast(1f)
        return FloatArray(bins) { out[it] / top }
    }

    /** An RGBA overlay of [color] on the crisp edges, to show where the focus is. */
    fun focusPeaks(rgb: Mat, color: Scalar = Scalar(255.0, 60.0, 60.0, 255.0)): Mat {
        val gray = Mat()
        Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
        val edges = Mat()
        Imgproc.Laplacian(gray, edges, CvType.CV_16S, 3)
        Core.convertScaleAbs(edges, edges)
        Imgproc.threshold(edges, edges, 70.0, 255.0, Imgproc.THRESH_BINARY)
        Imgproc.dilate(edges, edges, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(2.0, 2.0)))
        val out = Mat.zeros(rgb.size(), CvType.CV_8UC4)
        out.setTo(color, edges)
        gray.release()
        edges.release()
        return out
    }
}

/** Centre crop to a shape. [ratio] is long side over short side; the picture keeps its orientation. */
fun cropTo(rgb: Mat, ratio: Float): Mat {
    val wide = rgb.cols() >= rgb.rows()
    val long = maxOf(rgb.cols(), rgb.rows())
    val short = minOf(rgb.cols(), rgb.rows())
    val newLong = minOf(long, (short * ratio).toInt())
    val newShort = minOf(short, (long / ratio).toInt())
    val w = if (wide) newLong else newShort
    val h = if (wide) newShort else newLong
    val x = (rgb.cols() - w) / 2
    val y = (rgb.rows() - h) / 2
    return rgb.submat(y, y + h, x, x + w).let { part -> part.clone().also { part.release() } }
}

/**
 * Turns a photo taken with a slightly tilted phone upright and cuts off the empty corners, keeping its shape.
 *
 * @param degrees how far the camera was turned clockwise
 */
fun straighten(rgb: Mat, degrees: Float): Mat {
    val w = rgb.cols()
    val h = rgb.rows()
    val turn = Imgproc.getRotationMatrix2D(org.opencv.core.Point(w / 2.0, h / 2.0), -degrees.toDouble(), 1.0)
    val turned = Mat()
    Imgproc.warpAffine(rgb, turned, turn, rgb.size(), Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE)
    turn.release()
    val a = Math.toRadians(abs(degrees).toDouble())
    val part = 1 / (kotlin.math.cos(a) + maxOf(w, h) / minOf(w, h).toDouble() * kotlin.math.sin(a))
    val cw = (w * part).toInt()
    val ch = (h * part).toInt()
    val x = (w - cw) / 2
    val y = (h - ch) / 2
    return turned.submat(y, y + ch, x, x + cw).let { it.clone().also { _ -> it.release(); turned.release() } }
}

/** Says when to take a document photo by itself: once per page, after it has been held still. */
class SteadyTrigger(private val frames: Int = 8) {
    private var last: Quad? = null
    private var still = 0
    private var fired: Quad? = null

    fun next(page: Quad?): Boolean {
        val before = last
        last = page
        if (page == null) { still = 0; fired = null; return false }
        // The page just photographed is still lying there; wait until something changes.
        fired?.let { if (distance(it, page) < .12f) return false else fired = null }
        still = if (before != null && distance(before, page) < .02f) still + 1 else 0
        if (still < frames) return false
        still = 0
        fired = page
        return true
    }

    private fun distance(a: Quad, b: Quad) = a.corners.zip(b.corners).maxOf { (p, q) -> abs(p.x - q.x) + abs(p.y - q.y) }
}

object IdCard {
    private const val DPI = 300
    private fun mm(v: Double) = (v / 25.4 * DPI).toInt()

    /** Puts both sides of a card on one A4 sheet at real size, ready to print. */
    fun sheet(sides: List<Mat>): Mat {
        val paper = Mat(mm(297.0), mm(210.0), CvType.CV_8UC3, Scalar.all(255.0))
        val w = mm(85.6)
        val h = mm(53.98)
        val x = (paper.cols() - w) / 2
        sides.take(2).forEachIndexed { i, side ->
            val upright = if (side.rows() > side.cols()) Mat().also { Core.rotate(side, it, Core.ROTATE_90_COUNTERCLOCKWISE) } else side.clone()
            val y = mm(60.0) + i * (h + mm(25.0))
            val slot = paper.submat(y, y + h, x, x + w)
            Imgproc.resize(upright, slot, slot.size(), 0.0, 0.0, if (upright.cols() > w) Imgproc.INTER_AREA else Imgproc.INTER_CUBIC)
            slot.release()
            upright.release()
        }
        return paper
    }
}
