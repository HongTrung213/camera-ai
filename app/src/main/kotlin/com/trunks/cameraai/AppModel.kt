package com.trunks.cameraai

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.trunks.cameraai.imaging.DocumentScanner
import com.trunks.cameraai.imaging.Quad
import com.trunks.cameraai.imaging.ScanStyle
import com.trunks.cameraai.imaging.Sharpness
import com.trunks.cameraai.imaging.shrink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

sealed interface Screen {
    data object Camera : Screen
    data class Edit(val uri: Uri) : Screen
    data object Scan : Screen
}

enum class CameraMode { PHOTO, DOCUMENT }

data class ScanPage(val file: File, val quad: Quad, val style: ScanStyle = ScanStyle.COLOR, val id: String = UUID.randomUUID().toString())

/** What happened to the last photo. [progress] is set while it is being sharpened. */
data class LastShot(val uri: Uri, val thumbnail: Bitmap?, val progress: Float? = null)

class Message(@param:StringRes val text: Int, vararg val args: Any)

class AppModel(app: Application) : AndroidViewModel(app) {
    val media = Media(app)
    val engine = Engine(app)
    private val settings = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _screen = MutableStateFlow<Screen>(Screen.Camera)
    val screen = _screen.asStateFlow()

    val mode = MutableStateFlow(CameraMode.PHOTO)
    private val _autoSharpen = MutableStateFlow(settings.getBoolean(AUTO_SHARPEN, true))
    val autoSharpen = _autoSharpen.asStateFlow()

    private val _lastShot = MutableStateFlow<LastShot?>(null)
    val lastShot = _lastShot.asStateFlow()

    private val _pages = MutableStateFlow<List<ScanPage>>(emptyList())
    val pages = _pages.asStateFlow()

    @Volatile var scanSaved = false

    val message = MutableStateFlow<Message?>(null)

    init {
        // Page photos left over from a closed session.
        app.cacheDir.listFiles { f -> f.name.startsWith("page_") || f.name.startsWith("shot_") }?.forEach { it.delete() }
    }

    fun open(screen: Screen) { _screen.value = screen }

    fun toggleAutoSharpen() {
        _autoSharpen.update { !it }
        settings.edit { putBoolean(AUTO_SHARPEN, _autoSharpen.value) }
    }

    fun newShotFile(): File =
        File.createTempFile(if (mode.value == CameraMode.DOCUMENT) "page_" else "shot_", ".jpg", getApplication<Application>().cacheDir)

    /** Keeps the photo exactly as the camera made it; a sharpened copy is saved next to it when something is blurred. */
    fun photoTaken(file: File) = background(R.string.save_failed) {
        val uri = media.savePhoto { out -> file.inputStream().use { it.copyTo(out) } }
        val photo = media.load(file)
        file.delete()
        try {
            val shot = LastShot(uri, photo.thumbnail())
            _lastShot.value = shot
            if (!_autoSharpen.value) return@background
            val small = shrink(photo, Media.PREVIEW_SIDE)
            val found = engine.detect(small)
            val blurred = Sharpness.blurredObjects(small, found).firstOrNull()?.box
            val everything = found.isEmpty() && Sharpness.measure(small) < Sharpness.BLURRY
            small.release()
            if (blurred == null && !everything) return@background

            fun report(progress: Float?) = _lastShot.update { if (it?.uri == uri) it.copy(progress = progress) else it }
            report(0f)
            try {
                val sharp = engine.sharpen(photo, blurred) { report(it) }
                val saved = media.savePhoto(sharp, SHARP)
                _lastShot.update { if (it?.uri == uri) LastShot(saved, sharp.thumbnail()) else it }
                sharp.release()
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

    fun pageTaken(file: File) = background(R.string.capture_failed) {
        val photo = media.load(file, Media.PREVIEW_SIDE)
        val quad = DocumentScanner.findPage(photo) ?: Quad.INSET
        photo.release()
        scanSaved = false
        _pages.update { it + ScanPage(file, quad) }
        _screen.value = Screen.Scan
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

    private fun org.opencv.core.Mat.thumbnail(): Bitmap = shrink(this, 200).let { m -> m.toBitmap().also { m.release() } }

    companion object {
        const val TAG = "CameraAI"
        const val SHARP = "_net"
        private const val AUTO_SHARPEN = "auto_sharpen"
    }
}
