package com.trunks.cameraai.imaging

import org.opencv.core.Mat
import java.util.stream.IntStream
import kotlin.math.roundToInt

/**
 * Any colour change as a table: for [SIZE]³ colours spread evenly over the RGB cube it holds the colour each one becomes.
 * The preview reads it on the graphics chip and [apply] reads it for the photo, so both show the same colours.
 *
 * @param rgb triples of 0..255, red changing fastest, then green, then blue
 */
class ColorCube private constructor(val rgb: ByteArray) {
    /** Changes [photo] in place. */
    fun apply(photo: Mat) {
        val rows = photo.rows()
        val band = 64
        IntStream.range(0, (rows + band - 1) / band).parallel().forEach { b ->
            val part = photo.rowRange(b * band, minOf(rows, (b + 1) * band))
            val pixels = ByteArray(part.rows() * part.cols() * 3)
            part.get(0, 0, pixels)
            map(pixels)
            part.put(0, 0, pixels)
            part.release()
        }
    }

    /** Looks up every pixel, mixing the eight nearest entries. Fixed point, because a photo has millions of them. */
    private fun map(p: ByteArray) {
        var i = 0
        while (i < p.size) {
            val r = p[i].toInt() and 0xff; val g = p[i + 1].toInt() and 0xff; val b = p[i + 2].toInt() and 0xff
            val at = CELL[r] * 3 + CELL[g] * ROW + CELL[b] * PLANE
            val fr = PART[r]; val fg = PART[g]; val fb = PART[b]
            for (c in 0..2) {
                fun v(offset: Int) = rgb[at + offset + c].toInt() and 0xff
                val near = ((v(0) * (256 - fr) + v(3) * fr) * (256 - fg) + (v(ROW) * (256 - fr) + v(ROW + 3) * fr) * fg)
                val far = ((v(PLANE) * (256 - fr) + v(PLANE + 3) * fr) * (256 - fg) + (v(PLANE + ROW) * (256 - fr) + v(PLANE + ROW + 3) * fr) * fg)
                p[i + c] = (((near ushr 8) * (256 - fb) + (far ushr 8) * fb + 32768) ushr 16).toByte()
            }
            i += 3
        }
    }

    companion object {
        const val SIZE = 33
        private const val ROW = SIZE * 3
        private const val PLANE = SIZE * SIZE * 3
        /** Table cell of each value 0..255, and how far into the cell it lies in 256ths. */
        private val CELL = IntArray(256) { minOf(it * (SIZE - 1) / 255, SIZE - 2) }
        private val PART = IntArray(256) { ((it * (SIZE - 1) / 255f - CELL[it]) * 256).roundToInt() }

        /** @param change turns the colour in the array, 0..1 each, into the new one */
        fun of(change: (FloatArray) -> Unit): ColorCube {
            val out = ByteArray(SIZE * PLANE)
            val v = FloatArray(3)
            var i = 0
            for (b in 0 until SIZE) for (g in 0 until SIZE) for (r in 0 until SIZE) {
                v[0] = r / (SIZE - 1f); v[1] = g / (SIZE - 1f); v[2] = b / (SIZE - 1f)
                change(v)
                for (c in 0..2) out[i++] = (v[c] * 255).roundToInt().coerceIn(0, 255).toByte()
            }
            return ColorCube(out)
        }
    }
}
