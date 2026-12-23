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
import com.trunks.cameraai.imaging.Burst
import com.trunks.cameraai.imaging.Corner
import com.trunks.cameraai.imaging.DocumentScanner
import com.trunks.cameraai.imaging.HdrMerger
import com.trunks.cameraai.imaging.LongExposure
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.NightStacker
import com.trunks.cameraai.imaging.Portrait
import com.trunks.cameraai.imaging.PortraitSettings
import com.trunks.cameraai.imaging.Quad
import com.trunks.cameraai.imaging.ScanStyle
import com.trunks.cameraai.imaging.Sharpness
import com.trunks.cameraai.imaging.SkillId
import com.trunks.cameraai.imaging.shrink
import java.io.File
import java.io.IOException
import java.util.UUID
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
    data class Edit(val uri: Uri) : Screen
    data object Scan : Screen
}

enum class CameraMode {
    AI, PHOTO, PORTRAIT, NIGHT, HDR, ACTION, LONG, MANUAL, DOCUMENT, CARD;

    val isScan get() = this == DOCUMENT || this == CARD
    /** Whether the strip of looks is on the main screen. */
    val hasLooks get() = this == PHOTO || isBurst
    /** Whether one press takes several photos. */
    val isBurst get() = this == NIGHT || this == HDR || this == ACTION || this == LONG
}

/** Choices that are remembered between sessions. */
data class Settings(
    val autoSharpen: Boolean = true, val coach: Boolean = true, val grid: Boolean = true, val histogram: Boolean = false,
    val peaks: Boolean = true, val autoScan: Boolean = true, val frame: Boolean = false, val frameName: String = "",
    val shape: Shape = Shape.FOUR_THREE, val look: Look = Look.NONE,
    val stamp: Boolean = false, val raw: Boolean = false, val aperture: Float = 2f, val bokeh: Bokeh = Bokeh.ROUND,
    val strength: Float = 1f,
    /** The histogram in the manual mode, where most people want it. */
    val proHistogram: Boolean = true,
    /** In the AI mode: colour the picture by itself, or only propose it. */
    val aiAuto: Boolean = true,
    /** Long exposures draw moving lights as lines instead of smoothing movement. */
    val trails: Boolean = false,
)

/** [turns] is in clockwise quarter turns. A card has its two sides printed together on one sheet. */
data class ScanPage(val file: File, val quad: Quad, val style: ScanStyle = ScanStyle.COLOR, val turns: Int = 0, val card: Boolean = false, val id: String = UUID.randomUUID().toString())

/** What happened to the last photo. [progress] is set while it is being sharpened. */
data class LastShot(val uri: Uri, val thumbnail: Bitmap?, val progress: Float? = null)

class Message(@param:StringRes val text: Int, vararg val args: Any)

class AppModel(app: Application) : AndroidViewModel(app) {
    val media = Media(app)
    val engine = Engine(app)
    private val store = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _screen = MutableStateFlow<Screen>(Screen.Camera)
    val screen = _screen.asStateFlow()

