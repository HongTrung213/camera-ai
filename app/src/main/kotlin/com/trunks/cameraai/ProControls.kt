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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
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
fun ProTopBar(ui: CameraUi, actions: CameraActions, info: Boolean, onInfo: () -> Unit, fn: Boolean, onFn: () -> Unit, onDial: (Dial) -> Unit, onMore: () -> Unit) {
    val able = ui.abilities.isos.isNotEmpty() && ui.abilities.shutters.isNotEmpty()
    Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp))) {
            Program.entries.forEach { p ->
                val on = p == ui.manual.program
                Text(
                    p.letter,
                    Modifier.background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .selectable(on, able || p == Program.AUTO, Role.RadioButton) { actions.manual(ui.manual.with(p, ui.abilities, ui.reading)); onDial(p.dial) }
                        .widthIn(min = 42.dp).padding(8.dp, 8.dp),
                    color = when { on -> MaterialTheme.colorScheme.onPrimary; !able -> MaterialTheme.colorScheme.outline; else -> MaterialTheme.colorScheme.onSurface },
                    textAlign = TextAlign.Center, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Box(Modifier.weight(1f))
        TextKey("DISP", info, onClick = onInfo)
        TextKey("Fn", fn, onClick = onFn)
        IconButton(onMore) { Icon(painterResource(R.drawable.ic_more), stringResource(R.string.more)) }
    }
}

@Composable
fun TextKey(text: String, on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) = Text(
    text, modifier.clip(RoundedCornerShape(8.dp)).selectable(on, enabled, Role.Checkbox, onClick = onClick).padding(10.dp, 12.dp),
    color = if (enabled) pick(on) else MaterialTheme.colorScheme.outline, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .5.sp, maxLines = 1,
)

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
                Dial.BALANCE -> ui.abilities.balances.size > 1
                Dial.LOOK -> true
            }
            val byHand = when (d) {
                Dial.ISO -> m.iso != null
                Dial.SHUTTER -> m.shutterNs != null
                Dial.EV -> m.ev != 0
                Dial.FOCUS -> m.focus != null
                Dial.BALANCE -> m.balance != WhiteBalance.AUTO
                Dial.LOOK -> ui.settings.look != Look.NONE
            }
            val value = when (d) {
                Dial.ISO -> (m.iso ?: ui.reading.iso.takeIf { it > 0 })?.toString() ?: "A"
                Dial.SHUTTER -> (m.shutterNs ?: ui.reading.shutterNs.takeIf { it > 0 })?.let(ExposureScale::label) ?: "A"
                Dial.EV -> evLabel(m.ev * ui.abilities.evStep)
                Dial.FOCUS -> m.focus?.let { "${(it * 100).roundToInt()}" } ?: "AF"
                Dial.BALANCE -> if (m.balance == WhiteBalance.AUTO) "AWB" else stringResource(m.balance.label)
                Dial.LOOK -> stringResource(ui.settings.look.label)
            }
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).selectable(d == open, usable, Role.Tab) { onOpen(d) }.padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(d.label), color = if (usable) pick(d == open) else MaterialTheme.colorScheme.outline, fontSize = 11.sp, maxLines = 1)
                Text(
                    if (usable) value else "–", fontSize = 14.sp, fontWeight = if (byHand) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = when { !usable -> MaterialTheme.colorScheme.outline; d == open -> MaterialTheme.colorScheme.primary; byHand -> Color.White; else -> MaterialTheme.colorScheme.onSurfaceVariant },
                )
            }
        }
    }
}

private fun evLabel(ev: Float) = if (abs(ev) < .05f) "±0" else "%+.1f".format(Locale.ROOT, ev)

