package com.trunks.cameraai.imaging

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar

/**
 * Many short photos joined as if the shutter had stayed open, without the picture getting too bright. Still things are
 * lined up, so it works without a tripod when the hand is fairly steady.
 *
 * @param trails keep the brightest value of each spot, which draws the lights of cars as lines; otherwise movement such
 * as water becomes smooth
 */
class LongExposure(first: Mat, private val trails: Boolean) : AutoCloseable {
    private val aligner = Aligner(first)
    private val first = first.clone()
    private val sum = Mat().also { first.convertTo(it, CvType.CV_32FC3) }
    private val brightest = if (trails) first.clone() else null
    val size get() = aligner.size
    var used = 1
        private set

    /** Returns false when the photo does not line up, in which case it is left out. */
    fun add(photo: Mat): Boolean {
        val lined = aligner.line(photo) ?: return false
        // Where shaking left an empty edge the first photo fills in.
        val whole = first.clone()
        lined.photo.copyTo(whole, lined.inside)
        lined.close()
        Core.add(sum, whole, sum, Mat(), CvType.CV_32F)
        brightest?.let { Core.max(it, whole, it) }
        whole.release()
        used++
        return true
    }

    fun finish(): Mat {
        val mean = Mat()
        sum.convertTo(mean, CvType.CV_8UC3, 1.0 / used)
        val top = brightest ?: return mean
        // The brightest value of many is also the noisiest, so it is used only where a light really passed.
        val gain = Mat()
        Core.subtract(top, mean, gain)
        Core.subtract(gain, Scalar.all(NOISE), gain)
        Core.multiply(gain, Scalar.all(1.25), gain)
        Core.add(mean, gain, mean)
        gain.release()
        return mean
    }

    override fun close() { aligner.close(); first.release(); sum.release(); brightest?.release() }

    private companion object { const val NOISE = 14.0 }
}
