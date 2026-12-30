package com.trunks.cameraai

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import com.trunks.cameraai.imaging.Box
import com.trunks.cameraai.imaging.ColorAdjuster
import com.trunks.cameraai.imaging.ColorGuide
import com.trunks.cameraai.imaging.ColorParams
import com.trunks.cameraai.imaging.Detection
import com.trunks.cameraai.imaging.Framer
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.Portrait
import com.trunks.cameraai.imaging.PortraitSettings
import com.trunks.cameraai.imaging.Sharpness
import com.trunks.cameraai.imaging.shrink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.opencv.core.Mat

/** Editing state of one photo. Lives as long as [scope]; the original file is never changed. */
class EditorModel(private val app: AppModel, private val uri: Uri, private val scope: CoroutineScope) {
    var original by mutableStateOf<Bitmap?>(null); private set
    var shown by mutableStateOf<Bitmap?>(null); private set
    var params by mutableStateOf(ColorParams()); private set
    var look by mutableStateOf(Look.NONE); private set
    var strength by mutableStateOf(1f); private set
    var thumbs by mutableStateOf<Map<Look, Bitmap>>(emptyMap()); private set
    /** Background blur, or null when it is off. */
    var portrait by mutableStateOf<PortraitSettings?>(null); private set
    var working by mutableStateOf(false); private set
    var found by mutableStateOf<List<Detection>>(emptyList()); private set
    var blurred by mutableStateOf<Set<Detection>>(emptySet()); private set
    var selected by mutableStateOf<Detection?>(null)
    var progress by mutableStateOf<Float?>(null); private set
    var saving by mutableStateOf(false); private set
    /** What the assistant would make of the photo. Empty until it was asked. */
    var versions by mutableStateOf<List<Version>>(emptyList()); private set
    var version by mutableStateOf<Version?>(null); private set
    /** The part of the photo that is kept, or null for all of it. */
    val crop get() = version?.crop
    var canUndo by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set

    private val lock = Mutex() // guards the pictures below
    private var full: Mat? = null
    private var small: Mat? = null
    private var depth: Mat? = null
    /** The small picture with the background blurred, kept so that colour changes stay quick. */
    private var smallPortrait: Pair<PortraitSettings, Mat>? = null
    private var beforeSharpen: Mat? = null
    private var render: Job? = null
    private var sharpen: Job? = null

    init {
        scope.launch {
            try {
                withContext(Dispatchers.Default) {
                    val photo = app.media.load(uri)
                    val copy = shrink(photo, Media.PREVIEW_SIDE)
                    lock.withLock { full = photo; small = copy }
                    original = copy.toBitmap()
                    shown = original
                    thumbs = LookThumbs().make(copy)
                    val all = app.engine.detect(copy)
                    found = all
                    blurred = Sharpness.blurredObjects(copy, all).toSet()
                    selected = blurred.firstOrNull()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AppModel.TAG, "open photo", e)
                failed = true
            }
        }
    }

    fun change(next: ColorParams) {
        params = next
        refresh()
    }

    fun style(next: Look) {
        look = next
        refresh()
    }

    fun strengthen(next: Float) {
        strength = next
        refresh()
    }

    fun blur(next: PortraitSettings?) {
        portrait = next
        refresh()
    }

