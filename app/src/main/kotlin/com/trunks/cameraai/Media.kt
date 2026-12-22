package com.trunks.cameraai

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.trunks.cameraai.imaging.JpegPage
import com.trunks.cameraai.imaging.PdfWriter
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    fun savePhoto(rgb: Mat, suffix: String = ""): Uri = savePhoto(suffix) { rgb.writeJpeg(it) }

    fun savePhoto(suffix: String = "", write: (OutputStream) -> Unit): Uri = insert(
        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
        "IMG_${stamp()}$suffix.jpg", "image/jpeg", PHOTO_FOLDER, write,
    )

    fun savePdf(pages: List<JpegPage>): Uri = insert(
        MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
        "Scan_${stamp()}.pdf", "application/pdf", PDF_FOLDER,
    ) { PdfWriter.write(pages, it) }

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

    fun share(uri: Uri, type: String) {
        val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(Date())

    companion object {
        const val MAX_SIDE = 6000
        const val PREVIEW_SIDE = 1600
        val PHOTO_FOLDER = "${Environment.DIRECTORY_PICTURES}/Camera AI"
        val PDF_FOLDER = "${Environment.DIRECTORY_DOCUMENTS}/Camera AI"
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