@Composable
fun DialPanel(dial: Dial, ui: CameraUi, actions: CameraActions) {
    val m = ui.manual
    val a = ui.abilities
    Column(Modifier.fillMaxWidth().background(Shade, RoundedCornerShape(16.dp)).padding(vertical = 4.dp)) {
        @Composable
        fun <T> Scale(auto: String, isAuto: Boolean, onAuto: () -> Unit, values: List<T>, at: Int, label: (T) -> String, major: (Int) -> Boolean, onChange: (T) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
            Choice(auto, isAuto, onAuto)
            Ruler(values.size, at, { label(values[it]) }, major, stringResource(dial.label), Modifier.weight(1f)) { onChange(values[it]) }
        }
        when (dial) {
            Dial.ISO -> Scale(stringResource(R.string.auto), m.iso == null, { actions.manual(m.copy(iso = null)) }, a.isos, a.isos.nearest(m.iso ?: ui.reading.iso), { "$it" }, { it % 3 == a.isos.indexOf(100).coerceAtLeast(0) % 3 }) { actions.manual(m.copy(iso = it)) }
            Dial.SHUTTER -> Scale(stringResource(R.string.auto), m.shutterNs == null, { actions.manual(m.copy(shutterNs = null)) }, a.shutters, a.shutters.nearest(m.shutterNs ?: ui.reading.shutterNs), ExposureScale::label, { it % 3 == a.shutters.lastIndex % 3 }) { actions.manual(m.copy(shutterNs = it)) }
            Dial.EV -> {
                val all = a.ev.toList()
                val perStop = (1 / a.evStep.coerceAtLeast(.05f)).roundToInt()
                Scale("0", m.ev == 0, { actions.manual(m.copy(ev = 0)) }, all, all.indexOf(m.ev).coerceAtLeast(0), { evLabel(it * a.evStep) }, { all[it] % perStop == 0 }) { actions.manual(m.copy(ev = it)) }
            }
            Dial.FOCUS -> {
                val all = (0..100).toList()
                Scale("AF", m.focus == null, { actions.manual(m.copy(focus = null)) }, all, ((m.focus ?: 0f) * 100).roundToInt(), { "$it" }, { it % 10 == 0 }) { actions.manual(m.copy(focus = it / 100f)) }
                Row(Modifier.fillMaxWidth().padding(start = 66.dp, end = 14.dp), Arrangement.SpaceBetween) { Text(stringResource(R.string.far), color = Color.White, fontSize = 11.sp); Text(stringResource(R.string.near), color = Color.White, fontSize = 11.sp) }
            }
            Dial.BALANCE -> Row(Modifier.horizontalScroll(rememberScrollState())) {
                a.balances.forEach { b -> Choice(stringResource(b.label), b == m.balance) { actions.manual(m.copy(balance = b)) } }
            }
            Dial.LOOK -> {
                LookStrip(ui.thumbs, ui.settings.look, ui.suggested) { actions.settings(ui.settings.copy(look = it)) }
                if (ui.settings.look != Look.NONE) StrengthRow(ui.settings.strength, Modifier.padding(horizontal = 14.dp)) { actions.settings(ui.settings.copy(strength = it)) }
            }
        }
        if (dial == Dial.ISO || dial == Dial.SHUTTER || dial == Dial.EV) Text(
            stringResource(m.program.about), Modifier.fillMaxWidth().padding(8.dp, 0.dp, 8.dp, 4.dp), MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, textAlign = TextAlign.Center,
        )
    }
}

private fun <T> List<T>.nearest(now: T): Int where T : Number, T : Comparable<T> = indices.minByOrNull { abs(this[it].toDouble() - now.toDouble()) } ?: 0

