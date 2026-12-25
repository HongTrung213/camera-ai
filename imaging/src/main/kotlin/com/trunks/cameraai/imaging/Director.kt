package com.trunks.cameraai.imaging

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.MatOfFloat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.video.Video

/** Follows the scene while the camera moves, so that a mark on the screen stays on the thing it was put on. */
class SceneTracker {
    private var last: Mat? = null
    /** Where the scene of the first frame is now, as a 2 by 3 matrix in pixels of the small frame. */
    private var move = START.clone()
    private var corners = emptyList<Point>()

    /** @return whether there is enough in the picture to follow */
    fun start(rgb: Mat): Boolean {
        last?.release()
        last = small(rgb).also { corners = corners(it) }
        move = START.clone()
        return corners.size >= FEWEST
    }

    /** @return false when the scene was lost: it changed, or there is nothing to hold on to */
    fun next(rgb: Mat): Boolean {
        val before = last ?: return false
        val now = small(rgb)
        if (now.size() != before.size() || corners.size < FEWEST) { now.release(); return false }
        val from = MatOfPoint2f(*corners.toTypedArray())
        val to = MatOfPoint2f()
        val status = MatOfByte()
        val errors = MatOfFloat()
        Video.calcOpticalFlowPyrLK(before, now, from, to, status, errors, Size(17.0, 17.0), 3)
        val ok = status.toArray()
        val a = from.toArray()
        val b = to.toArray()
        val kept = ok.indices.filter { ok[it].toInt() == 1 && b[it].x in 0.0..now.cols().toDouble() && b[it].y in 0.0..now.rows().toDouble() }
        listOf(from, to, status, errors).forEach { it.release() }
        var held = false
        if (kept.size >= FEWEST) {
            val p = MatOfPoint2f(*Array(kept.size) { a[kept[it]] })
            val q = MatOfPoint2f(*Array(kept.size) { b[kept[it]] })
            val inliers = Mat()
            val step = Calib3d.estimateAffinePartial2D(p, q, inliers, Calib3d.RANSAC, 2.0, 500, .99, 5)
            val agree = if (inliers.empty()) 0 else Core.countNonZero(inliers)
            if (!step.empty() && agree >= max(FEWEST, kept.size / 3)) {
                val m = DoubleArray(6)
                step.get(0, 0, m)
                val size = sqrt(m[0] * m[4] - m[1] * m[3])
                if (size in .6..1.7) {
                    move = join(m, move)
                    val flags = ByteArray(kept.size)
                    inliers.get(0, 0, flags)
                    corners = kept.indices.filter { flags[it].toInt() != 0 }.map { b[kept[it]] }
                    held = true
                }
            }
            listOf(p, q, inliers, step).forEach { it.release() }
        }
        before.release()
        last = now
        if (!held || corners.size < ENOUGH) corners = corners(now)
        return held
    }

    /** Where a part of the first frame is in the newest one. */
    fun place(box: Box): Box {
        val w = last?.cols()?.toDouble() ?: return box
        val h = last?.rows()?.toDouble() ?: return box
        val x = box.centerX * w
        val y = box.centerY * h
        val cx = ((move[0] * x + move[1] * y + move[2]) / w).toFloat()
        val cy = ((move[3] * x + move[4] * y + move[5]) / h).toFloat()
        val size = sqrt(move[0] * move[4] - move[1] * move[3]).toFloat() / 2
        return Box(cx - box.width * size, cy - box.height * size, cx + box.width * size, cy + box.height * size)
    }

