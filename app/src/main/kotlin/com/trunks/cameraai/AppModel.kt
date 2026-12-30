package com.trunks.cameraai

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.content.edit
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.trunks.cameraai.imaging.Bokeh
import com.trunks.cameraai.imaging.Box
import com.trunks.cameraai.imaging.Burst
import com.trunks.cameraai.imaging.ColorGuide
import com.trunks.cameraai.imaging.Corner
import com.trunks.cameraai.imaging.Detection
import com.trunks.cameraai.imaging.DocumentScanner
import com.trunks.cameraai.imaging.Framer
import com.trunks.cameraai.imaging.HdrMerger
import com.trunks.cameraai.imaging.LongExposure
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.NightStacker
import com.trunks.cameraai.imaging.Portrait
import com.trunks.cameraai.imaging.PortraitSettings
import com.trunks.cameraai.imaging.Quad
import com.trunks.cameraai.imaging.ScanStyle
import com.trunks.cameraai.imaging.SceneKind
import com.trunks.cameraai.imaging.Sharpness
import com.trunks.cameraai.imaging.ShotPlan
import com.trunks.cameraai.imaging.SkillId
import com.trunks.cameraai.imaging.cropTo
import com.trunks.cameraai.imaging.shrink
import com.trunks.cameraai.imaging.straighten
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.core.Mat
import org.opencv.core.Size

sealed interface Screen {
    data object Camera : Screen
    /** @param from where the way back leads */
    data class Edit(val uri: Uri, val from: Screen = Camera) : Screen
    /** The photos taken with the app. @param open one to show at once. @param grid whether the way back from it leads through the grid */
    data class Library(val open: Uri? = null, val grid: Boolean = open == null) : Screen
    data object Scan : Screen
}

enum class CameraMode {
    // In the order of the dial, with the most used ones around the middle.
    CARD, DOCUMENT, MANUAL, AI, PHOTO, PORTRAIT, NIGHT, HDR, ACTION, LONG;

    val isScan get() = this == DOCUMENT || this == CARD
    /** Whether the strip of looks is on the main screen. */
    val hasLooks get() = this == PHOTO || isBurst
    /** Whether one press takes several photos. */
    val isBurst get() = this == NIGHT || this == HDR || this == ACTION || this == LONG
}

/** Choices that are remembered between sessions. */
data class Settings(
    val autoSharpen: Boolean = true, val coach: Boolean = true, val grid: Boolean = true, val histogram: Boolean = false,
    val peaks: Boolean = true, val autoScan: Boolean = true, val frame: Boolean = false, val design: FrameDesign = FrameDesign(),
    val shape: Shape = Shape.FOUR_THREE, val look: Look = Look.NONE,
    val stamp: Boolean = false, val raw: Boolean = false, val aperture: Float = 2f, val bokeh: Bokeh = Bokeh.ROUND,
    val strength: Float = 1f,
    /** The histogram in the manual mode, where most people want it. */
    val proHistogram: Boolean = true,
    /** In the AI mode: colour the picture by itself, or only propose it. */
    val aiAuto: Boolean = false,
    /** Long exposures draw moving lights as lines instead of smoothing movement. */
    val trails: Boolean = false,
    /** In the AI mode: take the photo by itself once the angle is right. */
    val aiShutter: Boolean = false,
    /** In the AI mode: cut the photo to a better framing afterwards. */
    val aiFrame: Boolean = false,
    /** In the AI mode: show a pose or an angle as soon as the scene is recognised. */
    val aiPoses: Boolean = true,
    /** In the AI mode: show pictures of better framings to choose from. */
    val aiAngles: Boolean = true,
    /** Names what is in front of the camera and offers what suits it. */
    val scenes: Boolean = true,
    /** Reads QR codes in the photo mode. */
    val codes: Boolean = true,
)

/** [turns] is in clockwise quarter turns. A card has its two sides printed together on one sheet. */
data class ScanPage(val file: File, val quad: Quad, val style: ScanStyle = ScanStyle.COLOR, val turns: Int = 0, val card: Boolean = false, val sign: Placed? = null, val id: String = UUID.randomUUID().toString())

/** What happened to the last photo. [progress] is set while it is being sharpened. */
data class LastShot(val uri: Uri, val thumbnail: Bitmap?, val progress: Float? = null)

