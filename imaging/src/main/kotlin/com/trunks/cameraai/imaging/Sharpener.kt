package com.trunks.cameraai.imaging

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

object Sharpness {
    /** How sharp the area is. Low values mean blur; below [BLURRY] it is worth fixing. */
    fun measure(rgb: Mat, area: Box = Box(0f, 0f, 1f, 1f)): Double {
        val part = rgb.submat(area.toRect(rgb.cols(), rgb.rows()))
        val small = shrink(part, 640)
        val gray = Mat()
        Imgproc.cvtColor(small, gray, Imgproc.COLOR_RGB2GRAY)
        val edges = Mat()
        Imgproc.Laplacian(gray, edges, CvType.CV_64F)
        val mean = MatOfDouble()
        val dev = MatOfDouble()
        Core.meanStdDev(edges, mean, dev)
        val fine = dev.get(0, 0)[0]
        Core.meanStdDev(gray, mean, dev)
        // Divide by contrast so a dark or flat photo is not mistaken for a blurred one.
        val score = 100 * fine / (dev.get(0, 0)[0] + 4)
        listOf(part, small, gray, edges, mean, dev).forEach { it.release() }
        return score
    }

    /** Objects that came out blurred, largest first. */
    fun blurredObjects(rgb: Mat, detections: List<Detection>): List<Detection> =
        detections.filter { it.box.area > 0.01f && measure(rgb, it.box) < BLURRY }.sortedByDescending { it.box.area }

    const val BLURRY = 18.0
}

/** Restores a square or rectangular RGB tile. */
fun interface TileModel {
    fun run(rgbTile: Mat): Mat
}

/** Blur removal network (NAFNet) on ONNX Runtime. Works on RGB planes with values 0..1. */
class DeblurModel(modelPath: String, threads: Int = 4) : TileModel, AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session = env.createSession(modelPath, OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) })
    private val inputName = session.inputNames.first()

    /** The tile side the network was exported for, or 256 when it takes any size. */
    val tileSize: Int = (session.inputInfo.getValue(inputName).info as TensorInfo).shape[3].let { if (it > 0) it.toInt() else 256 }

    override fun run(rgbTile: Mat): Mat {
        val w = rgbTile.cols()
        val h = rgbTile.rows()
        val plane = w * h
        val bytes = ByteArray(plane * 3).also { rgbTile.get(0, 0, it) }
        val data = FloatArray(plane * 3)
        for (i in 0 until plane) for (c in 0..2) data[c * plane + i] = (bytes[i * 3 + c].toInt() and 0xff) / 255f
        val shape = longArrayOf(1, 3, h.toLong(), w.toLong())
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { it.first().value.let { v -> (v as OnnxTensor).floatBuffer.get(data) } }
        }
        for (i in 0 until plane) for (c in 0..2) {
            bytes[i * 3 + c] = (data[c * plane + i] * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
        }
        return Mat(h, w, CvType.CV_8UC3).apply { put(0, 0, bytes) }
    }

    override fun close() = session.close()
}

class Sharpener(private val model: TileModel, private val tileSize: Int, private val workingSide: Int = 1280) {
    /**
     * Sharpens [area] of the photo and returns a new image at full size.
     *
     * The network sees a copy of at most [workingSide] pixels, because it was trained on images of about that
     * size and would take minutes on a full camera photo. Only the change it makes is scaled back up and added,
     * so the photo keeps its own resolution and fine detail.
     *
     * @param onProgress called with 0..1 after each tile; return false to stop, which makes this return null
     */
    fun sharpen(rgb: Mat, area: Box = Box(0f, 0f, 1f, 1f), strength: Float = 1f, onProgress: (Float) -> Boolean = { true }): Mat? {
        val whole = area == Box(0f, 0f, 1f, 1f)
        val rect = (if (whole) area else area.expand(0.12f)).toRect(rgb.cols(), rgb.rows())
        val part = rgb.submat(rect)
        val input = shrink(part, workingSide)
        val restored = runTiles(input, onProgress)
        if (restored == null) { part.release(); input.release(); return null }

        val change = Mat()
        Core.subtract(restored, input, change, Mat(), CvType.CV_32FC3)
        Core.multiply(change, Scalar.all(strength.toDouble()), change)
        if (!whole) feather(change)
        change.convertTo(change, CvType.CV_16S) // half the memory of floats at full size
        val fullChange = Mat()
        Imgproc.resize(change, fullChange, part.size(), 0.0, 0.0, Imgproc.INTER_CUBIC)
        val out = rgb.clone()
        val target = out.submat(rect)
        Core.add(part, fullChange, target, Mat(), CvType.CV_8U)
        listOf(part, input, restored, change, fullChange, target).forEach { it.release() }
        return out
    }

