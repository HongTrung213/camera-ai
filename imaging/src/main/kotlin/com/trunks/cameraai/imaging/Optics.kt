package com.trunks.cameraai.imaging

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * A camera the phone lets apps open. Focal lengths are full-frame equivalents in millimetres.
 *
 * @param mainMm focal length at zoom 1
 * @param nativeMm every real lens behind this camera; the phone switches between them while zooming
 */
data class Lens(val cameraId: String, val mainMm: Float, val nativeMm: List<Float>, val minZoom: Float, val maxZoom: Float) {
    val minMm get() = mainMm * minZoom
    val maxMm get() = mainMm * maxZoom
    internal fun bestNative(mm: Float) = nativeMm.filter { it <= mm * 1.03f }.maxOrNull()
}

data class LensChoice(val cameraId: String, val zoom: Float)

object Optics {
    /** Full-frame equivalent of a real focal length on a sensor of the given size, all in millimetres. */
    fun equivalentMm(focal: Float, sensorWidth: Float, sensorHeight: Float): Float = focal * 43.27f / hypot(sensorWidth, sensorHeight)

    /** Focal lengths to offer: the phone's real lenses, plus classic ones that need only a mild crop. */
    fun stops(lenses: List<Lens>): List<Int> {
        val natives = lenses.flatMap { l -> l.nativeMm.filter { it in l.minMm * .97f..l.maxMm * 1.03f } }
        val picked = ArrayList<Float>()
        for (mm in natives.sorted()) if (picked.none { abs(it - mm) / mm < .1f }) picked += mm
        for (mm in listOf(35f, 50f, 75f, 90f, 120f)) {
            val from = lenses.filter { mm in it.minMm..it.maxMm }.mapNotNull { it.bestNative(mm) }.maxOrNull() ?: continue
            if (mm / from <= 2.7f && picked.none { abs(it - mm) / mm < .12f }) picked += mm
        }
        return picked.sorted().map { it.roundToInt() }
    }

    /** The camera and zoom for [mm]. It prefers the longest real lens that still fits, as that needs the least crop. */
    fun choose(lenses: List<Lens>, mm: Float): LensChoice? {
        val lens = lenses.filter { mm >= it.minMm * .97f && mm <= it.maxMm * 1.03f }
            .maxWithOrNull(compareBy<Lens> { (it.bestNative(mm) ?: 0f).roundToInt() }.thenBy { it.nativeMm.size })
            ?: lenses.minByOrNull { if (mm < it.minMm) it.minMm - mm else mm - it.maxMm } ?: return null
        return LensChoice(lens.cameraId, (mm / lens.mainMm).coerceIn(lens.minZoom, lens.maxZoom))
    }
}

/**
 * What the zoom control offers. All lengths are full-frame equivalents in millimetres.
 *
 * @param unit the main lens, which counts as 1×
 * @param quick steps to tap
 * @param marks every length with a name on the ring
 */
data class ZoomScale(val unit: Float, val min: Float, val max: Float, val quick: List<Float>, val marks: List<Float>) {
    /** Phones round down: 75 mm on a 23 mm main lens is sold as 3.2×. */
    fun label(mm: Float): String {
        val tenths = ((mm / unit + .02f) * 10).toInt()
        return if (tenths >= 100 || tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
    }

    /** Rests on a mark when [mm] is close to it. */
    fun settle(mm: Float): Float = marks.minByOrNull { abs(log2(it / mm)) }?.takeIf { abs(log2(it / mm)) < .035f } ?: mm

    companion object {
        private const val MOST = 10f

        fun of(lenses: List<Lens>): ZoomScale? {
            val main = lenses.maxByOrNull { it.nativeMm.size } ?: return null
            val unit = main.mainMm
            val min = lenses.minOf { it.minMm }
            val max = lenses.maxOf { it.maxMm }.coerceAtMost(unit * MOST)
            if (max <= min) return null
            fun pick(lengths: List<Float>, gap: Float) = lengths.fold(emptyList<Float>()) { have, mm -> if (mm in min..max && have.none { abs(it - mm) / mm < gap }) have + mm else have }
            val natives = lenses.flatMap { it.nativeMm }
            val quick = pick(listOf(unit) + natives + listOf(unit * 2, unit * 5), .15f).sorted()
            return ZoomScale(unit, min, max, quick, pick(quick + Optics.stops(lenses).map { it.toFloat() } + unit * MOST, .06f).sorted())
        }
    }
}

/** Light settings: sensitivity and exposure time. */
data class Exposure(val iso: Int, val shutterNs: Long)

object ExposureScale {
    private val isoStops = listOf(50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400, 8000, 10000, 12800)
    private val fractions = listOf(8000, 6400, 5000, 4000, 3200, 2500, 2000, 1600, 1250, 1000, 800, 640, 500, 400, 320, 250, 200, 160, 125, 100, 80, 60, 50, 40, 30, 25, 20, 15, 13, 10, 8, 6, 5, 4, 3, 2)
    private val wholeSeconds = listOf(1, 2, 4, 8, 15, 30)

    fun isos(range: IntRange): List<Int> = isoStops.filter { it in range }
    fun shutters(range: LongRange): List<Long> = (fractions.map { SECOND / it } + wholeSeconds.map { it * SECOND }).filter { it in range }

    fun label(ns: Long): String = if (ns >= SECOND * 0.9) "${(ns / SECOND.toDouble()).roundToInt()}s" else "1/${(SECOND.toDouble() / ns).roundToInt()}"

    /**
     * The phone can only fix both values or neither. When the user fixes one, the other is worked out so that the
     * picture stays as bright as the phone last [metered] it.
     */
    fun resolve(iso: Int?, shutterNs: Long?, metered: Exposure, isos: IntRange, shutters: LongRange): Exposure? {
        if (iso == null && shutterNs == null) return null
        val light = metered.iso.toDouble() * metered.shutterNs
        val s = shutterNs ?: (light / iso!!).roundToLong()
        val i = iso ?: (light / shutterNs!!).roundToInt()
        return Exposure(i.coerceIn(isos), s.coerceIn(shutters))
    }

    const val SECOND = 1_000_000_000L
}

/** Compares the light in the picture with what it should be. */
object LightMeter {
    /** Part of the error to correct at once. Frames show a change only a few frames later, so a big step would swing back and forth. */
    private const val STEP = .2

    /** Stops the picture is too bright (above 0) or too dark. [luma] and [target] are screen values 0..255, which follow a curve. */
    fun stopsOff(luma: Double, target: Double): Double = 2.2 * log2(luma.coerceAtLeast(1.0) / target)

    /**
     * One step of the automatic exposure for when the user has fixed one of the two values. The phone switches its own
     * off as soon as an app sets either.
     */
    fun follow(now: Exposure, fixesIso: Boolean, off: Double, isos: IntRange, shutters: LongRange): Exposure {
        if (abs(off) < .15) return now
        val change = 2.0.pow(-off.coerceIn(-3.0, 3.0) * STEP)
        return if (fixesIso) now.copy(shutterNs = (now.shutterNs * change).roundToLong().coerceIn(shutters))
        else now.copy(iso = (now.iso * change).roundToInt().coerceIn(isos))
    }
}