class Message(@param:StringRes val text: Int, vararg val args: Any)

class AppModel(app: Application) : AndroidViewModel(app) {
    val media = Media(app)
    val engine = Engine(app)
    val library = Library(app, this, viewModelScope)
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _screen = MutableStateFlow<Screen>(Screen.Camera)
    val screen = _screen.asStateFlow()

    val mode = MutableStateFlow(CameraMode.PHOTO)
    private val _settings = MutableStateFlow(readSettings())
    val settings = _settings.asStateFlow()
    /** Text printed across saved pages, such as "only for opening a bank account". */
    val mark = MutableStateFlow("")

    private val _signature = MutableStateFlow(prefs.getString("signature", null)?.let(Signature::decode))
    /** Kept in the app's own storage, for the next document. */
    val signature = _signature.asStateFlow()

    fun keepSignature(next: Signature) {
        _signature.value = next
        scanSaved = false
        prefs.edit { putString("signature", next.encode()) }
    }

    private val _lastShot = MutableStateFlow<LastShot?>(null)
    val lastShot = _lastShot.asStateFlow()

    private val _pages = MutableStateFlow<List<ScanPage>>(emptyList())
    val pages = _pages.asStateFlow()

    @Volatile var scanSaved = false

    val message = MutableStateFlow<Message?>(null)

    /** Presses of the volume keys, which work as the shutter button. */
    val shutterKey = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    init {
        // Page photos left over from a closed session.
        app.cacheDir.listFiles { f -> f.name.startsWith("page_") || f.name.startsWith("shot_") }?.forEach { it.delete() }
    }

    fun open(screen: Screen) { _screen.value = screen }

    /** The last photo is gone, so the camera shows the one before, or none. */
    fun showLast(shot: LastShot?) { _lastShot.value = shot }

    private val _skill = MutableStateFlow<ActiveSkill?>(null)
    val skill = _skill.asStateFlow()

    /** Sets the camera up for a skill, or for another angle of the one in use. */
    fun useSkill(id: SkillId, angle: Int = 0) {
        val now = _skill.value
        val next = ActiveSkill(id, angle, now?.mode ?: mode.value, now?.before ?: _settings.value)
        _skill.value = next
        // Another angle keeps the colour that was picked.
        change(if (now?.id == id) _settings.value.copy(trails = next.way.trails) else _settings.value.with(next.skill, next.way))
        mode.value = next.way.mode ?: next.skill.mode
    }

    /** Puts everything back as it was. [to] is the mode the user turned to, or null for the one before the skill. */
    fun stopSkill(to: CameraMode? = null) {
        val now = _skill.value ?: return
        _skill.value = null
        change(now.restore(_settings.value))
        mode.value = to ?: now.mode
    }

    fun change(next: Settings) {
        _settings.value = next
        remember(_skill.value?.restore(next) ?: next)
    }

    private fun remember(next: Settings) {
        prefs.edit {
            putBoolean("autoSharpen", next.autoSharpen); putBoolean("coach", next.coach); putBoolean("grid", next.grid)
            putBoolean("histogram", next.histogram); putBoolean("peaks", next.peaks); putBoolean("autoScan", next.autoScan)
            putBoolean("frame", next.frame); next.design.let { d ->
                putString("frameName", d.name); putString("frameNote", d.note); putString("frameStyle", d.style.name); putBoolean("frameClean", d.clean)
                putStringSet("frameParts", d.parts.map { it.name }.toSet())
            }
            putString("shape", next.shape.name); putString("look", next.look.name)
            putBoolean("stamp", next.stamp); putBoolean("raw", next.raw); putFloat("aperture", next.aperture); putString("bokeh", next.bokeh.name)
            putFloat("strength", next.strength); putBoolean("aiColors", next.aiAuto); putBoolean("proHistogram", next.proHistogram); putBoolean("trails", next.trails); putBoolean("aiShutter", next.aiShutter); putBoolean("aiCuts", next.aiFrame); putBoolean("aiPoses", next.aiPoses); putBoolean("aiAngles", next.aiAngles); putBoolean("scenes", next.scenes); putBoolean("codes", next.codes)
        }
    }