    private fun small(rgb: Mat): Mat {
        val scale = SIDE / max(rgb.cols(), rgb.rows())
        val out = Mat()
        Imgproc.resize(rgb, out, Size(Math.round(rgb.cols() * scale).toDouble(), Math.round(rgb.rows() * scale).toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        Imgproc.cvtColor(out, out, Imgproc.COLOR_RGB2GRAY)
        return out
    }

    private fun corners(gray: Mat): List<Point> {
        val found = MatOfPoint()
        Imgproc.goodFeaturesToTrack(gray, found, 120, .01, 7.0)
        return found.toList().also { found.release() }
    }

    private fun join(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        a[0] * b[0] + a[1] * b[3], a[0] * b[1] + a[1] * b[4], a[0] * b[2] + a[1] * b[5] + a[2],
        a[3] * b[0] + a[4] * b[3], a[3] * b[1] + a[4] * b[4], a[3] * b[2] + a[4] * b[5] + a[5],
    )

    private companion object {
        const val SIDE = 288.0
        const val FEWEST = 10
        const val ENOUGH = 50
        val START = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0)
    }
}

enum class Stage {
    /** Waiting for the camera to be held still, or looking for a framing. */
    LOOKING,
    /** There are better framings to choose from, but the user did not want to be led to one. */
    CHOOSING,
    /** The user is on the way to a framing. */
    GUIDING,
    /** The user is there, or no better framing was found here. */
    READY,
    /** There is nothing to see here. */
    NOTHING,
}

/**
 * What the user should do now.
 *
 * @param target the framing to reach, relative to the present picture; it may reach beyond it
 * @param options framings to choose from, relative to the picture in which they were found
 * @param reasons why each of them is better
 * @param chosen number of the option in use, or -1
 * @param found counts how often new options were found, so that pictures of them are made only once
 * @param zoom how much closer the target is than the present picture
 * @param centred the target is in the middle; only its size may still be wrong, which the zoom can put right
 * @param arrived the user has followed the way to the chosen framing
 */
data class Direction(
    val stage: Stage, val hint: Hint, val target: Box? = null, val options: List<Box> = emptyList(), val chosen: Int = -1, val found: Int = 0,
    val zoom: Float = 1f, val centred: Boolean = false, val reasons: List<Better> = emptyList(), val arrived: Boolean = false,
)

/**
 * Finds good framings while the camera is held still and leads the user to the best one at once. The user can pick another
 * of them, or none.
 *
 * @param rate marks for parts of a picture, see [Composer.rate]
 * @param standout what stands out in a picture, see [SubjectFinder.find]
 */
class Director(private val standout: (Mat) -> Box? = { null }, private val rate: (Mat, List<Box>) -> FloatArray) {
    private val tracker = SceneTracker()
    private var stage = Stage.LOOKING
    private var options = emptyList<Box>()
    private var reasons = emptyList<Better>()
    private var chosen = -1
    private var target: Box? = null
    private var hint = Hint.SEARCHING
    private var calmSince = -1L
    private var plannedAt = -1L
    private var stageAt = 0L
    private var lost = 0
    /** Whether the user followed the way to a framing to its end. */
    private var arrived = false
    private var finds = 0
    private var size: Size? = null

    /** Another of the options, picked by the user. */
    fun pick(option: Int, now: Long) {
        if (stage != Stage.GUIDING && stage != Stage.CHOOSING) return
        val box = options.getOrNull(option) ?: return
        chosen = option
        target = box
        stage = Stage.GUIDING
        stageAt = now
    }

    /** Gives up the way to the chosen framing. The others can still be picked. */
    fun leave(now: Long) {
        if (stage != Stage.GUIDING) return
        stage = Stage.CHOOSING
        stageAt = now
        hint = Hint.SEARCHING
        target = null
        chosen = -1
    }

    fun reset() { options = emptyList(); reasons = emptyList(); look(-1L) }

