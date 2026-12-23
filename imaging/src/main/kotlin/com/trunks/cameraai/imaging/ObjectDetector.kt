package com.trunks.cameraai.imaging

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** A box in coordinates relative to the image, 0..1 on both axes. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val area get() = width * height
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2

    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom

    fun expand(fraction: Float) = Box(
        max(0f, left - width * fraction), max(0f, top - height * fraction),
        min(1f, right + width * fraction), min(1f, bottom + height * fraction),
    )

    fun toRect(cols: Int, rows: Int): Rect {
        val x = (left * cols).toInt().coerceIn(0, cols - 1)
        val y = (top * rows).toInt().coerceIn(0, rows - 1)
        return Rect(x, y, ((right * cols).toInt() - x).coerceIn(1, cols - x), ((bottom * rows).toInt() - y).coerceIn(1, rows - y))
    }

    fun iou(o: Box): Float {
        val w = min(right, o.right) - max(left, o.left)
        val h = min(bottom, o.bottom) - max(top, o.top)
        if (w <= 0 || h <= 0) return 0f
        return w * h / (area + o.area - w * h)
    }
}

data class Detection(val box: Box, val classId: Int, val score: Float) {
    val isPerson get() = classId == 0
    /** Furniture that other things stand on. It often fills the picture without being what the photo is about. */
    val isBackdrop get() = classId == 13 || classId in 56..57 || classId in 59..60
}

/** YOLOX-Nano on ONNX Runtime. Takes 8-bit RGB images. Not thread safe. */
class ObjectDetector(model: ByteArray, threads: Int = 2) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session = env.createSession(model, OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) })
    private val inputName = session.inputNames.first()

    fun detect(rgb: Mat, minScore: Float = 0.4f): List<Detection> {
        val scale = min(INPUT.toDouble() / rgb.cols(), INPUT.toDouble() / rgb.rows())
        val w = (rgb.cols() * scale).toInt().coerceAtLeast(1)
        val h = (rgb.rows() * scale).toInt().coerceAtLeast(1)
        val canvas = Mat(INPUT, INPUT, CvType.CV_8UC3, Scalar(114.0, 114.0, 114.0))
        val slot = canvas.submat(0, h, 0, w)
        Imgproc.resize(rgb, slot, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        val bytes = ByteArray(INPUT * INPUT * 3)
        canvas.get(0, 0, bytes)
        slot.release()
        canvas.release()

        // The network was trained on BGR planes with values 0..255.
        val plane = INPUT * INPUT
        val data = FloatArray(plane * 3)
        for (i in 0 until plane) {
            data[i] = (bytes[i * 3 + 2].toInt() and 0xff).toFloat()
            data[plane + i] = (bytes[i * 3 + 1].toInt() and 0xff).toFloat()
            data[2 * plane + i] = (bytes[i * 3].toInt() and 0xff).toFloat()
        }
        val shape = longArrayOf(1, 3, INPUT.toLong(), INPUT.toLong())
        val out = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                val buffer = (result[0] as OnnxTensor).floatBuffer
                FloatArray(buffer.remaining()).also { buffer.get(it) }
            }
        }
        return suppress(decode(out, w.toFloat(), h.toFloat(), minScore))
    }

    private fun decode(out: FloatArray, w: Float, h: Float, minScore: Float): List<Detection> {
        val found = ArrayList<Detection>()
        var row = 0
        for (stride in intArrayOf(8, 16, 32)) {
            val cells = INPUT / stride
            for (gy in 0 until cells) for (gx in 0 until cells) {
                val at = row++ * ROW
                val objectness = out[at + 4]
                if (objectness < minScore) continue
                var best = 0
                for (c in 1 until CLASSES) if (out[at + 5 + c] > out[at + 5 + best]) best = c
                val score = objectness * out[at + 5 + best]
                if (score < minScore) continue
                val cx = (out[at] + gx) * stride
                val cy = (out[at + 1] + gy) * stride
                val bw = exp(out[at + 2]) * stride
                val bh = exp(out[at + 3]) * stride
                val box = Box(
                    ((cx - bw / 2) / w).coerceIn(0f, 1f), ((cy - bh / 2) / h).coerceIn(0f, 1f),
                    ((cx + bw / 2) / w).coerceIn(0f, 1f), ((cy + bh / 2) / h).coerceIn(0f, 1f),
                )
                if (box.width > 0 && box.height > 0) found += Detection(box, best, score)
            }
        }
        return found
    }

    private fun suppress(all: List<Detection>): List<Detection> {
        val kept = ArrayList<Detection>()
        for (d in all.sortedByDescending { it.score }) if (kept.none { it.box.iou(d.box) > 0.45f }) kept += d
        return kept
    }

    override fun close() = session.close()

    private companion object {
        const val INPUT = 416
        const val CLASSES = 80
        const val ROW = 85
    }
}

/** Mean brightness of an RGB image, 0..255. */
fun meanLuma(rgb: Mat): Double = Core.mean(rgb).`val`.let { 0.299 * it[0] + 0.587 * it[1] + 0.114 * it[2] }