    private fun readSettings(): Settings {
        val d = Settings(design = FrameDesign(phoneName()))
        return Settings(
            prefs.getBoolean("autoSharpen", d.autoSharpen), prefs.getBoolean("coach", d.coach), prefs.getBoolean("grid", d.grid),
            prefs.getBoolean("histogram", d.histogram), prefs.getBoolean("peaks", d.peaks), prefs.getBoolean("autoScan", d.autoScan),
            prefs.getBoolean("frame", d.frame), FrameDesign(
                prefs.getString("frameName", null) ?: d.design.name, prefs.getString("frameNote", null) ?: d.design.note,
                prefs.getStringSet("frameParts", null)?.let { on -> FramePart.entries.filter { it.name in on }.toSet() } ?: d.design.parts,
                FrameStyle.entries.find { it.name == prefs.getString("frameStyle", null) } ?: d.design.style, prefs.getBoolean("frameClean", d.design.clean),
            ),
            Shape.entries.find { it.name == prefs.getString("shape", null) } ?: d.shape,
            Look.entries.find { it.name == prefs.getString("look", null) } ?: d.look,
            prefs.getBoolean("stamp", d.stamp), prefs.getBoolean("raw", d.raw), prefs.getFloat("aperture", d.aperture),
            Bokeh.entries.find { it.name == prefs.getString("bokeh", null) } ?: d.bokeh,
            prefs.getFloat("strength", d.strength), prefs.getBoolean("proHistogram", d.proHistogram), prefs.getBoolean("aiColors", d.aiAuto), prefs.getBoolean("trails", d.trails), prefs.getBoolean("aiShutter", d.aiShutter), prefs.getBoolean("aiCuts", d.aiFrame), prefs.getBoolean("aiPoses", d.aiPoses), prefs.getBoolean("aiAngles", d.aiAngles),
            prefs.getBoolean("scenes", d.scenes), prefs.getBoolean("codes", d.codes),
        )
    }

    /** The name the owner sees in the phone's settings, or the model code when there is none. */
    private fun phoneName(): String {
        val app = getApplication<Application>()
        return android.provider.Settings.Global.getString(app.contentResolver, android.provider.Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }
            ?: android.os.Build.MODEL
    }

    fun newShotFile(ending: String = ".jpg"): File =
        File.createTempFile(if (mode.value.isScan) "page_" else "shot_", ending, getApplication<Application>().cacheDir)

    /**
     * Saves the photo with the chosen shape, look and frame, or untouched when none is chosen. When something in it is
     * blurred, a sharpened copy is saved next to it.
     */
    fun photoTaken(file: File, raw: File?, finish: Finish, keepOriginal: Boolean = false) = background(R.string.save_failed) {
        val shot = media.stamp()
        if (raw != null) {
            // The JPEG must survive even when the raw file cannot be stored.
            try {
                if (raw.length() > 0) media.saveRaw(raw, shot) else message.value = Message(R.string.raw_failed)
            } catch (e: IOException) {
                Log.e(TAG, "save raw", e)
                message.value = Message(R.string.raw_failed)
            } finally {
                raw.delete()
            }
        }
        val exif = ExifInterface(file)
        val photo = media.load(file)
        try {
            fun save(picture: Mat, suffix: String) = save(picture, finish, exif, suffix, shot)
            if (keepOriginal && !finish.isPlain) keep(file, photo, shot, ORIGINAL)
            val first = if (finish.isPlain) keep(file, photo, shot) else save(photo, "")
            file.delete()
            _lastShot.value = first
            sharpenBlurred(photo, first) { save(it, SHARP) }
        } finally {
            photo.release()
        }
    }

    /** Saves a sharpened copy next to [first] when something in the photo is blurred. */
    private suspend fun sharpenBlurred(photo: Mat, first: LastShot, save: (Mat) -> LastShot) {
        if (!_settings.value.autoSharpen) return
        val small = shrink(photo, Media.PREVIEW_SIDE)
        val found = engine.detect(small)
        val blurred = Sharpness.blurredObjects(small, found).firstOrNull()?.box
        val everything = found.isEmpty() && Sharpness.measure(small) < Sharpness.BLURRY
        small.release()
        if (blurred == null && !everything) return

        fun report(progress: Float?) = _lastShot.update { if (it?.uri == first.uri) it.copy(progress = progress) else it }
        report(0f)
        try {
            val sharp = engine.sharpen(photo, blurred) { report(it) }
            val second = save(sharp)
            sharp.release()
            _lastShot.update { if (it?.uri == first.uri) second else it }
            message.value = Message(R.string.sharpened_saved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "sharpen", e)
            message.value = Message(R.string.sharpen_failed)
        } finally {
            report(null)
        }
    }