    val mode = MutableStateFlow(CameraMode.PHOTO)
    private val _settings = MutableStateFlow(readSettings())
    val settings = _settings.asStateFlow()
    /** Text printed across saved pages, such as "only for opening a bank account". */
    val mark = MutableStateFlow("")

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
        store.edit {
            putBoolean("autoSharpen", next.autoSharpen); putBoolean("coach", next.coach); putBoolean("grid", next.grid)
            putBoolean("histogram", next.histogram); putBoolean("peaks", next.peaks); putBoolean("autoScan", next.autoScan)
            putBoolean("frame", next.frame); putString("frameName", next.frameName)
            putString("shape", next.shape.name); putString("look", next.look.name)
            putBoolean("stamp", next.stamp); putBoolean("raw", next.raw); putFloat("aperture", next.aperture); putString("bokeh", next.bokeh.name)
            putFloat("strength", next.strength); putBoolean("aiAuto", next.aiAuto); putBoolean("proHistogram", next.proHistogram); putBoolean("trails", next.trails)
        }
    }

    private fun readSettings(): Settings {
        val d = Settings(frameName = phoneName())
        return Settings(
            store.getBoolean("autoSharpen", d.autoSharpen), store.getBoolean("coach", d.coach), store.getBoolean("grid", d.grid),
            store.getBoolean("histogram", d.histogram), store.getBoolean("peaks", d.peaks), store.getBoolean("autoScan", d.autoScan),
            store.getBoolean("frame", d.frame), store.getString("frameName", null) ?: d.frameName,
            Shape.entries.find { it.name == store.getString("shape", null) } ?: d.shape,
            Look.entries.find { it.name == store.getString("look", null) } ?: d.look,
            store.getBoolean("stamp", d.stamp), store.getBoolean("raw", d.raw), store.getFloat("aperture", d.aperture),
            Bokeh.entries.find { it.name == store.getString("bokeh", null) } ?: d.bokeh,
            store.getFloat("strength", d.strength), store.getBoolean("proHistogram", d.proHistogram), store.getBoolean("aiAuto", d.aiAuto), store.getBoolean("trails", d.trails),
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
        if (raw != null) {
            // The JPEG must survive even when the raw file cannot be stored.
            try {
                if (raw.length() > 0) media.saveRaw(raw) else message.value = Message(R.string.raw_failed)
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
            fun save(picture: Mat, suffix: String) = save(picture, finish, exif, suffix)
            if (keepOriginal && !finish.isPlain) keep(file, photo, ORIGINAL)
            val first = if (finish.isPlain) keep(file, photo) else save(photo, "")
            file.delete()
            _lastShot.value = first
            if (!_settings.value.autoSharpen) return@background
            val small = shrink(photo, Media.PREVIEW_SIDE)
            val found = engine.detect(small)
            val blurred = Sharpness.blurredObjects(small, found).firstOrNull()?.box
            val everything = found.isEmpty() && Sharpness.measure(small) < Sharpness.BLURRY
            small.release()
            if (blurred == null && !everything) return@background

            fun report(progress: Float?) = _lastShot.update { if (it?.uri == first.uri) it.copy(progress = progress) else it }
            report(0f)
            try {
                val sharp = engine.sharpen(photo, blurred) { report(it) }
                val second = save(sharp, SHARP)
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
        } finally {
            photo.release()
        }
    }

    /** Saves the camera's file as it is. */
    private fun keep(file: File, photo: Mat, suffix: String = "") =
        LastShot(media.savePhoto(suffix) { out -> file.inputStream().use { it.copyTo(out) } }, photo.thumbnail())

    private fun save(picture: Mat, finish: Finish, exif: ExifInterface, suffix: String): LastShot {
        val done = PhotoFinisher.finish(picture, finish, exif)
        val uri = media.savePhoto(done, suffix)
        val shot = LastShot(uri, done.thumbnail())
        done.release()
        // The picture is safe already; losing these details is not worth an error.
        runCatching { media.copyDetails(exif, uri) }.onFailure { Log.w(TAG, "copy details", it) }
        return shot
    }

    /** What is being worked on after a portrait or night photo, or null. */
    val task = MutableStateFlow<Message?>(null)

    /** Saves the untouched photo first, then one with the background blurred. */
    fun portraitTaken(file: File, finish: Finish, aperture: Float, bokeh: Bokeh) = background(R.string.save_failed) {
        val exif = ExifInterface(file)
        val photo = media.load(file)
        try {
            _lastShot.value = keep(file, photo, ORIGINAL)
            file.delete()
            task.value = Message(R.string.blurring)
            val depth = engine.depth(photo)
            val small = shrink(photo, Media.PREVIEW_SIDE)
            val focus = Portrait.autoFocus(depth, engine.detect(small))
            small.release()
            val done = Portrait.render(photo, depth, PortraitSettings(aperture, focus, bokeh))
            depth.release()
            _lastShot.value = save(done, finish, exif, PORTRAIT)
            done.release()
        } finally {
            task.value = null
            photo.release()
        }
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
            _lastShot.value = save(done, finish, exif, when (mode) { CameraMode.HDR -> HDR; CameraMode.LONG -> LONG; else -> NIGHT })
            done.release()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "join photos", e)
            // The moment is gone, so at least keep one of the photos.
            val photo = media.load(files.first())
            _lastShot.value = keep(files.first(), photo)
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
            _lastShot.value = if (finish.isPlain) keep(files[i], photo) else save(photo, finish, ExifInterface(files[i]), "")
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
        const val PORTRAIT = "_chandung"
        const val NIGHT = "_dem"
        const val HDR = "_hdr"
        const val LONG = "_phoi"
        /** How many photos of a burst are kept. */
        const val KEEP = 3
    }
}
