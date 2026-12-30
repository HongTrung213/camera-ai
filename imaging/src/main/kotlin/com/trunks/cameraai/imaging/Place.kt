package com.trunks.cameraai.imaging

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.sqrt
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Where a picture is taken, in the order of the rows of place_words.bin. */
enum class Place { SEA, LAKE, MOUNTAIN, FOREST, FLOWERS, GRASS, CAFE, HOME, WINDOW, STREET, STAIRS, BUILDING, WALL, TEMPLE, NIGHT, SUNSET, SPORT, SNOW }

/** The softmax of [near], so that together they make 1. */
internal fun shares(near: FloatArray): FloatArray {
    val top = near.max()
    val weights = FloatArray(near.size) { exp(near[it] - top) }
    val sum = weights.sum()
    return FloatArray(near.size) { weights[it] / sum }
}

internal fun floats(bytes: ByteArray) = FloatArray(bytes.size / 4).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }

/**
 * Turns a picture into numbers that say what it shows, with the picture half of TinyCLIP. [PlaceWords] and [SceneWords]
 * read those numbers. Not thread safe.
 */
class PictureReader(model: ByteArray, threads: Int = 2) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session = env.createSession(model, OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) })

    /** A vector of length 1. */
    fun read(rgb: Mat): FloatArray {
        val small = Mat()
        // Squeezed rather than cropped, because the edges tell most about the place.
        Imgproc.resize(rgb, small, Size(SIDE.toDouble(), SIDE.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        val bytes = ByteArray(SIDE * SIDE * 3)
        small.get(0, 0, bytes)
        small.release()
        val plane = SIDE * SIDE
        val data = FloatArray(plane * 3) { i -> ((bytes[i % plane * 3 + i / plane].toInt() and 0xff) / 255f - MEAN[i / plane]) / SPREAD[i / plane] }
        val seen = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, SIDE.toLong(), SIDE.toLong())).use { input ->
            session.run(mapOf(session.inputNames.first() to input)).use { out -> (out[0] as OnnxTensor).floatBuffer.let { b -> FloatArray(b.remaining()).also { b.get(it) } } }
        }
        val length = sqrt(seen.sumOf { (it * it).toDouble() }).toFloat()
        return FloatArray(seen.size) { seen[it] / length }
    }

    override fun close() = session.close()

    private companion object {
        const val SIDE = 224
        val MEAN = floatArrayOf(.48145466f, .4578275f, .40821073f)
        val SPREAD = floatArrayOf(.26862954f, .26130258f, .27577711f)
    }
}

/**
 * Recognises places. The other half of TinyCLIP turned a description of each place into numbers beforehand; the place
 * whose numbers are nearest to those of the picture wins.
 */
class PlaceWords(bytes: ByteArray) {
    private val words = floats(bytes)

    /** How likely each [Place] is; together they make 1. */
    fun match(seen: FloatArray) = shares(FloatArray(Place.entries.size) { p -> var sum = 0f; for (i in seen.indices) sum += seen[i] * words[p * seen.size + i]; sum * 100 })
}

/** Remembers the place while the camera moves about, so that one odd frame does not change it. */
class PlaceMemory {
    private var sum: FloatArray? = null
    var place: Place? = null
        private set

    fun next(fresh: FloatArray): Place? {
        val now = sum?.let { old -> FloatArray(fresh.size) { old[it] * .6f + fresh[it] * .4f } } ?: fresh
        sum = now
        val best = Place.entries.maxBy { now[it.ordinal] }
        if (now[best.ordinal] > if (place == null) .4f else .5f) place = best
        return place
    }
}
