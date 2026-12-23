package com.trunks.cameraai

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trunks.cameraai.imaging.ExposureScale
import com.trunks.cameraai.imaging.Look
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** Who sets the exposure, named as on a camera's mode dial. */
enum class Program(val letter: String, @param:StringRes val about: Int, val dial: Dial) {
    AUTO("P", R.string.program_p, Dial.EV), SHUTTER("S", R.string.program_s, Dial.SHUTTER),
    ISO("ISO", R.string.program_iso, Dial.ISO), MANUAL("M", R.string.program_m, Dial.SHUTTER),
}

val Manual.program
    get() = when {
        iso != null && shutterNs != null -> Program.MANUAL
        iso != null -> Program.ISO
        shutterNs != null -> Program.SHUTTER
        else -> Program.AUTO
    }

/** Moves to another program, starting from the values the phone is using right now. */
fun Manual.with(program: Program, a: Abilities, now: Reading): Manual {
    val i = iso ?: a.isos.minByOrNull { abs(it - now.iso) }
    val s = shutterNs ?: a.shutters.minByOrNull { abs(it - now.shutterNs) }
    return copy(
        iso = i.takeIf { program == Program.ISO || program == Program.MANUAL },
        shutterNs = s.takeIf { program == Program.SHUTTER || program == Program.MANUAL }, locked = false,
    )
}

@Composable
fun ProTopBar(ui: CameraUi, actions: CameraActions, menu: Boolean, onMenu: () -> Unit, onDial: (Dial) -> Unit) {
    val able = ui.abilities.isos.isNotEmpty() && ui.abilities.shutters.isNotEmpty()
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp))) {
            Program.entries.forEach { p ->
                val on = p == ui.manual.program
                Text(
                    p.letter,
                    Modifier.background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .selectable(on, able || p == Program.AUTO, Role.RadioButton) { actions.manual(ui.manual.with(p, ui.abilities, ui.reading)); onDial(p.dial) }
                        .widthIn(min = 42.dp).padding(6.dp, 9.dp),
                    color = when { on -> MaterialTheme.colorScheme.onPrimary; !able -> MaterialTheme.colorScheme.outline; else -> MaterialTheme.colorScheme.onSurface },
                    textAlign = TextAlign.Center, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Text(stringResource(ui.manual.program.about), Modifier.weight(1f).padding(horizontal = 10.dp), MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2)
        MenuTile(menu, onClick = onMenu)
    }
}

/** The line of settings under the picture. The open one is moved with the ruler. */
@Composable
fun DialRow(ui: CameraUi, open: Dial?, onOpen: (Dial) -> Unit) {
    val m = ui.manual
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        Dial.entries.forEach { d ->
            val usable = when (d) {
                Dial.ISO -> ui.abilities.isos.isNotEmpty()
                Dial.SHUTTER -> ui.abilities.shutters.isNotEmpty()
                Dial.EV -> !ui.abilities.ev.isEmpty() && ui.abilities.ev.first != ui.abilities.ev.last && m.program != Program.MANUAL
                Dial.FOCUS -> ui.abilities.focus
                Dial.BALANCE -> ui.abilities.balances.size > 1 || ui.abilities.kelvins.isNotEmpty()
                Dial.LOOK -> true
            }
            val byHand = when (d) {
                Dial.ISO -> m.iso != null
                Dial.SHUTTER -> m.shutterNs != null
                Dial.EV -> m.ev != 0
                Dial.FOCUS -> m.focus != null
                Dial.BALANCE -> m.balance != WhiteBalance.AUTO || m.kelvin != null
                Dial.LOOK -> ui.settings.look != Look.NONE
            }
            val value = when (d) {
                Dial.ISO -> (m.iso ?: ui.reading.iso.takeIf { it > 0 })?.toString() ?: "A"
                Dial.SHUTTER -> (m.shutterNs ?: ui.reading.shutterNs.takeIf { it > 0 })?.let(ExposureScale::label) ?: "A"
                Dial.EV -> evLabel(m.ev * ui.abilities.evStep)
                Dial.FOCUS -> m.focus?.let { "${(it * 100).roundToInt()}" } ?: "AF"
                Dial.BALANCE -> if (m.kelvin != null) "${m.kelvin}K" else if (m.balance == WhiteBalance.AUTO) "AWB" else stringResource(m.balance.label)
                Dial.LOOK -> stringResource(ui.settings.look.label)
            }
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).selectable(d == open, usable, Role.Tab) { onOpen(d) }.background(if (d == open) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent).padding(vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(d.label), color = if (usable) pick(d == open) else MaterialTheme.colorScheme.outline, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1)
                Text(
                    if (usable) value else "–", fontSize = 15.sp, lineHeight = 18.sp, fontWeight = if (byHand) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = when { !usable -> MaterialTheme.colorScheme.outline; d == open -> MaterialTheme.colorScheme.primary; byHand -> Color.White; else -> MaterialTheme.colorScheme.onSurfaceVariant },
                )
            }
        }
    }
}

