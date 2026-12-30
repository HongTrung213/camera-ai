package com.trunks.cameraai

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.trunks.cameraai.imaging.Assist
import com.trunks.cameraai.imaging.Body
import com.trunks.cameraai.imaging.Box
import com.trunks.cameraai.imaging.Coaching
import com.trunks.cameraai.imaging.CodeReader
import com.trunks.cameraai.imaging.ColorAdvice
import com.trunks.cameraai.imaging.ColorGuide
import com.trunks.cameraai.imaging.CompositionCoach
import com.trunks.cameraai.imaging.Corner
import com.trunks.cameraai.imaging.Detection
import com.trunks.cameraai.imaging.Direction
import com.trunks.cameraai.imaging.Director
import com.trunks.cameraai.imaging.DocumentScanner
import com.trunks.cameraai.imaging.Goal
import com.trunks.cameraai.imaging.Hint
import com.trunks.cameraai.imaging.HintStabilizer
import com.trunks.cameraai.imaging.IdeaCoach
import com.trunks.cameraai.imaging.Lesson
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.Place
import com.trunks.cameraai.imaging.PlaceMemory
import com.trunks.cameraai.imaging.Quad
import com.trunks.cameraai.imaging.Say
import com.trunks.cameraai.imaging.Scene
import com.trunks.cameraai.imaging.SceneKind
import com.trunks.cameraai.imaging.SceneMemory
import com.trunks.cameraai.imaging.SceneTag
import com.trunks.cameraai.imaging.ShotPlan
import com.trunks.cameraai.imaging.ShotPlanner
import com.trunks.cameraai.imaging.SkillCoach
import com.trunks.cameraai.imaging.SkillId
import com.trunks.cameraai.imaging.Stage
import com.trunks.cameraai.imaging.Steady
import com.trunks.cameraai.imaging.SteadyEyes
import com.trunks.cameraai.imaging.Surveyor
import com.trunks.cameraai.imaging.View
import com.trunks.cameraai.imaging.cropTo
import com.trunks.cameraai.imaging.meanLuma
import kotlin.math.abs
import kotlin.math.roundToInt
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * What the coach sees, with boxes in the frame as shown on screen.
 *
 * @param hint the one thing to do now
 * @param direction the way to a better framing, when no fixed one was asked for
 * @param frames pictures of the framings to choose from
 * @param tip another height or slant that would suit the subject
 * @param coaching the way to the pose the user chose
 * @param people how many are in the picture
 * @param bodies how the people hold themselves, in the AI mode
 * @param found everything recognised, and the picture's [aspect] and the camera's [pitch]
 * @param scene what the picture shows, and the text of a QR [code] in it
 * @param skill what suits the picture, and its [angle]
 */
class Sight(
    val hint: Hint, val subject: Detection?, val tilt: Float?, val luma: Double, val color: ColorAdvice, val lesson: Lesson?, val direction: Direction?, val tip: Hint?,
    val skill: SkillId?, val angle: Int, val plan: ShotPlan, val place: Place?, val coaching: Coaching?, val people: Int,
    val bodies: List<Body>, val aspect: Float, val frames: List<FramePick>,
    val scene: SceneTag?, val code: String?,
)

data class Assists(val histogram: Boolean = false, val peaks: Boolean = false)
class AssistFrame(val histogram: FloatArray?, val peaks: Bitmap?)

