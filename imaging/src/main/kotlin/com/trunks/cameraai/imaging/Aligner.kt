package com.trunks.cameraai.imaging

import org.opencv.core.Core
import org.opencv.core.CvException
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.core.TermCriteria
import org.opencv.imgproc.Imgproc
import org.opencv.video.Video
import kotlin.math.abs

/** A photo moved to fit the first one. [inside] is 255 where the photo covers it. */
internal class Lined(val photo: Mat, val inside: Mat) : AutoCloseable {
    override fun close() { photo.release(); inside.release() }
}

/** @param evenLight compares photos of different brightness */
internal class Aligner(first: Mat, private val evenLight: Boolean = false) : AutoCloseable {
    val size: Size = first.size()
    private val scale = (SIDE / maxOf(first.cols(), first.rows())).coerceAtMost(1.0)
    /** A small, soft, grey copy of the first photo. */
    val reference = small(first)
    private val compared = forMatching(reference)

    /** Null when the photo shows something else or was moved too far. */
    fun line(photo: Mat): Lined? {
        require(photo.size() == size) { "every photo must have the same size" }
        val view = small(photo)
        val matching = forMatching(view)
        val shift = Mat.eye(2, 3, CvType.CV_32F)
        try {
            val matched = try {
                Video.findTransformECC(compared, matching, shift, Video.MOTION_EUCLIDEAN, TermCriteria(TermCriteria.COUNT + TermCriteria.EPS, 60, 1e-5), Mat(), 5)
            } catch (e: CvException) {
                0.0 // it did not converge
            }
            // The move was measured on the small copy.
            for (row in 0..1) shift.put(row, 2, shift.get(row, 2)[0] / scale)
            val far = maxOf(abs(shift.get(0, 2)[0]), abs(shift.get(1, 2)[0])) > maxOf(size.width, size.height) * .1
            if (matched < .6 || far) return null
            val lined = Mat()
            Imgproc.warpAffine(photo, lined, shift, size, Imgproc.INTER_LINEAR or Imgproc.WARP_INVERSE_MAP, Core.BORDER_REPLICATE)
            val inside = Mat(size, CvType.CV_8U, Scalar(255.0))
            Imgproc.warpAffine(inside, inside, shift, size, Imgproc.INTER_NEAREST or Imgproc.WARP_INVERSE_MAP, Core.BORDER_CONSTANT, Scalar.all(0.0))
            return Lined(lined, inside)
        } finally {
            listOf(view, matching, shift).forEach { it.release() }
        }
    }

    fun small(photo: Mat): Mat {
        val gray = Mat()
        Imgproc.cvtColor(photo, gray, Imgproc.COLOR_RGB2GRAY)
        if (scale < 1) Imgproc.resize(gray, gray, Size(), scale, scale, Imgproc.INTER_AREA)
        Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
        return gray
    }

    private fun forMatching(view: Mat): Mat = if (evenLight) Mat().also { Imgproc.equalizeHist(view, it) } else view.clone()

    override fun close() { reference.release(); compared.release() }

    private companion object { const val SIDE = 900.0 }
}
