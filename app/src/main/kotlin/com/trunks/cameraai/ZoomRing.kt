package com.trunks.cameraai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trunks.cameraai.imaging.ZoomScale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val RADIUS = 230.dp
/** Degrees on the ring for twice the zoom. */
private const val OCTAVE = 23f

/**
 * Zoom steps to tap. Sliding sideways over them brings up a ring for every length in between.
 *
 * @param onZoom gets a focal length, and whether the finger has let go
 */
@Composable
fun ZoomBar(scale: ZoomScale, mm: Float, open: Boolean, onOpen: (Boolean) -> Unit, onZoom: (Float, Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val change by rememberUpdatedState(onZoom)
    val setOpen by rememberUpdatedState(onOpen)
    val now by rememberUpdatedState(mm)
    var dragging by remember { mutableStateOf(false) }
    /** Where the finger is, which may be a little beside a mark while the zoom rests on it. */
    var position by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(open, dragging, mm) { if (open && !dragging) { delay(1600); setOpen(false) } }
    val name = stringResource(R.string.zoom)
    Column(
        Modifier.fillMaxWidth()
            .semantics {
                contentDescription = name
                stateDescription = scale.label(mm)
                progressBarRangeInfo = ProgressBarRangeInfo(mm, scale.min..scale.max)
                setProgress { change(it.coerceIn(scale.min, scale.max), true); true }
            }
            .pointerInput(scale) {
                // The last zoom asked for, which the screen may not show yet.
                var asked = now
                fun end() { dragging = false; change(asked, true) }
                detectHorizontalDragGestures({ asked = now; position = log2(now); dragging = true; setOpen(true) }, ::end, ::end) { event, dx ->
                    event.consume()
                    position = (position - Math.toDegrees(dx / RADIUS.toPx().toDouble()).toFloat() / OCTAVE).coerceIn(log2(scale.min), log2(scale.max))
                    val next = scale.settle(2f.pow(position))
                    if (next != asked) {
                        asked = next
                        if (scale.marks.any { it == next }) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        change(next, false)
                    }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (open) Ring(scale, mm)
        Row(Modifier.widthIn(max = 52.dp * scale.quick.size).height(46.dp).background(Shade, RoundedCornerShape(23.dp)).padding(3.dp)) {
            val current = scale.quick.lastOrNull { it <= mm * 1.02f } ?: scale.quick.first()
            scale.quick.forEach { stop ->
                val on = stop == current
                val tone = if (on) MaterialTheme.colorScheme.onPrimary else Color.White
                // The chosen step shows the exact zoom, also in between two steps.
                val shown = if (on) mm else stop
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .selectable(on, role = Role.RadioButton) { change(stop, true) },
                    Arrangement.Center, Alignment.CenterHorizontally,
                ) {
                    Text(scale.label(shown) + if (on) "×" else "", color = tone, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (on) Text("${shown.roundToInt()}mm", color = tone, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Ring(scale: ZoomScale, mm: Float) {
    val measurer = rememberTextMeasurer()
    val accent = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(104.dp).clipToBounds()) {
        val radius = RADIUS.toPx()
        val middle = Offset(size.width / 2, radius + 4.dp.toPx())
        drawCircle(Color(0x8C0B0B0C), radius, middle)
        drawCircle(Color(0x40FFFFFF), radius, middle, style = Stroke(1.dp.toPx()))
        val at = log2(mm)
        fun angle(length: Float) = (log2(length) - at) * OCTAVE
        fun tick(degrees: Float, width: Dp, long: Dp, color: Color) = rotate(degrees, middle) {
            drawLine(color, Offset(middle.x, middle.y - radius + 7.dp.toPx()), Offset(middle.x, middle.y - radius + 7.dp.toPx() + long.toPx()), width.toPx())
        }
        // Fine lines, twelve for each doubling.
        val first = (log2(scale.min / scale.unit) * 12).roundToInt()
        val last = (log2(scale.max / scale.unit) * 12).roundToInt()
        for (i in first..last) angle(scale.unit * 2f.pow(i / 12f)).let { if (abs(it) < 60) tick(it, 1.dp, 12.dp, Color(0x73FFFFFF)) }
        val named = scale.marks.sortedBy { if (it in scale.quick) 0 else 1 }
        val taken = ArrayList<Float>()
        named.forEach { mark ->
            val a = angle(mark)
            if (abs(a) > 60) return@forEach
            tick(a, 2.dp, 16.dp, Color.White)
            // Names keep clear of the value in the middle and of each other.
            if (abs(a) < 10 || taken.any { abs(it - a) < 11 }) return@forEach
            taken += a
            rotate(a, middle) {
                val zoom = measurer.measure(scale.label(mark), TextStyle(Color.White, 15.sp, FontWeight.SemiBold))
                val length = measurer.measure("${mark.roundToInt()}mm", TextStyle(Color(0xB3FFFFFF), 10.sp))
                val top = middle.y - radius + 27.dp.toPx()
                drawText(zoom, topLeft = Offset(middle.x - zoom.size.width / 2, top))
                drawText(length, topLeft = Offset(middle.x - length.size.width / 2, top + zoom.size.height - 2.dp.toPx()))
            }
        }
        tick(0f, 3.dp, 20.dp, accent)
        val zoom = measurer.measure(scale.label(mm) + "×", TextStyle(accent, 19.sp, FontWeight.Bold))
        val length = measurer.measure("${mm.roundToInt()}mm", TextStyle(accent, 12.sp, FontWeight.Medium))
        val top = middle.y - radius + 32.dp.toPx()
        drawText(zoom, topLeft = Offset(middle.x - zoom.size.width / 2, top))
        drawText(length, topLeft = Offset(middle.x - length.size.width / 2, top + zoom.size.height - 2.dp.toPx()))
    }
}