/** Looks at preview frames and reports advice for a photo, or the page outline for a document. */
class FrameAnalyzer(
    private val engine: Engine,
    private val motion: Motion,
    private val mode: () -> CameraMode,
    private val mirrored: () -> Boolean,
    private val goal: () -> Goal?,
    /** Shape of the photo, long side over short side. */
    private val ratio: () -> Float,
    /** Whether the user wants advice, and whether the camera can still go closer. */
    private val coach: () -> Boolean,
    private val canZoom: () -> Boolean,
    /** Whether to look for a better part of the picture. */
    private val framing: () -> Boolean,
    /** The pose the user chose, and the focal length in use. */
    private val chosen: () -> IdeaCoach?,
    private val mm: () -> Float,
    /** Whether to name the scene, and whether to read QR codes. */
    private val names: () -> Boolean,
    private val codes: () -> Boolean,
    private val onAdvice: (Sight) -> Unit,
    private val onPage: (Quad?) -> Unit,
    private val assists: () -> Assists,
    private val onAssist: (AssistFrame) -> Unit,
    private val wantsThumbs: () -> Boolean,
    private val onThumbs: (Map<Look, Bitmap>) -> Unit,
) : ImageAnalysis.Analyzer {
    private var page: Quad? = null
    private var misses = 0
    private val thumbs = LookThumbs()
    private var thumbsAt = 0L
    private val kind = Steady(SceneKind.OTHER, 3)
    private var color: ColorAdvice? = null
    private var colorAt = 0L
    private val skill = Steady<SkillId?>(null, 5)
    private val angle = Steady(0, 4)
    private val plan = Steady(ShotPlan.ONE, 5)
    private val director = Director(engine::standout, engine::rate)
    private val eyes = SteadyEyes()
    private val tip = Steady<Hint?>(null, 6)
    private val say = HintStabilizer(Hint.SEARCHING, 3)
    private var found = emptyList<Detection>()
    private var detectedAt = 0L
    private var lesson: Lesson? = null
    private var taught: Goal? = null
    private var crooked = false

    override fun analyze(image: ImageProxy) = image.use {
        val upright = it.toUprightRgb()
        // Match the mirrored preview, so left and right mean what the user sees.
        if (mirrored()) Core.flip(upright, upright, 1)
        try {
            if (mode().isScan) onPage(steady(DocumentScanner.findPage(upright)))
            else {
                assist(upright)
                val now = SystemClock.elapsedRealtime()
                if (now - thumbsAt > 700 && wantsThumbs()) { thumbsAt = now; onThumbs(thumbs.make(upright)) }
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
        // Only what will be in the photo counts.
        val shown = cropTo(portrait, ratio())
        val w = shown.cols() / portrait.cols().toFloat()
        val h = shown.rows() / portrait.rows().toFloat()
        // The screen stays in portrait; turn the frame so the network sees the scene the right way up.
        val turns = motion.quarterTurns
        val scene = shown.turned(turns)
        shown.release()
        fun onScreen(box: Box) = box.turnedBack(turns).let { Box((1 - w) / 2 + it.left * w, (1 - h) / 2 + it.top * h, (1 - w) / 2 + it.right * w, (1 - h) / 2 + it.bottom * h) }
        val aspect = scene.cols() / scene.rows().toFloat()
        val now = SystemClock.elapsedRealtime()
        // On the way to a framing only the mark on the screen has to keep up, so look at the things less often.
        if (!guiding || now - detectedAt > 400) {
            detectedAt = now
            found = eyes.next(engine.detect(scene))
        }
        val luma = meanLuma(scene)
        val seen = Scene(found, motion.roll, luma, motion.shake, motion.pitch.takeIf { !mirrored() })
        val subject = CompositionCoach.pickSubject(found)
        val tilt = motion.roll?.let(CompositionCoach::tiltFromLevel)
        val color = color(scene, found)
        val fitting = skill.next(SkillCoach.suggest(color.kind, found, aspect))
        val best = fitting?.let { id -> angle.next(SkillCoach.bestAngle(id, id.skill.angles.map { it.goal }, found, seen.pitchDegrees)).coerceAtMost(id.skill.angles.lastIndex) } ?: 0
        val goal = goal()
        if (goal != taught) { taught = goal; lesson = null }
        lesson = goal?.let { SkillCoach.teach(it, seen, aspect, lesson) }
        val direction = if (goal != null || !coach() || !framing()) null else {
            if (anew) { anew = false; director.reset() }
            asked?.let { asked = null; if (it < 0) director.leave(now) else director.pick(it, now) }
            director.next(scene, found, motion.shake, now, canZoom())
        }
        if (direction == null && pictured != 0) { director.reset(); frames = emptyList(); pictured = 0 }
        // The pictures are made from the frame in which the framings were found.
        if (direction != null && (direction.found != pictured || direction.options.size != frames.size)) {
            pictured = direction.found
            frames = direction.options.mapIndexed { i, box -> FramePick(picture(scene, box), direction.reasons[i]) }
        }
        guiding = direction?.stage == Stage.GUIDING
        val shots = plan.next(ShotPlanner.plan(scene, color.kind))
        val naming = names()
        if (!naming) { scenes = SceneMemory(); tag = null }
        if ((naming || mode() == CameraMode.AI) && now - placedAt > 900 && motion.shake < .8f) {
            placedAt = now
            val seen = engine.read(scene)
            if (mode() == CameraMode.AI) places.next(engine.places.match(seen))
            if (naming) tag = scenes.next(engine.scenes.match(seen), found)
        }
        if (!codes()) code = null
        else if (now - codeAt > 600) {
            val read = codeReader.read(scene)
            // A code that is hard to read must not flicker.
            codeAt = now
            if (read != null) { code = read; codeSeen = now } else if (now - codeSeen > 3000) code = null
        }
        val people = people(found)
        val leading = chosen()
        // While a pose is copied every movement counts; before that a look now and then is enough.
        if (mode() != CameraMode.AI || people.isEmpty()) { bodies = emptyList(); parts = 0 }
        else if (leading != null || now - posedAt > 400) {
            posedAt = now
            val read = people.take(leading?.shape?.figures?.size ?: 3).map { engine.body(scene, it) }
            bodies = read.filter { it.at.size >= 3 }
            parts = read.count { !it.hasFace }
        }
        val coaching = leading?.let { coach -> coach(coach, scene, people, tilt, turns, luma, if (turns % 2 == 0) h else w) }
        scene.release()
        val hint = say.next(hint(luma, tilt, lesson, direction))
        val high = subject?.let { thing -> seen.pitchDegrees?.let { CompositionCoach.angle(thing, it) } }.takeIf { goal == null }
        onAdvice(
            Sight(
                hint, subject?.let { it.copy(box = onScreen(it.box)) }, tilt, luma, color, lesson?.let { Lesson(it.checks, it.subject?.let(::onScreen), it.frame?.let(::onScreen)) },
                direction?.copy(target = direction.target?.let(::onScreen)), tip.next(high), fitting, best, shots, places.place, coaching, crowd.next((people.size - parts).coerceAtLeast(0)),
                bodies, aspect, frames, tag, code,
            ),
        )
    }

    /** Goes to one of the framings, or with -1 to none. Called from the screen. */
    fun pick(option: Int) { asked = option }

    /** Looks for framings from the beginning. Called from the screen. */
    fun lookAgain() { anew = true }

    private fun picture(scene: Mat, box: Box): Bitmap {
        // What lies outside the present picture is not known yet and stays dark.
        val whole = Mat()
        val x = maxOf(0f, -box.left, box.right - 1)
        val y = maxOf(0f, -box.top, box.bottom - 1)
        val across = (x * scene.cols()).roundToInt()
        val upright = (y * scene.rows()).roundToInt()
        Core.copyMakeBorder(scene, whole, upright, upright, across, across, Core.BORDER_CONSTANT, Scalar(38.0, 38.0, 42.0))
        val part = whole.submat(Box((box.left + x) / (1 + 2 * x), (box.top + y) / (1 + 2 * y), (box.right + x) / (1 + 2 * x), (box.bottom + y) / (1 + 2 * y)).toRect(whole.cols(), whole.rows()))
        val small = Mat()
        Imgproc.resize(part, small, Size(THUMB * part.cols() / part.rows(), THUMB), 0.0, 0.0, Imgproc.INTER_AREA)
        return small.toBitmap().also { part.release(); small.release(); whole.release() }
    }

    @Volatile private var asked: Int? = null
    @Volatile private var anew = false
    private var frames = emptyList<FramePick>()
    /** Number of the find the pictures are of. */
    private var pictured = 0
    private var guiding = false
    private val places = PlaceMemory()
    private var placedAt = 0L
    private var scenes = SceneMemory()
    private var tag: SceneTag? = null
    private val codeReader by lazy { CodeReader() }
    private var code: String? = null
    private var codeAt = 0L
    private var codeSeen = 0L
    private val crowd = Steady(0, 4)
    private var bodies = emptyList<Body>()
    private var posedAt = 0L
    /** How many of the people are only a hand or a leg. */
    private var parts = 0
    private var saying = Steady(Say.COME_IN, 3)
    private var led: IdeaCoach? = null

    /** The people the photo is about, the largest first. */
    private fun people(found: List<Detection>): List<Box> {
        val all = found.filter { it.isPerson && it.box.area > .006f && it.box.height > .15f }.map { it.box }.sortedByDescending { it.area }
        return all.filter { it.area > all.first().area * .3f }
    }

    /** @param kept the part of the preview's long or short side, whichever is upright now, that will be in the photo */
    private fun coach(coach: IdeaCoach, scene: Mat, people: List<Box>, tilt: Float?, turns: Int, luma: Double, kept: Float): Coaching {
        if (led !== coach) { led = coach; saying = Steady(Say.COME_IN, 3) }
        val front = mirrored()
        val tall = kept * Surveyor.LONG_SIDE * if (turns % 2 == 0) 1f else .75f
        // The front camera looks the other way, and its focal length is not on the ring.
        val pitch = motion.pitch?.let { if (front) -it else it }
        val main = people.firstOrNull()?.let { box ->
            // Face and chest, where the light matters.
            val part = scene.submat(Box(box.left + box.width * .25f, box.top, box.right - box.width * .25f, box.top + box.height * .4f).toRect(scene.cols(), scene.rows()))
            meanLuma(part).also { part.release() }
        }
        val dark = main != null && main < 70 && luma > main * 1.7
        val fresh = coach.next(View(bodies, scene.cols() / scene.rows().toFloat(), mm().takeIf { it > 0 && !front } ?: FRONT_MM, tall, pitch, tilt?.let { if (front) -it else it }, dark))
        // Changes of what to do wait a moment; the numbers do not.
        val calm = saying.next(fresh.say)
        return if (calm == fresh.say) fresh else fresh.copy(say = calm)
    }

    /** The most important thing first: light, then how the phone is held, then the framing. */
    private fun hint(luma: Double, tilt: Float?, lesson: Lesson?, direction: Direction?): Hint {
        val mode = mode()
        if (luma > 225) return Hint.TOO_BRIGHT
        // These modes can do with little light.
        if (luma < 38 && mode != CameraMode.AI && mode != CameraMode.NIGHT && mode != CameraMode.LONG) return Hint.TOO_DARK
        lesson?.hint?.let { if (it != Hint.GOOD || direction == null) return it }
        if (direction != null && direction.stage != Stage.READY && direction.hint != Hint.SEARCHING) return direction.hint
        // Without a goal there is nothing to praise.
        val calm = direction?.hint ?: if (lesson != null) Hint.GOOD else Hint.SEARCHING
        if (tilt == null) return calm
        crooked = abs(tilt) < 25 && abs(tilt) > if (crooked) 1.5f else 3f
        return if (!crooked) calm else if (tilt > 0) Hint.ROTATE_COUNTERCLOCKWISE else Hint.ROTATE_CLOCKWISE
    }

    /** Colour changes slowly, so it is worked out a few times a second and moves there gently. */
    private fun color(scene: Mat, found: List<Detection>): ColorAdvice {
        val now = SystemClock.elapsedRealtime()
        color?.let { if (now - colorAt < 350) return it }
        colorAt = now
        val fresh = ColorGuide.advise(scene, found)
        val before = color
        val steady = kind.next(fresh.kind)
        val first = if (before == null) fresh.first else ColorGuide.ease(before.first, fresh.first)
        return ColorAdvice(steady, first, ColorGuide.look(steady)).also { color = it }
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

/** What most front cameras have. */
private const val FRONT_MM = 25f
/** Height of the pictures of framings in pixels. */
private const val THUMB = 168.0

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