internal fun evLabel(ev: Float) = if (abs(ev) < .05f) "±0" else "%+.1f".format(Locale.ROOT, ev)

/** The looks above the wheel, with pictures. */
@Composable
fun LookPanel(ui: CameraUi, actions: CameraActions) = Column(Modifier.fillMaxWidth().background(Shade, RoundedCornerShape(12.dp)).padding(vertical = 6.dp)) {
    LookStrip(ui.thumbs, ui.settings.look, ui.suggested) { actions.settings(ui.settings.copy(look = it)) }
    if (ui.settings.look != Look.NONE) StrengthRow(ui.settings.strength, Modifier.padding(horizontal = 14.dp)) { actions.settings(ui.settings.copy(strength = it)) }
}

/** Common lights above the wheel, for those who do not know their temperature. */
@Composable
fun LightPanel(ui: CameraUi, actions: CameraActions) = Row(Modifier.clip(RoundedCornerShape(12.dp)).background(Shade).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
    val m = ui.manual
    ui.abilities.balances.filter { it != WhiteBalance.AUTO }.forEach { b -> Choice(stringResource(b.label), m.kelvin == null && m.balance == b) { actions.manual(m.copy(balance = b, kelvin = null)) } }
}

/** Turns whatever is chosen in the line above. The button on the left hands it back to the phone. */
@Composable
fun CommandWheel(dial: Dial, ui: CameraUi, actions: CameraActions) {
    val m = ui.manual
    val a = ui.abilities

    @Composable
    fun <T> Wheel(auto: String, isAuto: Boolean, onAuto: () -> Unit, values: List<T>, at: Int, label: @Composable (T) -> String, major: (Int) -> Boolean, onChange: (T) -> Unit) = Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        if (values.size < 2) { Text(stringResource(R.string.dial_locked), Modifier.fillMaxWidth().padding(12.dp), MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, textAlign = TextAlign.Center); return@Row }
        Box(
            Modifier.size(52.dp, 46.dp).clip(RoundedCornerShape(10.dp)).background(if (isAuto) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                .selectable(isAuto, role = Role.RadioButton, onClick = onAuto), Alignment.Center,
        ) { Text(auto, color = if (isAuto) MaterialTheme.colorScheme.onPrimary else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
        val names = values.map { label(it) }
        Ruler(values.size, at, names::get, major, stringResource(dial.label), Modifier.weight(1f)) { onChange(values[it]) }
        val changed = m != Manual()
        Box(
            Modifier.size(52.dp, 46.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable(changed, role = Role.Button) { actions.manual(Manual()) }, Alignment.Center,
        ) { Text(stringResource(R.string.dial_reset), color = if (changed) Color.White else MaterialTheme.colorScheme.outline, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
    }
    val auto = stringResource(R.string.auto_short)
    when (dial) {
        Dial.ISO -> Wheel(auto, m.iso == null, { actions.manual(m.copy(iso = null)) }, a.isos, a.isos.nearest(m.iso ?: ui.reading.iso), { "$it" }, { it % 3 == a.isos.indexOf(100).coerceAtLeast(0) % 3 }) { actions.manual(m.copy(iso = it)) }
        Dial.SHUTTER -> Wheel(auto, m.shutterNs == null, { actions.manual(m.copy(shutterNs = null)) }, a.shutters, a.shutters.nearest(m.shutterNs ?: ui.reading.shutterNs), { ExposureScale.label(it) }, { it % 3 == a.shutters.lastIndex % 3 }) { actions.manual(m.copy(shutterNs = it)) }
        Dial.EV -> {
            val all = a.ev.toList()
            val perStop = (1 / a.evStep.coerceAtLeast(.05f)).roundToInt()
            Wheel("0", m.ev == 0, { actions.manual(m.copy(ev = 0)) }, all, all.indexOf(m.ev).coerceAtLeast(0), { evLabel(it * a.evStep) }, { all[it] % perStop == 0 }) { actions.manual(m.copy(ev = it)) }
        }
        Dial.FOCUS -> {
            val far = stringResource(R.string.far)
            val near = stringResource(R.string.near)
            Wheel("AF", m.focus == null, { actions.manual(m.copy(focus = null)) }, if (a.focus) (0..100).toList() else emptyList(), ((m.focus ?: 0f) * 100).roundToInt(), { if (it == 0) far else if (it == 100) near else "$it" }, { it % 10 == 0 }) { actions.manual(m.copy(focus = it / 100f)) }
        }
        Dial.BALANCE -> if (a.kelvins.isNotEmpty()) {
            Wheel(auto, m.balance == WhiteBalance.AUTO && m.kelvin == null, { actions.manual(m.copy(balance = WhiteBalance.AUTO, kelvin = null)) }, a.kelvins, a.kelvins.nearest(m.kelvin ?: m.balance.kelvin), { "${it}K" }, { a.kelvins[it] % 500 == 0 }) {
                actions.manual(m.copy(balance = WhiteBalance.AUTO, kelvin = it))
            }
        } else Wheel(auto, m.balance == WhiteBalance.AUTO, { actions.manual(m.copy(balance = WhiteBalance.AUTO)) }, a.balances, a.balances.indexOf(m.balance).coerceAtLeast(0), { stringResource(it.label) }, { true }) { actions.manual(m.copy(balance = it)) }
        Dial.LOOK -> Wheel(stringResource(R.string.off), ui.settings.look == Look.NONE, { actions.settings(ui.settings.copy(look = Look.NONE)) }, Look.entries, ui.settings.look.ordinal, { stringResource(it.label) }, { true }) { actions.settings(ui.settings.copy(look = it)) }
    }
}

private fun <T> List<T>.nearest(now: T): Int where T : Number, T : Comparable<T> = indices.minByOrNull { abs(this[it].toDouble() - now.toDouble()) } ?: 0

/** A milled wheel seen from its edge, with its values above it and a light tick for every step. */
@Composable
fun Ruler(count: Int, at: Int, label: (Int) -> String, major: (Int) -> Boolean, name: String, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    if (count == 0) return
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    val accent = MaterialTheme.colorScheme.primary
    var position by remember(count) { mutableFloatStateOf(at.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    val change by rememberUpdatedState(onChange)
    LaunchedEffect(at, dragging) { if (!dragging) position = at.toFloat() }
    Canvas(
        modifier.height(48.dp).clipToBounds()
            .semantics {
                contentDescription = name
                stateDescription = label(at)
                progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..(count - 1f).coerceAtLeast(1f), (count - 2).coerceAtLeast(0))
                setProgress { change(it.roundToInt().coerceIn(0, count - 1)); true }
            }
            .pointerInput(count) {
                detectHorizontalDragGestures({ dragging = true }, { dragging = false }, { dragging = false }) { _, dx ->
                    val before = position.roundToInt()
                    position = (position - dx / STEP.toPx()).coerceIn(0f, count - 1f)
                    val now = position.roundToInt()
                    if (now != before) { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); change(now) }
                }
            },
    ) {
        val middle = size.width / 2
        val top = 20.dp.toPx()
        val now = position.roundToInt()
        drawRoundRect(
            Brush.horizontalGradient(listOf(Color(0xFF0E0F10), Color(0xFF3B3E43), Color(0xFF0E0F10))), Offset(0f, top), Size(size.width, size.height - top), CornerRadius(6.dp.toPx()),
        )
        // Ridges crowd together towards the sides, because the wheel is round.
        val turn = STEP.toPx() / middle
        fun x(steps: Float): Float? = (steps * turn).takeIf { abs(it) < 1.5f }?.let { middle + sin(it) * middle }
        for (i in -40..40) {
            val steps = i / 2f - (position * 2 % 1) / 2
            val at = x(steps) ?: continue
            val light = 1 - abs(at - middle) / middle
            drawLine(Color.Black.copy(alpha = .75f), Offset(at + 1.5f.dp.toPx(), top + 3.dp.toPx()), Offset(at + 1.5f.dp.toPx(), size.height - 3.dp.toPx()), 1.5f.dp.toPx())
            drawLine(Color.White.copy(alpha = .1f + .35f * light), Offset(at, top + 3.dp.toPx()), Offset(at, size.height - 3.dp.toPx()), 1.dp.toPx())
        }
        val value = measurer.measure(label(now), TextStyle(accent, 14.sp, FontWeight.Bold), maxLines = 1)
        drawText(value, topLeft = Offset(middle - value.size.width / 2, 0f))
        // Neighbours are named where there is room for them.
        fun names(range: IntProgression) {
            var edge = value.size.width / 2 + 12.dp.toPx()
            for (i in range) {
                if (!major(i)) continue
                val at = x(i - position) ?: break
                val text = measurer.measure(label(i), TextStyle(Color.White.copy(alpha = .75f * (1 - abs(at - middle) / middle) + .15f), 11.sp), maxLines = 1)
                val near = abs(at - middle) - text.size.width / 2
                if (near < edge) continue
                if (abs(at - middle) + text.size.width / 2 > middle) break
                drawText(text, topLeft = Offset(at - text.size.width / 2, 2.dp.toPx()))
                edge = abs(at - middle) + text.size.width / 2 + 10.dp.toPx()
            }
        }
        names(now + 1 until count)
        names(now - 1 downTo 0)
        drawRect(accent, Offset(middle - 1.5f.dp.toPx(), top), Size(3.dp.toPx(), size.height - top))
    }
}

private val STEP = 16.dp

/** The readings along the lower edge of the viewfinder. */
@Composable
fun ViewfinderLine(ui: CameraUi) {
    val pro = ui.mode == CameraMode.MANUAL
    val ev = if (pro) ui.manual.ev * ui.abilities.evStep else ui.quickEv
    val parts = listOfNotNull(
        ui.reading.shutterNs.takeIf { it > 0 }?.let(ExposureScale::label), ui.reading.aperture.takeIf { it > 0 }?.let { "F%.1f".format(Locale.ROOT, it) },
        evLabel(ev), ui.reading.iso.takeIf { it > 0 }?.let { "ISO $it" }, if (pro && ui.settings.raw && ui.rawAble == true) "RAW+J" else "JPEG",
        "AEL".takeIf { pro && ui.manual.locked },
    )
    Row(Modifier.fillMaxWidth().background(Color(0xCC000000)).padding(14.dp, 4.dp), Arrangement.SpaceBetween) {
        parts.forEach { Text(it, color = if (it == "AEL" || it == evLabel(ev) && abs(ev) > .05f) MaterialTheme.colorScheme.primary else Color.White, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
    }
}

/** How far the picture is from the right brightness, for when both values are set by hand. */
@Composable
fun ExposureMeter(stops: Float, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val name = stringResource(R.string.meter)
    val measurer = rememberTextMeasurer()
    Canvas(modifier.background(Shade, RoundedCornerShape(6.dp)).size(190.dp, 32.dp).semantics { contentDescription = name; stateDescription = evLabel(stops) }) {
        val step = 13.dp.toPx() / 2
        val low = size.height - 5.dp.toPx()
        for (i in -9..9) {
            val x = center.x + i * step * 1.5f
            drawLine(Color.White, Offset(x, low), Offset(x, low - (if (i % 3 == 0) 8 else 4).dp.toPx()), 1.dp.toPx())
            if (i % 3 == 0) {
                val t = measurer.measure(if (i == 0) "0" else "%+d".format(Locale.ROOT, i / 3), TextStyle(Color.White, 9.sp))
                drawText(t, topLeft = Offset(x - t.size.width / 2, 3.dp.toPx()))
            }
        }
        val x = center.x + stops.coerceIn(-3.2f, 3.2f) * 3 * step * 1.5f
        drawLine(accent, Offset(x, low + 2.dp.toPx()), Offset(x, low - 13.dp.toPx()), 3.dp.toPx())
    }
}