/** A scale that slides under a fixed mark, like the ring of a lens, with a light tick for every step. */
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
        modifier.height(58.dp).clipToBounds()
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
        val step = STEP.toPx()
        val middle = size.width / 2
        val base = size.height - 6.dp.toPx()
        val now = position.roundToInt()
        for (i in 0 until count) {
            val x = middle + (i - position) * step
            if (x < -step || x > size.width + step) continue
            val fade = (1 - abs(x - middle) / middle).coerceIn(.15f, 1f)
            val big = major(i)
            drawLine(Color.White.copy(alpha = fade), Offset(x, base), Offset(x, base - (if (big) 14 else 8).dp.toPx()), (if (big) 1.5f else 1f).dp.toPx())
            // Labels keep clear of the value in the middle.
            if (big && abs(x - middle) > 38.dp.toPx()) {
                val text = measurer.measure(label(i), TextStyle(Color.White.copy(alpha = fade * .8f), 10.sp))
                drawText(text, topLeft = Offset(x - text.size.width / 2, base - 30.dp.toPx()))
            }
        }
        val value = measurer.measure(label(now), TextStyle(accent, 17.sp, FontWeight.SemiBold))
        drawText(value, topLeft = Offset(middle - value.size.width / 2, 2.dp.toPx()))
        drawLine(accent, Offset(middle, base + 4.dp.toPx()), Offset(middle, base - 20.dp.toPx()), 2.5.dp.toPx())
    }
}

private val STEP = 13.dp

/** The rest of the camera's switches, as on the function menu of a camera. */
@Composable
fun FnPanel(ui: CameraUi, actions: CameraActions) {
    val s = ui.settings
    val on = stringResource(R.string.on)
    val off = stringResource(R.string.off)
    Column(Modifier.fillMaxWidth().background(Color(0xE610120E), RoundedCornerShape(16.dp)).padding(6.dp)) {
        @Composable
        fun Line(vararg keys: @Composable (Modifier) -> Unit) = Row(Modifier.fillMaxWidth()) { keys.forEach { it(Modifier.weight(1f)) } }

        @Composable
        fun Key(name: String, value: String, lit: Boolean, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) = Column(
            modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled, role = Role.Button, onClick = onClick).padding(2.dp, 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1)
            Text(value, color = if (!enabled) MaterialTheme.colorScheme.outline else if (lit) MaterialTheme.colorScheme.primary else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
        Line(
            { Key(stringResource(R.string.fn_file), if (s.raw && ui.rawAble != false) "RAW+J" else "JPEG", s.raw, it, ui.rawAble != false) { actions.settings(s.copy(raw = !s.raw)) } },
            { Key(stringResource(R.string.fn_shape), s.shape.label, s.shape != Shape.FOUR_THREE, it) { actions.settings(s.copy(shape = Shape.entries[(s.shape.ordinal + 1) % Shape.entries.size])) } },
            { Key(stringResource(R.string.fn_flash), if (ui.flash) on else off, ui.flash, it) { actions.flash() } },
            { Key(stringResource(R.string.timer_off), if (ui.timer == 0) off else "${ui.timer}s", ui.timer > 0, it) { actions.timer() } },
        )
        Line(
            { Key(stringResource(R.string.fn_peaks), if (s.peaks) on else off, s.peaks, it) { actions.settings(s.copy(peaks = !s.peaks)) } },
            { Key(stringResource(R.string.fn_grid), if (s.grid) on else off, s.grid, it) { actions.settings(s.copy(grid = !s.grid)) } },
            { Key(stringResource(R.string.frame), if (s.frame) on else off, s.frame, it) { actions.settings(s.copy(frame = !s.frame)) } },
            { Key(stringResource(R.string.fn_gallery), stringResource(R.string.fn_open), false, it) { actions.pick() } },
        )
    }
}

/** What a viewfinder shows along its top edge. */
@Composable
fun ViewfinderLine(ui: CameraUi, modifier: Modifier = Modifier) {
    val parts = listOfNotNull(
        ui.manual.program.letter, if (ui.settings.raw && ui.rawAble == true) "RAW+J" else "JPEG", ui.settings.shape.label,
        ui.mm.takeIf { it > 0 }?.let { "${it.roundToInt()}mm" }, ui.reading.aperture.takeIf { it > 0 }?.let { "F%.1f".format(Locale.ROOT, it) },
        "AEL".takeIf { ui.manual.locked }, if (ui.manual.focus != null) "MF" else "AF",
    )
    Row(modifier.background(Shade, RoundedCornerShape(6.dp)).padding(10.dp, 4.dp), Arrangement.spacedBy(12.dp)) {
        parts.forEach { Text(it, color = if (it == "AEL") MaterialTheme.colorScheme.primary else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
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
