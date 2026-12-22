package com.trunks.cameraai

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.trunks.cameraai.imaging.Advice
import com.trunks.cameraai.imaging.Box
import com.trunks.cameraai.imaging.CompositionCoach
import com.trunks.cameraai.imaging.Corner
import com.trunks.cameraai.imaging.DocumentScanner
import com.trunks.cameraai.imaging.Quad
import com.trunks.cameraai.imaging.Scene
import com.trunks.cameraai.imaging.meanLuma
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import kotlin.math.abs

/** Looks at preview frames and reports advice for a photo, or the page outline for a document. */
class FrameAnalyzer(
    private val engine: Engine,
    private val motion: Motion,
    private val mode: () -> CameraMode,
    private val mirrored: () -> Boolean,
    private val onAdvice: (Advice, Box?) -> Unit,
    private val onPage: (Quad?) -> Unit,
) : ImageAnalysis.Analyzer {
    private var page: Quad? = null
    private var misses = 0

    override fun analyze(image: ImageProxy) = image.use {
        val upright = it.toUprightRgb()
        // Match the mirrored preview, so left and right mean what the user sees.
        if (mirrored()) Core.flip(upright, upright, 1)
        try {
            if (mode() == CameraMode.DOCUMENT) onPage(steady(DocumentScanner.findPage(upright))) else advise(upright)
        } finally {
            upright.release()
        }
    }

    private fun advise(portrait: Mat) {
        // The screen stays in portrait; turn the frame so the network sees the scene the right way up.
        val turns = motion.quarterTurns
        val scene = portrait.turned(turns)
        val advice = CompositionCoach.advise(Scene(engine.detect(scene), motion.roll, meanLuma(scene), motion.shake))
        scene.release()
        onAdvice(advice, advice.subject?.box?.turnedBack(turns))
    }

    private fun steady(found: Quad?): Quad? {
        val last = page
        if (found == null) {
            if (++misses > 4) page = null
            return page
        }
        misses = 0
        val close = last != null && last.corners.zip(found.corners).all { (a, b) -> abs(a.x - b.x) + abs(a.y - b.y) < 0.08f }
        page = if (close) Quad.of(last!!.corners.zip(found.corners).map { (a, b) -> Corner((a.x + b.x) / 2, (a.y + b.y) / 2) }) else found
        return page
    }
}

private fun ImageProxy.toUprightRgb(): Mat {
    val plane = planes[0]
    val rgba = Mat(height, width, CvType.CV_8UC4, plane.buffer, plane.rowStride.toLong())
    val rgb = Mat()
    Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
    rgba.release()
    return rgb.turned(imageInfo.rotationDegrees / 90).also { rgb.release() }
}

/** A copy turned clockwise by [quarters] quarter turns. */
private fun Mat.turned(quarters: Int): Mat {
    val code = when (quarters) {
        1 -> Core.ROTATE_90_CLOCKWISE
        2 -> Core.ROTATE_180
        3 -> Core.ROTATE_90_COUNTERCLOCKWISE
        else -> return clone()
    }
    return Mat().also { Core.rotate(this, it, code) }
}

/** Where a box found in a picture turned clockwise by [quarters] lies in the original picture. */
internal fun Box.turnedBack(quarters: Int): Box = when (quarters) {
    1 -> Box(top, 1 - right, bottom, 1 - left)
    2 -> Box(1 - right, 1 - bottom, 1 - left, 1 - top)
    3 -> Box(1 - bottom, left, 1 - top, right)
    else -> this
}
