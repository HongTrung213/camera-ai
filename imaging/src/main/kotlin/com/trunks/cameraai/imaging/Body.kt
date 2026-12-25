package com.trunks.cameraai.imaging

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** The points of a body that matter for posing. Left and right are as seen in the picture, not the person's own. */
enum class Joint { LEFT_SHOULDER, RIGHT_SHOULDER, LEFT_ELBOW, RIGHT_ELBOW, LEFT_WRIST, RIGHT_WRIST, LEFT_HIP, RIGHT_HIP, LEFT_KNEE, RIGHT_KNEE, LEFT_ANKLE, RIGHT_ANKLE, HEAD }

data class Spot(val x: Float, val y: Float)

/** @param at the joints that can be seen, in coordinates relative to the picture */
data class Body(val at: Map<Joint, Spot>) {
    operator fun get(joint: Joint) = at[joint]

    /** Whether this can be somebody to photograph, and not only a hand or a leg that reaches into the picture. */
    val hasFace get() = Joint.HEAD in at && (Joint.LEFT_SHOULDER in at || Joint.RIGHT_SHOULDER in at)

    fun middle(a: Joint, b: Joint): Spot? {
        val p = at[a]
        val q = at[b]
        return if (p == null || q == null) p ?: q else Spot((p.x + q.x) / 2, (p.y + q.y) / 2)
    }
}

/** Finds the joints of a person with RTMPose. Not thread safe. */
class BodyReader(model: ByteArray, threads: Int = 2) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session = env.createSession(model, OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) })

    /** @param person the box around one person in an 8-bit RGB picture */
    fun read(rgb: Mat, person: Box): Body {
        // The network wants some room around the person, in an upright 3:4 picture.
        val high = maxOf(person.height * rgb.rows(), person.width * rgb.cols() * H / W) * 1.25f
        val wide = high * W / H
        val left = person.centerX * rgb.cols() - wide / 2
        val top = person.centerY * rgb.rows() - high / 2
        val scale = H / high.toDouble()
        val move = Mat(2, 3, CvType.CV_64F)
        move.put(0, 0, scale, 0.0, -left * scale, 0.0, scale, -top * scale)
        val part = Mat()
        Imgproc.warpAffine(rgb, part, move, Size(W.toDouble(), H.toDouble()), Imgproc.INTER_LINEAR, org.opencv.core.Core.BORDER_CONSTANT, Scalar(0.0, 0.0, 0.0))
        move.release()
        val bytes = ByteArray(W * H * 3)
        part.get(0, 0, bytes)
        part.release()
        val plane = W * H
        val data = FloatArray(plane * 3) { i -> ((bytes[i % plane * 3 + i / plane].toInt() and 0xff) - MEAN[i / plane]) / SPREAD[i / plane] }
        val points = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, H.toLong(), W.toLong())).use { input ->
            session.run(mapOf(session.inputNames.first() to input)).use { out ->
                val (xs, ys) = List(2) { n -> (out[n] as OnnxTensor).floatBuffer.let { b -> FloatArray(b.remaining()).also { b.get(it) } } }
                // For each joint one row of marks across the picture and one down it, two marks to a pixel.
                List(JOINTS) { j ->
                    val x = peak(xs, j, W * 2)
                    val y = peak(ys, j, H * 2)
                    val sure = minOf(xs[j * W * 2 + x], ys[j * H * 2 + y])
                    if (sure < SURE) null else Spot((left + x / 2f / scale.toFloat()) / rgb.cols(), (top + y / 2f / scale.toFloat()) / rgb.rows()).takeIf { it.x in 0f..1f && it.y in 0f..1f }
                }
            }
        }
        return body(points)
    }

    private fun peak(rows: FloatArray, row: Int, size: Int): Int {
        var best = 0
        for (i in 1 until size) if (rows[row * size + i] > rows[row * size + best]) best = i
        return best
    }

    override fun close() = session.close()

    internal companion object {
        const val W = 192
        const val H = 256
        const val JOINTS = 17
        const val SURE = .3f
        val MEAN = floatArrayOf(123.675f, 116.28f, 103.53f)
        val SPREAD = floatArrayOf(58.395f, 57.12f, 57.375f)

        /** @param points nose, eyes, ears, shoulders, elbows, wrists, hips, knees and ankles; the person's own left first */
        fun body(points: List<Spot?>): Body {
            // Someone facing the camera has their left on the right of the picture.
            fun side(i: Int): Float? { return (points[i]?.x ?: return null) - (points[i + 1]?.x ?: return null) }
            val turned = (side(5) ?: side(11) ?: 0f) > 0
            val at = HashMap<Joint, Spot>()
            for (i in 0 until 6) {
                val own = points[5 + i * 2]
                val other = points[6 + i * 2]
                (if (turned) other else own)?.let { at[Joint.entries[i * 2]] = it }
                (if (turned) own else other)?.let { at[Joint.entries[i * 2 + 1]] = it }
            }
            val face = points.take(5).filterNotNull()
            if (face.isNotEmpty()) at[Joint.HEAD] = Spot(face.map { it.x }.average().toFloat(), face.map { it.y }.average().toFloat())
            return Body(at)
        }
    }
}
