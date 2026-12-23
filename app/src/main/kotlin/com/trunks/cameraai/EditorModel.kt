package com.trunks.cameraai

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import com.trunks.cameraai.imaging.ColorAdjuster
import com.trunks.cameraai.imaging.ColorParams
import com.trunks.cameraai.imaging.Detection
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
                drawn = Choices(params, look, strength, portrait)
                shown = withContext(Dispatchers.Default) {
                    lock.withLock { small?.let { s -> paint(base(s, drawn.portrait), drawn.params, drawn.look, drawn.strength).let { m -> m.toBitmap().also { m.release() } } } }
                } ?: shown
            } while (drawn != Choices(params, look, strength, portrait))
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
                        val done = paint(blurred ?: photo, params, look, strength)
                        blurred?.release()
                        try { app.media.savePhoto(done, "_edit") } finally { done.release() }
                    }
                }
                app.message.value = Message(R.string.saved_to, Media.PHOTO_FOLDER)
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

    private data class Choices(val params: ColorParams, val look: Look, val strength: Float, val portrait: PortraitSettings?)
}
