package com.trunks.cameraai.imaging

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log2
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Joins photos of one scene taken with different exposures, taking each part from the photo that shows it best. The
 * photos are blended coarse to fine (exposure fusion), which leaves no visible seams.
 */
object HdrMerger {
    /** One photo that lines up with the first, and how much each part of it counts. */
    private class Layer(val photo: Mat, val weight: Mat, val own: Boolean)

    /** The first photo is the normal exposure; things that moved are taken from it. */
    fun merge(first: Mat, others: List<Mat>): Mat {
        val aligner = Aligner(first, evenLight = true)
        val small = aligner.reference.size()
        val colours = channels(first, small)
        val layers = arrayListOf(Layer(first, wellLit(aligner.reference).also { Core.add(it, Scalar(.02), it) }, own = false))
        for (photo in others) {
            val lined = aligner.line(photo) ?: continue
            val view = aligner.small(lined.photo)
            val weight = wellLit(view)
            val still = unmoved(colours, channels(lined.photo, small))
            Core.multiply(weight, still, weight)
            val outside = Mat()
            Imgproc.resize(lined.inside, outside, small, 0.0, 0.0, Imgproc.INTER_NEAREST)
            Core.bitwise_not(outside, outside)
            weight.setTo(Scalar(0.0), outside)
            layers += Layer(lined.photo, weight, own = true)
            listOf(lined.inside, view, still, outside).forEach { it.release() }
        }
        // One colour at a time, because a phone photo with all of them would need several hundred megabytes more.
        val planes = (0..2).map { blend(layers, it) }
        layers.forEach { it.weight.release(); if (it.own) it.photo.release() }
        colours.forEach { it.release() }
        aligner.close()
        val out = Mat()
        Core.merge(planes, out)
        planes.forEach { it.release() }
        // Fusion flattens the picture a little.
        return ColorAdjuster.apply(out, ColorParams(contrast = .14f, saturation = .06f)).also { out.release() }
    }

    private fun blend(layers: List<Layer>, colour: Int): Mat {
        val size = layers[0].photo.size()
        val levels = log2(minOf(size.width, size.height) / 24.0).toInt().coerceIn(1, 9)
        val total = ArrayList<Mat>()
        val weights = ArrayList<Mat>()
        for (layer in layers) {
            val plane = Mat().also { Core.extractChannel(layer.photo, it, colour) }
            val parts = detail(plane, levels)
            plane.release()
            var weight = full(layer.weight, size)
            parts.forEachIndexed { i, part ->
                if (i > 0) weight = Mat().also { Imgproc.pyrDown(weight, it) }
                Core.multiply(part, weight, part)
                if (total.size <= i) { total += part; weights += weight.clone() } else {
                    Core.add(total[i], part, total[i])
                    Core.add(weights[i], weight, weights[i])
                    part.release()
                }
            }
            weight.release()
        }
        for (i in total.indices) {
            Core.add(weights[i], Scalar(1e-4), weights[i])
            Core.divide(total[i], weights[i], total[i])
            weights[i].release()
        }
        var picture = total.last()
        for (i in total.size - 2 downTo 0) {
            val larger = Mat()
            Imgproc.pyrUp(picture, larger, total[i].size())
            picture.release()
            Core.add(larger, total[i], larger)
            total[i].release()
            picture = larger
        }
        return Mat().also { picture.convertTo(it, CvType.CV_8U); picture.release() }
    }

    /** High for middle tones, low for what is nearly black or white. */
    private fun wellLit(gray: Mat): Mat = lookup(gray) { v -> exp(-(v - .5) * (v - .5) / (2 * .2 * .2)).toFloat() }

    private fun lookup(gray: Mat, value: (Double) -> Float): Mat {
        val table = Mat(1, 256, CvType.CV_32F).apply { put(0, 0, FloatArray(256) { value(it / 255.0) }) }
        return Mat().also { Core.LUT(gray, table, it); table.release() }
    }

    /**
     * 1 where the photo shows the same as the reference, 0 where something moved. A brighter exposure turns each tone
     * of the reference into one other tone; what differs from that tone has moved.
     */
    private fun unmoved(reference: List<Mat>, view: List<Mat>): Mat {
        // Things of the same brightness can still differ in colour, so each colour has to agree.
        val mask = agreement(reference[0], view[0])
        for (c in 1..2) agreement(reference[c], view[c]).let { Core.min(mask, it, mask); it.release() }
        view.forEach { it.release() }
        Imgproc.erode(mask, mask, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(9.0, 9.0)))
        Imgproc.GaussianBlur(mask, mask, Size(9.0, 9.0), 0.0)
        return mask
    }

    private fun channels(photo: Mat, size: Size): List<Mat> {
        val small = Mat()
        Imgproc.resize(photo, small, size, 0.0, 0.0, Imgproc.INTER_AREA)
        Imgproc.GaussianBlur(small, small, Size(5.0, 5.0), 0.0)
        return ArrayList<Mat>().also { Core.split(small, it); small.release() }
    }

    private fun agreement(reference: Mat, view: Mat): Mat {
        val n = reference.total().toInt()
        val a = ByteArray(n).also { reference.get(0, 0, it) }
        val b = ByteArray(n).also { view.get(0, 0, it) }
        val counts = Array(256) { IntArray(256) }
        for (i in 0 until n) counts[a[i].toInt() and 0xff][b[i].toInt() and 0xff]++
        val expected = IntArray(256) { tone ->
            val row = counts[tone]
            val half = row.sum() / 2
            var seen = 0
            row.indices.first { seen += row[it]; seen > half || it == 255 }
        }
        val out = FloatArray(n) { i ->
            val tone = a[i].toInt() and 0xff
            // Burnt-out areas look the same whatever was there, so the other photo is believed.
            if (tone > 243) 1f else {
                val off = abs((b[i].toInt() and 0xff) - expected[tone])
                (1 - (off - 26) / 26f).coerceIn(0f, 1f)
            }
        }
        return Mat(reference.size(), CvType.CV_32F).apply { put(0, 0, out) }
    }

    private fun full(small: Mat, size: Size) = Mat().also { Imgproc.resize(small, it, size, 0.0, 0.0, Imgproc.INTER_LINEAR) }

    /** What each size of the picture adds to the next smaller one, and the smallest picture itself. */
    private fun detail(photo: Mat, levels: Int): List<Mat> {
        var now = Mat().also { photo.convertTo(it, CvType.CV_32F) }
        val out = ArrayList<Mat>()
        repeat(levels) {
            val smaller = Mat().also { Imgproc.pyrDown(now, it) }
            val back = Mat().also { Imgproc.pyrUp(smaller, it, now.size()) }
            Core.subtract(now, back, now)
            back.release()
            out += now
            now = smaller
        }
        out += now
        return out
    }
}
