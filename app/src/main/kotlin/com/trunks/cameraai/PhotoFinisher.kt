package com.trunks.cameraai

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.exifinterface.media.ExifInterface
import com.trunks.cameraai.imaging.ColorParams
import com.trunks.cameraai.imaging.ExposureScale
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.cropTo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import org.opencv.core.Mat

/** Long side over short side. */
enum class Shape(val label: String, val ratio: Float) {
    SQUARE("1:1", 1f), FIVE_FOUR("5:4", 5 / 4f), FOUR_THREE("4:3", 4 / 3f), THREE_TWO("3:2", 3 / 2f), SIXTEEN_NINE("16:9", 16 / 9f),
    TWO_ONE("2:1", 2f), FULL("Full", 20 / 9f), CINEMA("21:9", 21 / 9f), PANORAMA("65:24", 65 / 24f);

    /** @param screen height of the screen over its width, which FULL takes over */
    fun on(screen: Float) = if (this == FULL) screen.coerceAtLeast(4 / 3f) else ratio
}

/** How a photo should look when it is saved. */
data class Finish(val ratio: Float = Shape.FOUR_THREE.ratio, val look: Look = Look.NONE, val frame: Boolean = false, val stamp: Boolean = false, val name: String = "", val mm: Int? = null, val strength: Float = 1f, val first: ColorParams = ColorParams()) {
    /** True when the camera's own file can be kept untouched. */
    val isPlain get() = ratio == Shape.FOUR_THREE.ratio && (look == Look.NONE || strength == 0f) && first.isNeutral && !frame && !stamp
}

object PhotoFinisher {
    /** Returns a new picture; [photo] is not changed. */
    fun finish(photo: Mat, finish: Finish, exif: ExifInterface): Mat {
        val shaped = cropTo(photo, finish.ratio)
        val styled = finish.look.apply(shaped, finish.strength, finish.first)
        shaped.release()
        if (!finish.frame && !finish.stamp) return styled
        val bitmap = styled.toBitmap()
        styled.release()
        if (finish.stamp) stamp(bitmap, SimpleDateFormat("yy MM dd", Locale.ROOT).format(Date()))
        if (!finish.frame) return bitmap.toRgbMat().also { bitmap.recycle() }
        val framed = frame(bitmap, finish.name, details(exif, finish.mm), date())
        bitmap.recycle()
        return framed.toRgbMat().also { framed.recycle() }
    }

    fun details(exif: ExifInterface, mm: Int?): String = listOfNotNull(
        mm?.let { "${it}mm" },
        exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }?.let { "f/%.1f".format(Locale.ROOT, it) },
        exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 }?.let { ExposureScale.label((it * ExposureScale.SECOND).toLong()).removeSuffix("s") + "s" },
        exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0).takeIf { it > 0 }?.let { "ISO$it" },
    ).joinToString("  ")

    /** Adds a white strip below the photo with the name on the left and the settings on the right. */
    fun frame(photo: Bitmap, name: String, details: String, date: String): Bitmap {
        val unit = minOf(photo.width, photo.height) / 100f
        val strip = (unit * 13).roundToInt()
        val out = Bitmap.createBitmap(photo.width, photo.height + strip, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(photo, 0f, 0f, null)
        val margin = unit * 5
        val top = photo.height.toFloat()
        val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1A1C18.toInt(); textSize = unit * 3.3f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7A7D74.toInt(); textSize = unit * 2.4f }
        val room = photo.width - margin * 2
        // Shrink the name rather than let it run into the settings on the other side.
        val left = room - big.measureText(details) - unit * 6
        val nameStyle = Paint(big).apply { val w = measureText(name); if (w > left && left > 0) textSize *= left / w }
        canvas.drawText(name, margin, if (details.isEmpty()) top + unit * 7.6f else top + unit * 6f, nameStyle)
        canvas.drawText(date, margin, top + unit * 9.8f, small)
        if (details.isNotEmpty()) {
            val x = photo.width - margin - big.measureText(details)
            canvas.drawText(details, x, top + unit * 7.6f, big)
            canvas.drawRect(x - unit * 2.4f, top + unit * 3.6f, x - unit * 2.1f, top + unit * 9.6f, Paint().apply { color = 0xFFFFA733.toInt() })
        }
        return out
    }

    /** The glowing orange date of film cameras, burnt into the corner. */
    fun stamp(photo: Bitmap, date: String) {
        val size = minOf(photo.width, photo.height) / 24f
        val text = "'$date"
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFF9A3C.toInt(); textSize = size; letterSpacing = .12f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val x = photo.width - paint.measureText(text) - size * 1.6f
        val y = photo.height - size * 1.5f
        val canvas = Canvas(photo)
        canvas.drawText(text, x, y, Paint(paint).apply { color = 0xA0FF4A10.toInt(); maskFilter = BlurMaskFilter(size * .22f, BlurMaskFilter.Blur.NORMAL) })
        canvas.drawText(text, x, y, paint)
    }

    private fun date() = SimpleDateFormat("dd.MM.yyyy  HH:mm", Locale.ROOT).format(Date())
}

/** Repeats [text] across the page at a slant, light enough to read what is below it. */
fun Mat.withMark(text: String): Mat {
    if (text.isBlank()) return clone()
    val bitmap = toBitmap()
    val canvas = Canvas(bitmap)
    val size = minOf(bitmap.width, bitmap.height) / 24f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x48505050; textSize = size; typeface = Typeface.DEFAULT_BOLD }
    val stepX = paint.measureText(text) + size * 3
    val reach = bitmap.width + bitmap.height
    canvas.translate(bitmap.width / 2f, bitmap.height / 2f)
    canvas.rotate(-30f)
    var row = 0
    var y = -reach / 2f
    while (y < reach / 2f) {
        var x = -reach / 2f - (row % 2) * stepX / 2
        while (x < reach / 2f) { canvas.drawText(text, x, y, paint); x += stepX }
        y += size * 5
        row++
    }
    return bitmap.toRgbMat().also { bitmap.recycle() }
}