    /** Saves the camera's file as it is. */
    private fun keep(file: File, photo: Mat, shot: String, suffix: String = "") =
        LastShot(media.savePhoto(suffix, shot) { out -> file.inputStream().use { it.copyTo(out) } }, photo.thumbnail())

    private fun save(picture: Mat, finish: Finish, exif: ExifInterface, suffix: String, shot: String): LastShot {
        val styled = PhotoFinisher.style(picture, finish)
        if (finish.frame == null && !finish.stamp) return store(styled, exif, suffix, shot).also { styled.release() }
        // First, so that the framed one is the newest in the gallery. A sharpened copy comes on top of a clean photo that is there already.
        if (finish.frame?.clean == true && suffix != SHARP) store(styled, exif, suffix + CLEAN, shot)
        val done = PhotoFinisher.decorate(styled, finish, exif)
        styled.release()
        return store(done, exif, suffix, shot).also { done.release() }
    }

    private fun store(done: Mat, exif: ExifInterface, suffix: String, shot: String): LastShot {
        val uri = media.savePhoto(done, suffix, shot)
        val saved = LastShot(uri, done.thumbnail())
        // The picture is safe already; losing these details is not worth an error.
        runCatching { media.copyDetails(exif, uri) }.onFailure { Log.w(TAG, "copy details", it) }
        return saved
    }

    /** What is being worked on after a portrait or night photo, or null. */
    val task = MutableStateFlow<Message?>(null)

    /** Saves the untouched photo first, then one with the background blurred. */
    fun portraitTaken(file: File, finish: Finish, aperture: Float, bokeh: Bokeh) = background(R.string.save_failed) {
        val exif = ExifInterface(file)
        val photo = media.load(file)
        try {
            val shot = media.stamp()
            _lastShot.value = keep(file, photo, shot, ORIGINAL)
            file.delete()
            task.value = Message(R.string.blurring)
            val depth = engine.depth(photo)
            val small = shrink(photo, Media.PREVIEW_SIDE)
            val focus = Portrait.autoFocus(depth, engine.detect(small))
            small.release()
            val done = Portrait.render(photo, depth, PortraitSettings(aperture, focus, bokeh))
            depth.release()
            _lastShot.value = save(done, finish, exif, PORTRAIT, shot)
            done.release()
        } finally {
            task.value = null
            photo.release()
        }
    }

