package com.trunks.cameraai

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.trunks.cameraai.imaging.JpegPage
import com.trunks.cameraai.imaging.PdfWriter
import com.trunks.cameraai.imaging.TextLine
import com.trunks.cameraai.imaging.WordWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/** Reads and writes pictures. All of it blocks, so call it off the main thread. */
class Media(private val context: Context) {
    private val resolver = context.contentResolver

    /** Decodes a picture upright, no larger than [longSide]. */
    fun load(uri: Uri, longSide: Int = MAX_SIDE): Mat = decode(ImageDecoder.createSource(resolver, uri), longSide)
    fun load(file: File, longSide: Int = MAX_SIDE): Mat = decode(ImageDecoder.createSource(file), longSide)

    private fun decode(source: ImageDecoder.Source, longSide: Int): Mat {
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = longSide.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        }
        return bitmap.toRgbMat().also { bitmap.recycle() }
    }

    /**
     * @param shot the time of the photo as written in its name. All versions of one photo share it, which is how
     * [LibraryStore] knows that they belong together.
     */
    fun savePhoto(rgb: Mat, suffix: String = "", shot: String = stamp()): Uri = savePhoto(suffix, shot) { rgb.writeJpeg(it) }

    fun saveRaw(file: File, shot: String = stamp()): Uri = insert(
        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
        "IMG_$shot.dng", "image/x-adobe-dng", PHOTO_FOLDER,
    ) { out -> file.inputStream().use { it.copyTo(out) } }

    fun savePhoto(suffix: String = "", shot: String = stamp(), write: (OutputStream) -> Unit): Uri = insert(
        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
        "IMG_$shot$suffix.jpg", "image/jpeg", PHOTO_FOLDER, write,
    )

    /** Copies when and how a photo was taken from the camera's file to an edited copy. */
    fun copyDetails(from: ExifInterface, to: Uri) {
        resolver.openFileDescriptor(to, "rw")?.use { file ->
            val target = ExifInterface(file.fileDescriptor)
            for (tag in KEPT_TAGS) from.getAttribute(tag)?.let { target.setAttribute(tag, it) }
            target.saveAttributes()
        }
    }

    fun savePdf(pages: List<JpegPage>): Uri = insert(
        MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
        "Scan_${stamp()}.pdf", "application/pdf", PAPER_FOLDER,
    ) { PdfWriter.write(pages, it) }

    fun saveWord(pages: List<List<TextLine>>): Uri = insert(
        MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
        "Scan_${stamp()}.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", PAPER_FOLDER,
    ) { WordWriter.write(pages, it) }

    private fun insert(collection: Uri, name: String, type: String, folder: String, write: (OutputStream) -> Unit): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, type)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("could not create $name")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("could not write $name")).use(write)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    fun share(uri: Uri, type: String) = share(listOf(uri), type)

    fun share(uris: List<Uri>, type: String) {
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first()) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        send.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Without this the app that is chosen may not read more than the first one.
        send.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun stamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(Date())

    companion object {
        private val KEPT_TAGS = listOf(
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
            ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_FLASH,
        )
        const val MAX_SIDE = 6000
        const val PREVIEW_SIDE = 1600
        val PHOTO_FOLDER = "${Environment.DIRECTORY_PICTURES}/Camera AI"
        val PAPER_FOLDER = "${Environment.DIRECTORY_DOCUMENTS}/Camera AI"
    }
}

fun Bitmap.toRgbMat(): Mat {
    val rgba = Mat()
    Utils.bitmapToMat(this, rgba)
    Imgproc.cvtColor(rgba, rgba, Imgproc.COLOR_RGBA2RGB)
    return rgba
}

fun Mat.toBitmap(): Bitmap = Bitmap.createBitmap(cols(), rows(), Bitmap.Config.ARGB_8888).also { Utils.matToBitmap(this, it) }

fun Mat.writeJpeg(target: OutputStream, quality: Int = 94) {
    val bitmap = toBitmap()
    try {
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, target)) throw IOException("could not encode the picture")
    } finally {
        bitmap.recycle()
    }
}

fun Mat.toJpegPage() = JpegPage(ByteArrayOutputStream().also { writeJpeg(it, 85) }.toByteArray(), cols(), rows())
