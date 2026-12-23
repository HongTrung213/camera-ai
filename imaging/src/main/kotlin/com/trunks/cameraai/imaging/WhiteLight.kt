package com.trunks.cameraai.imaging

/** Three by three, row by row. */
private operator fun DoubleArray.times(v: DoubleArray) = DoubleArray(3) { this[it * 3] * v[0] + this[it * 3 + 1] * v[1] + this[it * 3 + 2] * v[2] }
private fun mix(a: DoubleArray, b: DoubleArray, part: Double) = DoubleArray(a.size) { a[it] + (b[it] - a[it]) * part }

/**
 * How a sensor sees colour, as its maker measured it under one light.
 *
 * @param fromXyz turns XYZ into the sensor's red, green and blue
 * @param toXyz turns balanced sensor colours into XYZ under D50
 */
class SensorColors(val kelvin: Double, val fromXyz: DoubleArray, val toXyz: DoubleArray)

/** What to multiply the sensor's colours with, and the matrix that turns them into sRGB afterwards. */
class Balance(val red: Float, val green: Float, val blue: Float, val toSrgb: DoubleArray)

/** White balance from the colour temperature of the light, worked out as raw converters do. */
object WhiteLight {
    /** What the wheel offers, in kelvin. */
    val STEPS = (2300..10000 step 100).toList()
    const val DAYLIGHT = 5500

    private val D50_TO_SRGB = doubleArrayOf(3.1338561, -1.6168667, -.4906146, -.9787684, 1.9161415, .0334540, .0719453, -.2289914, 1.4052427)

    /** Colour temperature of the lights that cameras are measured under, by their EXIF number. */
    fun ofIlluminant(code: Int): Double = when (code) {
        3, 17 -> 2856.0
        2, 14 -> 4200.0
        12 -> 6430.0
        13, 23 -> 5000.0
        15 -> 3450.0
        18 -> 4874.0
        10, 21 -> 6504.0
        19 -> 6774.0
        11, 22 -> 7504.0
        24 -> 3200.0
        else -> 5500.0
    }

    /** The colour of the light itself, as XYZ with Y = 1. */
    fun white(kelvin: Double): DoubleArray {
        // Warm light comes from something glowing, cool light from the sky. In between the two curves are blended.
        val sky = ((mired(4000.0) - mired(kelvin)) / (mired(4000.0) - mired(5000.0))).coerceIn(0.0, 1.0)
        val (x, y) = mix(glow(kelvin), daylight(kelvin.coerceAtLeast(4000.0)), sky)
        return doubleArrayOf(x / y, 1.0, (1 - x - y) / y)
    }

    private fun mired(kelvin: Double) = 1e6 / kelvin

    /** Black body curve after Kim and others, good from 1667 to 25000 K. */
    private fun glow(t: Double): DoubleArray {
        val x = if (t <= 4000) -.2661239e9 / (t * t * t) - .2343589e6 / (t * t) + .8776956e3 / t + .179910
        else -3.0258469e9 / (t * t * t) + 2.1070379e6 / (t * t) + .2226347e3 / t + .240390
        val y = when {
            t <= 2222 -> ((-1.1063814 * x - 1.34811020) * x + 2.18555832) * x - .20219683
            t <= 4000 -> ((-.9549476 * x - 1.37418593) * x + 2.09137015) * x - .16748867
            else -> ((3.0817580 * x - 5.87338670) * x + 3.75112997) * x - .37001483
        }
        return doubleArrayOf(x, y)
    }

    /** The CIE daylight curve, from 4000 K. */
    private fun daylight(t: Double): DoubleArray {
        val x = if (t <= 7000) -4.6070e9 / (t * t * t) + 2.9678e6 / (t * t) + .09911e3 / t + .244063
        else -2.0064e9 / (t * t * t) + 1.9018e6 / (t * t) + .24748e3 / t + .237040
        return doubleArrayOf(x, (-3.0 * x + 2.870) * x - .275)
    }

    /** Whether the measurements give white light a usable amount of every colour. */
    fun isSound(kelvin: Int, colors: SensorColors) = (colors.fromXyz * white(kelvin.toDouble())).let { seen -> seen.min() > seen.max() / 8 }

    /** @param measured the sensor under one or two lights */
    fun balance(kelvin: Int, measured: List<SensorColors>): Balance {
        val warm = measured.minBy { it.kelvin }
        val cool = measured.maxBy { it.kelvin }
        val part = if (warm.kelvin == cool.kelvin) 0.0
        else ((mired(warm.kelvin) - mired(kelvin.toDouble())) / (mired(warm.kelvin) - mired(cool.kelvin))).coerceIn(0.0, 1.0)
        val seen = mix(warm.fromXyz, cool.fromXyz, part) * white(kelvin.toDouble())
        // No gain below 1, or bright white would turn coloured.
        val most = seen.max()
        val gains = seen.map { (most / it).toFloat() }
        val toXyz = mix(warm.toXyz, cool.toXyz, part)
        val toSrgb = DoubleArray(9) { i -> (0..2).sumOf { D50_TO_SRGB[i / 3 * 3 + it] * toXyz[it * 3 + i % 3] } }
        return Balance(gains[0], gains[1], gains[2], toSrgb)
    }
}