    /** Works out a few versions of the photo to choose from. The photo itself stays as it is. */
    fun propose() {
        if (working || versions.isNotEmpty()) return
        working = true
        scope.launch {
            try {
                versions = withContext(Dispatchers.Default) { lock.withLock { small?.let(::imagine) } }.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AppModel.TAG, "propose", e)
                app.message.value = Message(R.string.ai_failed)
            } finally {
                working = false
            }
        }
    }

    private fun imagine(photo: Mat): List<Version> {
        val things = found.ifEmpty { app.engine.detect(photo) }
        val advice = ColorGuide.advise(photo, things)
        val framings = Framer.choose(app.engine.rate(photo, Framer.PARTS), things, 2)
        val cuts = framings.best.map { it.box }.filter { it.area < .92f }
        fun version(name: Int, crop: Box?, coloured: Boolean): Version {
            val params = if (coloured) advice.first else ColorParams()
            val look = if (coloured) advice.look else Look.NONE
            val painted = paint(photo, params, look, ColorGuide.STRENGTH)
            val picture = cut(painted, crop)
            val tile = shrink(picture, 240)
            return Version(name, tile.toBitmap(), crop, params, look).also { listOf(painted, picture, tile).forEach { it.release() } }
        }
        return listOf(version(R.string.version_original, null, false), version(R.string.version_color, null, true)) +
            cuts.map { version(R.string.version_cut, it, false) } + listOfNotNull(cuts.firstOrNull()?.let { version(R.string.version_both, it, true) })
    }

    fun choose(next: Version) {
        version = next
        params = next.params
        look = next.look
        strength = if (next.look == Look.NONE) 1f else ColorGuide.STRENGTH
        refresh()
    }

    /** A copy of the part of [photo] that is kept. */
    private fun cut(photo: Mat, crop: Box?): Mat {
        if (crop == null) return photo.clone()
        val part = photo.submat(crop.toRect(photo.cols(), photo.rows()))
        return part.clone().also { part.release() }
    }

    /** Turns the blur on, focused on the main subject. */
    fun startBlur() = measured { d -> blur(PortraitSettings(focus = Portrait.autoFocus(d, found))) }

    /** Focuses the blur on a spot of the photo, 0..1. */
    fun focusOn(x: Float, y: Float) = measured { d -> blur((portrait ?: PortraitSettings()).copy(focus = Portrait.nearnessAt(d, x, y))) }

    private fun measured(then: (Mat) -> Unit) {
        if (working) return
        working = true
        scope.launch {
            try {
                val d = withContext(Dispatchers.Default) { lock.withLock { depth ?: small?.let { app.engine.depth(it) }?.also { depth = it } } }
                d?.let(then)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AppModel.TAG, "measure depth", e)
                app.message.value = Message(R.string.blur_failed)
            } finally {
                working = false
            }
        }
    }

    /** The small picture to colour: the photo, or the photo with its background blurred. Call while holding [lock]. */
    private fun base(photo: Mat, wanted: PortraitSettings?): Mat {
        val d = depth
        if (wanted == null || d == null) return photo
        smallPortrait?.let { (made, picture) -> if (made == wanted) return picture else picture.release() }
        return Portrait.render(photo, d, wanted).also { smallPortrait = wanted to it }
    }

    private fun paint(photo: Mat, params: ColorParams, look: Look, strength: Float): Mat {
        val adjusted = ColorAdjuster.apply(photo, params)
        return look.apply(adjusted, strength).also { adjusted.release() }
    }

    fun auto() {
        scope.launch {
            val proposed = withContext(Dispatchers.Default) { lock.withLock { small?.let(ColorAdjuster::auto) } }
            proposed?.let(::change)
        }
    }

    /** Draws the latest settings; steps the finger has already moved past are skipped. */
    private fun refresh() {
        if (render?.isActive == true) return
        render = scope.launch {
            var drawn: Choices
            do {
                drawn = Choices(params, look, strength, portrait, crop)
                shown = withContext(Dispatchers.Default) {
                    lock.withLock { small?.let { s -> paint(base(s, drawn.portrait), drawn.params, drawn.look, drawn.strength).let { m -> cut(m, drawn.crop).let { c -> c.toBitmap().also { c.release(); m.release() } } } } }
                } ?: shown
            } while (drawn != Choices(params, look, strength, portrait, crop))
        }
    }

    fun sharpen(target: Detection?) {
        if (sharpen?.isActive == true) return
        sharpen = scope.launch {
            progress = 0f
            try {
                withContext(Dispatchers.Default) {
                    lock.withLock {
                        val before = full ?: return@withLock
                        val after = app.engine.sharpen(before, target?.box) { progress = it }
                        beforeSharpen?.release()
                        beforeSharpen = before
                        replace(after)
                        canUndo = true
                    }
                }
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AppModel.TAG, "sharpen", e)
                app.message.value = Message(R.string.sharpen_failed)
            } finally {
                progress = null
            }
        }
    }

    fun stopSharpening() { sharpen?.cancel() }

    fun undo() {
        scope.launch {
            withContext(Dispatchers.Default) {
                lock.withLock {
                    val before = beforeSharpen ?: return@withLock
                    beforeSharpen = null
                    full?.release()
                    replace(before)
                    canUndo = false
                }
            }
            refresh()
        }
    }

    private fun replace(photo: Mat) {
        full = photo
        small?.release()
        small = shrink(photo, Media.PREVIEW_SIDE)
        smallPortrait?.second?.release()
        smallPortrait = null
    }

    fun save(then: (Uri) -> Unit = {}) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                val saved = withContext(Dispatchers.Default) {
                    lock.withLock {
                        val photo = checkNotNull(full)
                        val d = depth
                        val wanted = portrait
                        val blurred = if (wanted != null && d != null) Portrait.render(photo, d, wanted) else null
                        val whole = paint(blurred ?: photo, params, look, strength)
                        blurred?.release()
                        val done = cut(whole, crop)
                        whole.release()
                        try { app.media.savePhoto(done, AppModel.EDIT, app.library.stampOf(uri) ?: app.media.stamp()) } finally { done.release() }
                    }
                }
                app.message.value = Message(R.string.saved_to, Media.PHOTO_FOLDER)
                app.library.refresh()
                then(saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AppModel.TAG, "save", e)
                app.message.value = Message(R.string.save_failed)
            } finally {
                saving = false
            }
        }
    }

    /** Frees the pictures once whatever still reads them has finished. */
    fun release() {
        app.viewModelScope.launch(Dispatchers.Default) {
            lock.withLock {
                listOf(full, small, beforeSharpen, depth, smallPortrait?.second).forEach { it?.release() }
                full = null; small = null; beforeSharpen = null; depth = null; smallPortrait = null
            }
        }
    }

    private data class Choices(val params: ColorParams, val look: Look, val strength: Float, val portrait: PortraitSettings?, val crop: Box?)
}

/** One way the photo could look, with a small [picture] of it. */
class Version(@param:StringRes val name: Int, val picture: Bitmap, val crop: Box?, val params: ColorParams, val look: Look)
