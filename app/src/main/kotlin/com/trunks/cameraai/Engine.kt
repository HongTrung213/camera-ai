package com.trunks.cameraai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.trunks.cameraai.imaging.Body
import com.trunks.cameraai.imaging.BodyReader
import com.trunks.cameraai.imaging.Box
import com.trunks.cameraai.imaging.Composer
import com.trunks.cameraai.imaging.DeblurModel
import com.trunks.cameraai.imaging.DepthModel
import com.trunks.cameraai.imaging.Detection
import com.trunks.cameraai.imaging.ObjectDetector
import com.trunks.cameraai.imaging.PictureReader
import com.trunks.cameraai.imaging.PlaceWords
import com.trunks.cameraai.imaging.PoseShape
import com.trunks.cameraai.imaging.SceneWords
import com.trunks.cameraai.imaging.Sharpener
import com.trunks.cameraai.imaging.SubjectFinder
import com.trunks.cameraai.imaging.TextLine
import com.trunks.cameraai.imaging.TextReader
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.opencv.core.Mat

/** The AI models that ship inside the app. */
class Engine(private val context: Context) {
    private var detector: ObjectDetector? = null
    /** One large network at a time, or the phone may run out of memory. */
    private val heavyLock = Mutex()

    @Synchronized
    fun detect(rgb: Mat): List<Detection> {
        val d = detector ?: ObjectDetector(asset("yolox_nano.onnx")).also { detector = it }
        return d.detect(rgb)
    }

    private var composer: Composer? = null

    /** Marks for the composition of parts of a picture; see [Composer.rate]. */
    @Synchronized
    fun rate(rgb: Mat, parts: List<Box>): FloatArray {
        val c = composer ?: Composer(asset("frame_body.onnx"), asset("frame_head.onnx")).also { composer = it }
        return c.rate(rgb, parts)
    }

    private var subjects: SubjectFinder? = null

    /** What stands out in a picture; see [SubjectFinder.find]. */
    @Synchronized
    fun standout(rgb: Mat): Box? = (subjects ?: SubjectFinder(asset("subject.onnx")).also { subjects = it }).find(rgb)

    private var bodies: BodyReader? = null

    /** The joints of the person in a box. */
    @Synchronized
    fun body(rgb: Mat, person: Box): Body = (bodies ?: BodyReader(asset("body.onnx")).also { bodies = it }).read(rgb, person)

    private var pictures: PictureReader? = null

    /** What a picture shows, as numbers for [places] and [scenes]. */
    @Synchronized
    fun read(rgb: Mat): FloatArray = (pictures ?: PictureReader(asset("place.onnx")).also { pictures = it }).read(rgb)

    val places by lazy { PlaceWords(asset("place_words.bin")) }
    val scenes by lazy { SceneWords(asset("scenes.bin")) }

    /** The outlines of the poses by name. */
    val poses: Map<String, PoseShape> by lazy { PoseShape.parse(asset("poses.txt").decodeToString()).associateBy { it.id } }
    /** Somebody in each of the poses, without a face. */
    val posePictures: Map<String, Bitmap> by lazy { poses.keys.associateWith { name -> asset("poses/$name.webp").let { BitmapFactory.decodeByteArray(it, 0, it.size) } } }

    private fun asset(name: String) = context.assets.open(name).use { it.readBytes() }

    /** Loads the network only while it is needed, because it takes a lot of memory. */
    suspend fun sharpen(rgb: Mat, area: Box?, onProgress: (Float) -> Unit): Mat = withContext(Dispatchers.Default) {
        heavyLock.withLock {
            val scope = currentCoroutineContext()
            DeblurModel(unpack("deblur.onnx").path).use { model ->
                val done = Sharpener(model, model.tileSize).sharpen(rgb, area ?: WHOLE) { onProgress(it); scope.isActive }
                scope.ensureActive()
                checkNotNull(done)
            }
        }
    }

    private val textLock = Mutex()

    suspend fun readText(pages: Sequence<Mat>): List<List<TextLine>> = withContext(Dispatchers.Default) {
        textLock.withLock {
            val folder = File(context.noBackupFilesDir, "tessdata").apply { mkdirs() }
            val data = File(folder, "vie.traineddata")
            if (!data.exists()) {
                val part = File(folder, "part")
                context.assets.open("tessdata/vie.traineddata").use { from -> part.outputStream().use { from.copyTo(it) } }
                check(part.renameTo(data)) { "could not unpack the text data" }
            }
            TextReader(folder).use { reader ->
                pages.map { page -> ensureActive(); reader.read(page).also { page.release() } }.toList()
            }
        }
    }

    /** How near everything in the photo is; see [DepthModel.measure]. */
    suspend fun depth(rgb: Mat): Mat = withContext(Dispatchers.Default) { heavyLock.withLock { DepthModel(unpack("depth.onnx").path).use { it.measure(rgb) } } }

    /** ONNX Runtime maps a network from a file, so each is unpacked once per app version. */
    private fun unpack(name: String): File {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val stem = name.substringBefore('.')
        val file = File(context.noBackupFilesDir, "${stem}_$version.onnx")
        if (!file.exists()) {
            context.noBackupFilesDir.listFiles { f -> f.name.startsWith("${stem}_") }?.forEach { it.delete() }
            val part = File(context.noBackupFilesDir, "$stem.part")
            context.assets.open(name).use { from -> part.outputStream().use { from.copyTo(it) } }
            check(part.renameTo(file)) { "could not unpack $name" }
        }
        return file
    }

    private companion object { val WHOLE = Box(0f, 0f, 1f, 1f) }
}
