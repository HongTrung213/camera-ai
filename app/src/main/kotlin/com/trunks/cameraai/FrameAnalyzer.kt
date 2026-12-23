package com.trunks.cameraai

import android.graphics.Bitmap
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.trunks.cameraai.imaging.Advice
import com.trunks.cameraai.imaging.Assist
import com.trunks.cameraai.imaging.Box
import com.trunks.cameraai.imaging.CompositionCoach
import com.trunks.cameraai.imaging.Corner
import com.trunks.cameraai.imaging.DocumentScanner
import com.trunks.cameraai.imaging.Hint
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.Quad
import com.trunks.cameraai.imaging.Scene
import com.trunks.cameraai.imaging.meanLuma
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import kotlin.math.abs

/** What the coach sees, with boxes in the frame as shown on screen. [target] is a point: a box without size. */
class Sight(val advice: Advice, val subject: Box?, val target: Box?, val look: Look)

data class Assists(val histogram: Boolean = false, val peaks: Boolean = false)
class AssistFrame(val histogram: FloatArray?, val peaks: Bitmap?)

/** Looks at preview frames and reports advice for a photo, or the page outline for a document. */
class FrameAnalyzer(
    private val engine: Engine,
    private val motion: Motion,
    private val mode: () -> CameraMode,
    private val mirrored: () -> Boolean,
    private val onAdvice: (Sight) -> Unit,
    private val onPage: (Quad?) -> Unit,
    private val assists: () -> Assists,
    private val onAssist: (AssistFrame) -> Unit,
) : ImageAnalysis.Analyzer {
    private var page: Quad? = null
    private var misses = 0

    override fun analyze(image: ImageProxy) = image.use {
        val upright = it.toUprightRgb()
        // Match the mirrored preview, so left and right mean what the user sees.
        if (mirrored()) Core.flip(upright, upright, 1)
        try {
            if (mode().isScan) onPage(steady(DocumentScanner.findPage(upright)))
            else {
                assist(upright)
                advise(upright)
            }
        } finally {
            upright.release()
        }
    }

    private fun assist(frame: Mat) {
        val wanted = assists()
        val peaks = if (wanted.peaks) Assist.focusPeaks(frame).let { m -> m.toOverlay().also { m.release() } } else null
        onAssist(AssistFrame(if (wanted.histogram) Assist.histogram(frame) else null, peaks))
    }

    private fun advise(portrait: Mat) {
        // The screen stays in portrait; turn the frame so the network sees the scene the right way up.
        val turns = motion.quarterTurns
        val scene = portrait.turned(turns)
        val found = engine.detect(scene)
        val luma = meanLuma(scene)
        val advice = CompositionCoach.advise(Scene(found, motion.roll, luma, motion.shake))
        scene.release()
        val box = advice.subject?.box
        // The guide to aim for, as a spot at the subject's own height.
        val target = if (box != null && (advice.hint == Hint.PAN_LEFT || advice.hint == Hint.PAN_RIGHT)) {
            advice.targetX?.let { Box(it, box.centerY, it, box.centerY).turnedBack(turns) }
        } else null
        onAdvice(Sight(advice, box?.turnedBack(turns), target, Look.suggest(found, luma)))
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

/** An RGBA picture as a bitmap that keeps its transparent parts. */
private fun Mat.toOverlay(): Bitmap = Bitmap.createBitmap(cols(), rows(), Bitmap.Config.ARGB_8888).also { Utils.matToBitmap(this, it, true) }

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
