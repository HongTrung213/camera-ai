package com.trunks.cameraai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

enum class FrameStyle(@param:StringRes val label: Int) {
    WHITE(R.string.frame_white), BLACK(R.string.frame_black), BORDER(R.string.frame_border), ON_PHOTO(R.string.frame_on_photo),
}

enum class FramePart(@param:StringRes val label: Int) {
    NAME(R.string.part_name), FOCAL(R.string.part_focal), APERTURE(R.string.part_aperture), SHUTTER(R.string.part_shutter), ISO(R.string.part_iso), DATE(R.string.part_date),
}

/** What the signed frame around a photo says and how it looks. */
data class FrameDesign(
    val name: String = "", val note: String = "", val parts: Set<FramePart> = FramePart.entries.toSet(), val style: FrameStyle = FrameStyle.WHITE,
    /** Saves the photo without the frame as well. */
    val clean: Boolean = true,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FrameSheet(s: Settings, mm: Int?, onChange: (Settings) -> Unit, onClose: () -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { FrameEditor(s, mm, onChange) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FrameEditor(s: Settings, mm: Int?, onChange: (Settings) -> Unit) {
    val design = s.design
    // Any change shows what the user wants, so the frame turns on with it.
    fun change(next: FrameDesign) = onChange(s.copy(design = next, frame = true))
    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp, 0.dp, 20.dp, 24.dp), Arrangement.spacedBy(10.dp)) {
        Toggle(R.string.set_frame, R.string.set_frame_why, s.frame) { onChange(s.copy(frame = it)) }
        val preview = remember(design, mm, s.frame) {
            val picture = scenery()
            if (s.frame) PhotoFinisher.frame(picture, design, listOf(FramePart.FOCAL to "${mm ?: 23}mm", FramePart.APERTURE to "f/1.8", FramePart.SHUTTER to "1/125s", FramePart.ISO to "ISO200")) else picture
        }
        Image(preview.asImageBitmap(), stringResource(R.string.frame_preview), Modifier.fillMaxWidth().heightIn(max = 260.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FrameStyle.entries.forEach { FilterChip(it == design.style, { change(design.copy(style = it)) }, { Text(stringResource(it.label)) }) }
        }
        Text(stringResource(R.string.frame_parts), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FramePart.entries.forEach { p ->
                val on = p in design.parts
                FilterChip(on, { change(design.copy(parts = if (on) design.parts - p else design.parts + p)) }, { Text(stringResource(p.label)) })
            }
        }
        OutlinedTextField(design.note, { change(design.copy(note = it.take(60))) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.frame_note)) }, placeholder = { Text(stringResource(R.string.frame_note_example)) }, singleLine = true)
        if (FramePart.NAME in design.parts) {
            OutlinedTextField(design.name, { change(design.copy(name = it.take(40))) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.set_frame_name)) }, singleLine = true)
        }
        Toggle(R.string.frame_clean, R.string.frame_clean_why, design.clean) { change(design.copy(clean = it)) }
    }
}

/** A plain evening sky over hills, to show the frame on. */
private fun scenery(): Bitmap {
    val w = 900
    val h = 675
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0xFF3C5573.toInt(), 0xFFD98B5F.toInt(), 0xFFF3C98B.toInt()), floatArrayOf(0f, .62f, 1f), Shader.TileMode.CLAMP) })
    val hill = Paint(Paint.ANTI_ALIAS_FLAG)
    canvas.drawCircle(w * .68f, h * .56f, h * .07f, hill.apply { color = 0xFFFFE6B8.toInt() })
    for ((color, x, y, r) in listOf(Hill(0xFF5B4A56.toInt(), .2f, 1.62f, 1f), Hill(0xFF3A3340.toInt(), .82f, 1.75f, 1.06f))) canvas.drawCircle(w * x, h * y, h * r, hill.apply { this.color = color })
    return out
}

private data class Hill(val color: Int, val x: Float, val y: Float, val r: Float)