    /**
     * @param shake angular speed in rad/s
     * @param now time in milliseconds
     * @param canZoom whether the camera can still go closer
     * @param found what the detector sees in this frame
     */
    fun next(frame: Mat, found: List<Detection>, shake: Float, now: Long, canZoom: Boolean = true): Direction {
        if (frame.size() != size) { size = frame.size(); reset() }
        val held = if (stage == Stage.LOOKING) false else tracker.next(frame)
        if (stage != Stage.LOOKING) {
            // One blurred frame does not mean that the scene has gone.
            lost = if (held) 0 else lost + 1
            if (lost > 2) look(now)
        }
        when (stage) {
            Stage.LOOKING -> {
                if (shake > CALM) calmSince = -1 else if (calmSince < 0) calmSince = now
                if (calmSince >= 0 && now - calmSince >= HOLD) plan(frame, found, now)
            }
            Stage.GUIDING -> if (held) {
                val box = tracker.place(checkNotNull(target))
                val near = onSpot(box)
                val fits = box.width > 1 / RIGHT_SIZE && box.width < RIGHT_SIZE || box.width < 1 && !canZoom
                when {
                    near && fits -> if (shake < CALM) { rest(Stage.READY, Hint.GOOD, frame, now); arrived = true }
                    // The user has turned to something else, or does not want this one.
                    abs(box.centerX - .5f) > .8f || abs(box.centerY - .5f) > .8f || now - stageAt > PATIENCE -> look(now)
                }
            }
            Stage.CHOOSING, Stage.READY, Stage.NOTHING -> {
                val box = tracker.place(Framer.WHOLE)
                val moved = max(abs(box.centerX - .5f), abs(box.centerY - .5f)) > LEFT_SPOT || box.width !in 1 / 1.22f..1.22f
                // Now and then something new comes into the picture by itself. But whoever has arrived wants to take the photo.
                val old = when {
                    stage == Stage.NOTHING -> 1200L
                    // Nor is anybody led again who has just said no.
                    arrived || stage == Stage.CHOOSING -> Long.MAX_VALUE
                    else -> 2500L
                }
                if (moved || now - stageAt > old) look(if (moved) -1L else now)
            }
        }
        val box = target.takeIf { stage == Stage.GUIDING }?.let(tracker::place) ?: return Direction(stage, hint, null, options, chosen, finds, reasons = reasons, arrived = arrived)
        hint = towards(box)
        return Direction(stage, hint, box, options, chosen, finds, 1 / box.width, onSpot(box), reasons)
    }

    /** The options found last stay until there are new ones, so that they do not flicker. */
    private fun look(calm: Long) {
        // The last words stay until there is something new to say, unless they were about a place that is gone.
        if (calm < 0 || stage == Stage.GUIDING) hint = Hint.SEARCHING
        stage = Stage.LOOKING
        target = null
        chosen = -1
        arrived = false
        calmSince = calm
        plannedAt = -1
        lost = 0
    }

    private fun plan(frame: Mat, found: List<Detection>, now: Long) {
        if (plannedAt >= 0 && now - plannedAt < 350) return
        plannedAt = now
        val whole = Framer.makeWhole(found)
        if (whole != null) {
            rest(Stage.CHOOSING, Hint.SEARCHING, frame, now)
            return lead(whole)
        }
        // A bare wall or a covered lens.
        if (found.isEmpty() && !tracker.start(frame)) return rest(Stage.NOTHING, Hint.NOTHING_HERE, frame, now)
        val scout = Scout(found, standout(frame), Lay.of(frame))
        val better = scout.choose(rate(frame, scout.parts))
        if (better.isEmpty()) return rest(Stage.READY, Hint.GOOD, frame, now)
        rest(Stage.CHOOSING, Hint.SEARCHING, frame, now)
        options = better.map { it.box }
        reasons = better.map { it.why }
        finds++
        chosen = 0
        lead(options[0])
    }

    private fun lead(to: Box) {
        stage = Stage.GUIDING
        target = to
    }

    private fun rest(at: Stage, say: Hint, frame: Mat, now: Long) {
        stage = at
        hint = say
        stageAt = now
        target = null
        options = emptyList()
        reasons = emptyList()
        chosen = -1
        arrived = false
        lost = 0
        tracker.start(frame)
    }

    /** The one thing to do next. It changes only when something else has become clearly more important. */
    private fun towards(box: Box): Hint {
        val dx = box.centerX - .5f
        val dy = box.centerY - .5f
        val sideways = abs(dx) * if (hint == Hint.PAN_LEFT || hint == Hint.PAN_RIGHT) 1.5f else 1f
        val upright = abs(dy) * if (hint == Hint.TILT_UP || hint == Hint.TILT_DOWN) 1.5f else 1f
        return when {
            onSpot(box) -> if (box.width < 1) Hint.MOVE_CLOSER else Hint.MOVE_BACK
            sideways >= upright -> if (dx > 0) Hint.PAN_RIGHT else Hint.PAN_LEFT
            else -> if (dy > 0) Hint.TILT_DOWN else Hint.TILT_UP
        }
    }

    private fun onSpot(box: Box) = abs(box.centerX - .5f) < ON_SPOT && abs(box.centerY - .5f) < ON_SPOT

    private companion object {
        /** How near the middle of the target must be to the middle of the picture. */
        const val ON_SPOT = .045f
        const val LEFT_SPOT = .13f
        const val RIGHT_SIZE = 1.1f
        const val CALM = .3f
        const val HOLD = 350L
        const val PATIENCE = 14_000L
    }
}
