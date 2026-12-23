package com.trunks.cameraai

import android.content.Context
import com.trunks.cameraai.imaging.Box
import com.trunks.cameraai.imaging.DeblurModel
import com.trunks.cameraai.imaging.Detection
import com.trunks.cameraai.imaging.ObjectDetector
import com.trunks.cameraai.imaging.Sharpener
import com.trunks.cameraai.imaging.TextReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.opencv.core.Mat
import java.io.File

/** The AI models that ship inside the app. */
class Engine(private val context: Context) {
    private var detector: ObjectDetector? = null
    private val deblurLock = Mutex()

    @Synchronized
    fun detect(rgb: Mat): List<Detection> {
        val d = detector ?: ObjectDetector(context.assets.open("yolox_nano.onnx").use { it.readBytes() }).also { detector = it }
        return d.detect(rgb)
    }

    /** Loads the network only while it is needed, because it takes a lot of memory. */
    suspend fun sharpen(rgb: Mat, area: Box?, onProgress: (Float) -> Unit): Mat = withContext(Dispatchers.Default) {
        deblurLock.withLock {
            val scope = currentCoroutineContext()
            DeblurModel(modelFile().path).use { model ->
                val done = Sharpener(model, model.tileSize).sharpen(rgb, area ?: WHOLE) { onProgress(it); scope.isActive }
                scope.ensureActive()
                checkNotNull(done)
            }
        }
    }

    private val textLock = Mutex()

    suspend fun readText(pages: Sequence<Mat>): String = withContext(Dispatchers.Default) {
        textLock.withLock {
            val folder = File(context.noBackupFilesDir, "tessdata").apply { mkdirs() }
            val data = File(folder, "vie.traineddata")
            if (!data.exists()) {
                val part = File(folder, "part")
                context.assets.open("tessdata/vie.traineddata").use { from -> part.outputStream().use { from.copyTo(it) } }
                check(part.renameTo(data)) { "could not unpack the text data" }
            }
            TextReader(folder).use { reader ->
                pages.map { page -> ensureActive(); reader.read(page).also { page.release() } }.filter { it.isNotBlank() }.joinToString("\n\n")
            }
        }
    }

    /** ONNX Runtime maps the network from a file, so it is unpacked once per app version. */
    private fun modelFile(): File {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val file = File(context.noBackupFilesDir, "deblur_$version.onnx")
        if (!file.exists()) {
            context.noBackupFilesDir.listFiles { f -> f.name.startsWith("deblur_") }?.forEach { it.delete() }
            val part = File(context.noBackupFilesDir, "deblur.part")
            context.assets.open("deblur.onnx").use { from -> part.outputStream().use { from.copyTo(it) } }
            check(part.renameTo(file)) { "could not unpack the network" }
        }
        return file
    }

    private companion object { val WHOLE = Box(0f, 0f, 1f, 1f) }
}