    /** Fades the change out towards the edges of the area, so no seam shows. */
    private fun feather(change: Mat) {
        val margin = (min(change.cols(), change.rows()) * 0.1).toInt().coerceAtLeast(1)
        val mask = Mat(change.size(), CvType.CV_32F, Scalar(0.0))
        Imgproc.rectangle(mask, Rect(margin, margin, max(1, change.cols() - 2 * margin), max(1, change.rows() - 2 * margin)), Scalar(1.0), -1)
        Imgproc.blur(mask, mask, Size(margin * 2.0 + 1, margin * 2.0 + 1), org.opencv.core.Point(-1.0, -1.0), Core.BORDER_ISOLATED or Core.BORDER_CONSTANT)
        val three = Mat()
        Core.merge(listOf(mask, mask, mask), three)
        Core.multiply(change, three, change)
        mask.release()
        three.release()
    }

    private fun runTiles(input: Mat, onProgress: (Float) -> Boolean): Mat? {
        val overlap = tileSize / 8
        // Mirror small or edge areas up to a full tile.
        val padded = Mat()
        Core.copyMakeBorder(input, padded, 0, max(0, tileSize - input.rows()), 0, max(0, tileSize - input.cols()), Core.BORDER_REPLICATE)
        val xs = starts(padded.cols(), overlap)
        val ys = starts(padded.rows(), overlap)
        val sum = Mat(padded.size(), CvType.CV_32FC3, Scalar.all(0.0))
        val weights = Mat(padded.size(), CvType.CV_32FC3, Scalar.all(0.0))
        val window = tileWindow(overlap)
        var done = 0
        var stopped = false
        loop@ for (y in ys) for (x in xs) {
            val rect = Rect(x, y, tileSize, tileSize)
            val tile = padded.submat(rect).clone()
            val result = model.run(tile)
            val weighted = Mat()
            result.convertTo(weighted, CvType.CV_32FC3)
            Core.multiply(weighted, window, weighted)
            val s = sum.submat(rect)
            val w = weights.submat(rect)
            Core.add(s, weighted, s)
            Core.add(w, window, w)
            listOf(tile, result, weighted, s, w).forEach { it.release() }
            if (!onProgress(++done / (xs.size * ys.size).toFloat())) { stopped = true; break@loop }
        }
        var out: Mat? = null
        if (!stopped) {
            Core.divide(sum, weights, sum)
            val crop = sum.submat(0, input.rows(), 0, input.cols())
            out = Mat().also { crop.convertTo(it, CvType.CV_8UC3) }
            crop.release()
        }
        listOf(padded, sum, weights, window).forEach { it.release() }
        return out
    }

    private fun starts(length: Int, overlap: Int): List<Int> {
        val last = length - tileSize
        if (last <= 0) return listOf(0)
        val count = (last + tileSize - overlap - 1) / (tileSize - overlap)
        return List(count + 1) { it * last / count }
    }

    /** Weight that ramps up from the tile edge, so neighbouring tiles cross-fade. */
    private fun tileWindow(overlap: Int): Mat {
        val ramp = FloatArray(tileSize) { (min(it, tileSize - 1 - it) + 1f).coerceAtMost(overlap.toFloat()) / overlap }
        val data = FloatArray(tileSize * tileSize * 3)
        for (y in 0 until tileSize) for (x in 0 until tileSize) for (c in 0..2) data[(y * tileSize + x) * 3 + c] = ramp[y] * ramp[x]
        return Mat(tileSize, tileSize, CvType.CV_32FC3).apply { put(0, 0, data) }
    }
}
