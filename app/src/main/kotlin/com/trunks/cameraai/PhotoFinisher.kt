package com.trunks.cameraai

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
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
data class Finish(val ratio: Float = Shape.FOUR_THREE.ratio, val look: Look = Look.NONE, val frame: FrameDesign? = null, val stamp: Boolean = false, val mm: Int? = null, val strength: Float = 1f, val first: ColorParams = ColorParams()) {
    /** True when the camera's own file can be kept untouched. */
    val isPlain get() = ratio == Shape.FOUR_THREE.ratio && (look == Look.NONE || strength == 0f) && first.isNeutral && frame == null && !stamp
}

object PhotoFinisher {
    /** Cuts and colours. Returns a new picture; [photo] is not changed. */
    fun style(photo: Mat, finish: Finish): Mat {
        val shaped = cropTo(photo, finish.ratio)
        return finish.look.apply(shaped, finish.strength, finish.first).also { shaped.release() }
    }

    /** Puts the date and the frame on, in a new picture; [styled] is not changed. */
    fun decorate(styled: Mat, finish: Finish, exif: ExifInterface): Mat {
        val bitmap = styled.toBitmap()
        if (finish.stamp) stamp(bitmap, SimpleDateFormat("yy MM dd", Locale.ROOT).format(Date()))
        val design = finish.frame ?: return bitmap.toRgbMat().also { bitmap.recycle() }
        val framed = frame(bitmap, design, details(exif, finish.mm))
        bitmap.recycle()
        return framed.toRgbMat().also { framed.recycle() }
    }

    /** What the camera noted about the photo; anything it did not note is left out. */
    fun details(exif: ExifInterface, mm: Int?): List<Pair<FramePart, String>> = listOfNotNull(
        mm?.let { FramePart.FOCAL to "${it}mm" },
        exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }?.let { FramePart.APERTURE to "f/%.1f".format(Locale.ROOT, it) },
        exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 }?.let { FramePart.SHUTTER to ExposureScale.label((it * ExposureScale.SECOND).toLong()).removeSuffix("s") + "s" },
        exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0).takeIf { it > 0 }?.let { FramePart.ISO to "ISO$it" },
    )

    /** Signs the photo: the name and the owner's words on the left, the settings and the date on the right. */
    fun frame(photo: Bitmap, design: FrameDesign, details: List<Pair<FramePart, String>>, date: String = date()): Bitmap {
        val unit = minOf(photo.width, photo.height) / 100f
        val strip = (unit * 13).roundToInt()
        val side = if (design.style == FrameStyle.BORDER) (unit * 4).roundToInt() else 0
        val onPhoto = design.style == FrameStyle.ON_PHOTO
        val light = design.style == FrameStyle.WHITE || design.style == FrameStyle.BORDER
        val out = Bitmap.createBitmap(photo.width + side * 2, photo.height + side + if (onPhoto) 0 else strip, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(if (light) Color.WHITE else 0xFF111214.toInt())
        canvas.drawBitmap(photo, side.toFloat(), side.toFloat(), null)
        val top = out.height - strip.toFloat()
        // The words stay readable on a bright picture.
        if (onPhoto) canvas.drawRect(0f, top - strip * .6f, out.width.toFloat(), out.height.toFloat(), Paint().apply { shader = LinearGradient(0f, top - strip * .6f, 0f, out.height.toFloat(), 0, 0xB0000000.toInt(), Shader.TileMode.CLAMP) })

        val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (light) 0xFF1A1C18.toInt() else Color.WHITE; textSize = unit * 3.3f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (light) 0xFF6E7168.toInt() else 0xFFC4C7CC.toInt(); textSize = unit * 2.4f }
        val words = Paint(small).apply { textSize = unit * 2.9f; typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC) }
        val left = listOf((if (FramePart.NAME in design.parts) design.name.trim() else "") to bold, design.note.trim() to words).filter { it.first.isNotEmpty() }
        val right = listOf(details.filter { it.first in design.parts }.joinToString("  ") { it.second } to bold, (if (FramePart.DATE in design.parts) date else "") to small).filter { it.first.isNotEmpty() }

        val margin = if (side > 0) side.toFloat() else unit * 5
        val taken = right.maxOfOrNull { it.second.measureText(it.first) } ?: 0f
        val x = out.width - margin - taken
        fun column(lines: List<Pair<String, Paint>>, at: Float, room: Float) = lines.forEachIndexed { i, (text, paint) ->
            // Long words shrink, and are cut when they would become too small to read.
            val fits = Paint(paint).apply { val w = measureText(text); if (w > room) textSize *= (room / w).coerceAtLeast(.6f) }
            val shown = text.take(fits.breakText(text, true, room, null)).let { if (it.length < text.length) it.dropLast(1).trimEnd() + "…" else it }
            canvas.drawText(shown, at, top + unit * if (lines.size == 1) 7.6f else if (i == 0) 6f else 10f, fits)
        }
        column(left, margin, (if (right.isEmpty()) out.width - margin else x - unit * 5) - margin)
        column(right, x, taken + 1)
        if (left.isNotEmpty() && right.isNotEmpty()) canvas.drawRect(x - unit * 2.4f, top + unit * 3.4f, x - unit * 2.1f, top + unit * 10.2f, Paint().apply { color = 0xFFFFA733.toInt() })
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