    /**
     * The assistant's photo. The photos are joined when there are several, then put level and coloured after what is
     * really in the picture, which shows more than the preview did. The untouched photo is kept as well.
     *
     * @param tilt how far the camera was turned clockwise, or null when it should stay as it is
     */
    fun aiTaken(plan: ShotPlan, files: List<File>, tilt: Float?, finish: Finish) = background(R.string.save_failed) {
        task.value = Message(R.string.ai_working)
        val exif = ExifInterface(files.first())
        val first = media.load(files.first())
        var picture = first
        try {
            val stamp = media.stamp()
            _lastShot.value = keep(files.first(), first, stamp, ORIGINAL)
            if (files.size > 1) try {
                picture = if (plan == ShotPlan.HDR) joinHdr(files) else joinNight(files)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "join photos", e) // one photo is enough to go on with
            }
            val done = ArrayList<String>()
            fun note(text: Int, vararg args: Any) { done += getApplication<Application>().getString(text, *args) }
            if (picture !== first) note(if (plan == ShotPlan.HDR) R.string.ai_did_hdr else R.string.ai_did_night, files.size)
            if (_settings.value.aiFrame && tilt != null && abs(tilt) in LEAST_TILT..MOST_TILT) {
                val level = straighten(picture, tilt)
                if (picture !== first) picture.release()
                picture = level
                note(R.string.ai_did_level, abs(tilt).roundToInt().coerceAtLeast(1))
            }
            var small = shrink(picture, Media.PREVIEW_SIDE)
            var found = engine.detect(small)
            if (_settings.value.aiFrame) better(small, found, finish.ratio)?.let { part ->
                val cut = picture.submat(part.toRect(picture.cols(), picture.rows()))
                val framed = cut.clone()
                cut.release()
                if (picture !== first) picture.release()
                picture = framed
                small.release()
                small = shrink(picture, Media.PREVIEW_SIDE)
                found = engine.detect(small)
                note(R.string.ai_did_frame)
            }
            val advice = if (_settings.value.aiAuto) ColorGuide.advise(small, found, if (plan == ShotPlan.NIGHT) SceneKind.NIGHT else null) else null
            small.release()
            advice?.tips?.take(2)?.forEach { note(it.label) }
            val coloured = if (advice == null) finish else finish.copy(look = advice.look, strength = ColorGuide.STRENGTH, first = advice.first)
            val shot = save(picture, coloured, exif, "", stamp)
            _lastShot.value = shot
            message.value = if (done.isEmpty()) advice?.let { Message(R.string.ai_did_look) } else Message(R.string.ai_did, done.joinToString(", "))
            task.value = null
            if (picture === first || files.size == 1) sharpenBlurred(picture, shot) { save(it, coloured, exif, SHARP, stamp) }
        } finally {
            task.value = null
            if (picture !== first) picture.release()
            first.release()
            files.forEach { it.delete() }
        }
    }

    /** A clearly better part of the photo, in the shape it will be saved in, or null when it is fine as it is. */
    private fun better(photo: Mat, found: List<Detection>, ratio: Float): Box? {
        val shown = cropTo(photo, ratio)
        val w = shown.cols() / photo.cols().toFloat()
        val h = shown.rows() / photo.rows().toFloat()
        val inside = found.mapNotNull { thing ->
            fun x(v: Float) = ((v - (1 - w) / 2) / w).coerceIn(0f, 1f)
            fun y(v: Float) = ((v - (1 - h) / 2) / h).coerceIn(0f, 1f)
            thing.copy(box = Box(x(thing.box.left), y(thing.box.top), x(thing.box.right), y(thing.box.bottom))).takeIf { it.box.width > 0 && it.box.height > 0 }
        }
        val framings = Framer.choose(engine.rate(shown, Framer.PARTS), inside, 1)
        shown.release()
        val box = framings.best.firstOrNull()?.box?.takeIf { framings.gain > Framer.LEAST_GAIN } ?: return null
        return Box((1 - w) / 2 + box.left * w, (1 - h) / 2 + box.top * h, (1 - w) / 2 + box.right * w, (1 - h) / 2 + box.bottom * h)
    }

    /** Joins the photos of one press of the shutter into one. The files are deleted. */
    fun burstTaken(mode: CameraMode, files: List<File>, finish: Finish) = background(R.string.save_failed) {
        task.value = Message(if (mode == CameraMode.ACTION) R.string.choosing else R.string.joining)
        try {
            if (mode == CameraMode.ACTION) return@background keepSharpest(files, finish)
            val exif = ExifInterface(files.first())
            val done = when (mode) {
                CameraMode.HDR -> joinHdr(files)
                CameraMode.LONG -> joinLong(files, _settings.value.trails)
                else -> joinNight(files)
            }
            _lastShot.value = save(done, finish, exif, when (mode) { CameraMode.HDR -> HDR; CameraMode.LONG -> LONG; else -> NIGHT }, media.stamp())
            done.release()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "join photos", e)
            // The moment is gone, so at least keep one of the photos.
            val photo = media.load(files.first())
            _lastShot.value = keep(files.first(), photo, media.stamp())
            photo.release()
            message.value = Message(R.string.night_failed)
        } finally {
            task.value = null
            files.forEach { it.delete() }
        }
    }

    private fun joinNight(files: List<File>): Mat {
        val first = media.load(files.first())
        return NightStacker(first).use { stack ->
            first.release()
            files.drop(1).forEach { add(it, stack.size, stack::add) }
            Log.i(TAG, "night: joined ${stack.used} of ${files.size}")
            stack.finish()
        }
    }

    private fun joinLong(files: List<File>, trails: Boolean): Mat {
        val first = media.load(files.first())
        return LongExposure(first, trails).use { long ->
            first.release()
            files.drop(1).forEach { add(it, long.size, long::add) }
            Log.i(TAG, "long: joined ${long.used} of ${files.size}")
            long.finish()
        }
    }

    private fun add(file: File, size: Size, to: (Mat) -> Boolean) {
        val next = media.load(file)
        if (next.size() == size) to(next)
        next.release()
    }

    private fun joinHdr(files: List<File>): Mat {
        val photos = files.map { media.load(it) }
        return HdrMerger.merge(photos[0], photos.drop(1).filter { it.size() == photos[0].size() }).also { photos.forEach { it.release() } }
    }

    /** Saves the best few of a burst, the very best last so that it is the one shown. */
    private fun keepSharpest(files: List<File>, finish: Finish) {
        val small = files.map { media.load(it, Media.PREVIEW_SIDE) }
        val best = Burst.rank(small, small.map { engine.detect(it) }).take(KEEP)
        small.forEach { it.release() }
        for (i in best.reversed()) {
            val photo = media.load(files[i])
            _lastShot.value = if (finish.isPlain) keep(files[i], photo, media.stamp()) else save(photo, finish, ExifInterface(files[i]), "", media.stamp())
            photo.release()
        }
        message.value = Message(R.string.action_kept, best.size)
    }

    /** @param stay keep the camera open, for scanning a stack of pages or the other side of a card */
    fun pageTaken(file: File, card: Boolean, stay: Boolean) = background(R.string.capture_failed) {
        val photo = media.load(file, Media.PREVIEW_SIDE)
        val quad = DocumentScanner.findPage(photo) ?: Quad.INSET
        photo.release()
        scanSaved = false
        _pages.update { it + ScanPage(file, quad, if (card) ScanStyle.ORIGINAL else ScanStyle.COLOR, card = card) }
        val firstSide = card && _pages.value.count { it.card } % 2 == 1
        if (!stay && !firstSide) _screen.value = Screen.Scan
    }

    fun changePage(page: ScanPage) {
        scanSaved = false
        _pages.update { all -> all.map { if (it.id == page.id) page else it } }
    }

    /** Leaves the page review. Saved pages are cleared, so the next scan starts a new document. */
    fun leaveScan() {
        if (scanSaved) clearPages()
        _screen.value = Screen.Camera
    }

    fun deletePage(page: ScanPage) {
        _pages.update { all -> all.filter { it.id != page.id } }
        page.file.delete()
        if (_pages.value.isEmpty()) _screen.value = Screen.Camera
    }

    private fun clearPages() {
        _pages.value.forEach { it.file.delete() }
        _pages.value = emptyList()
        mark.value = ""
    }

    /** Adds a picture from the gallery as a page. */
    fun importPage(uri: Uri) = background(R.string.open_failed) {
        val file = File.createTempFile("page_", ".jpg", getApplication<Application>().cacheDir)
        val photo = media.load(uri)
        file.outputStream().use { photo.writeJpeg(it) }
        val quad = DocumentScanner.findPage(photo) ?: Quad(Corner(0f, 0f), Corner(1f, 0f), Corner(1f, 1f), Corner(0f, 1f))
        photo.release()
        scanSaved = false
        _pages.update { it + ScanPage(file, quad) }
        _screen.value = Screen.Scan
    }

    private fun background(@StringRes onError: Int, work: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.Default) { work() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "background work", e)
                message.value = Message(onError)
            }
        }
    }

    private fun Mat.thumbnail(): Bitmap = shrink(this, 200).let { m -> m.toBitmap().also { m.release() } }

    companion object {
        const val TAG = "CameraAI"
        const val SHARP = "_net"
        const val ORIGINAL = "_goc"
        /** Without the frame. */
        const val CLEAN = "_sach"
        const val PORTRAIT = "_chandung"
        const val NIGHT = "_dem"
        const val HDR = "_hdr"
        const val LONG = "_phoi"
        const val EDIT = "_edit"
        const val COLLAGE = "_ghep"
        /** How many photos of a burst are kept. */
        const val KEEP = 3
        /** Tilts in degrees that are put right. Less is not visible, and more is probably meant. */
        const val LEAST_TILT = .6f
        const val MOST_TILT = 8f
    }
}
