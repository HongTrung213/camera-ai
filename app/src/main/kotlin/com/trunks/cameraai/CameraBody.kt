package com.trunks.cameraai

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** How far the finger moves for the next mode. */
private val STEP = 80.dp

/**
 * The bottom of the camera: the modes in a line above the shutter button. The one in the middle is chosen; tap another
 * name or slide the line. Tapping the chosen name lists all of them.
 */
@Composable
fun ModeDial(mode: CameraMode, onMode: (CameraMode) -> Unit, modifier: Modifier = Modifier, onAll: () -> Unit = {}, controls: @Composable () -> Unit) {
    val modes = CameraMode.entries
    val turn = remember { Animatable(mode.ordinal.toFloat()) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val pickMode by rememberUpdatedState(onMode)
    val step = with(LocalDensity.current) { STEP.toPx() }
    LaunchedEffect(mode) { turn.animateTo(mode.ordinal.toFloat(), spring(stiffness = 500f)) }
    val drag = rememberDraggableState { dx ->
        val before = turn.value.roundToInt()
        val next = (turn.value - dx / step).coerceIn(-.3f, modes.lastIndex + .3f)
        if (next.roundToInt() != before) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        scope.launch { turn.snapTo(next) }
    }
    Column(
        modifier.fillMaxWidth().height(140.dp).draggable(drag, Orientation.Horizontal, onDragStopped = {
            val chosen = modes[turn.value.roundToInt().coerceIn(0, modes.lastIndex)]
            pickMode(chosen)
            turn.animateTo(chosen.ordinal.toFloat(), spring(stiffness = 500f))
        }),
    ) {
        Layout(
            {
                modes.forEach { m ->
                    val on = m == mode
                    Box(Modifier.height(48.dp).widthIn(min = 48.dp).clip(CircleShape).selectable(on, role = Role.Tab) { if (on) onAll() else onMode(m) }, Alignment.Center) {
                        Text(
                            stringResource(m.label), Modifier.background(if (on) Raised else Color.Transparent, CircleShape).padding(14.dp, 7.dp),
                            if (on) MaterialTheme.colorScheme.primary else Color.White, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1,
                        )
                    }
                }
            },
            Modifier.fillMaxWidth().height(48.dp).clipToBounds(),
        ) { names, room ->
            val placed = names.map { it.measure(Constraints(maxHeight = room.maxHeight)) }
            val middles = ArrayList<Float>()
            var x = 0f
            placed.forEach { middles += x + it.width / 2f; x += it.width }
            layout(room.maxWidth, room.maxHeight) {
                val at = turn.value.coerceIn(0f, modes.lastIndex.toFloat())
                val low = at.toInt()
                val high = (low + 1).coerceAtMost(modes.lastIndex)
                val middle = middles[low] + (middles[high] - middles[low]) * (at - low) + (turn.value - at) * step
                placed.forEachIndexed { i, name ->
                    val left = room.maxWidth / 2f + middles[i] - middle - name.width / 2f
                    // The names fade towards the sides, but can still be read there.
                    val aside = abs(left + name.width / 2f - room.maxWidth / 2f) / (room.maxWidth / 2f)
                    name.placeWithLayer(left.roundToInt(), 0) { alpha = 1 - .35f * aside.coerceAtMost(1f) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Compact(controls) }
    }
}

/** White in a white ring. It gives way a little under the finger. */
@Composable
fun ShutterButton(busy: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.take_photo)
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val size by animateFloatAsState(if (pressed) .88f else 1f, spring(stiffness = 900f), label = "shutter")
    Box(
        Modifier.size(78.dp).border(3.5.dp, Color.White, CircleShape).clip(CircleShape)
            .clickable(touch, null, enabled = !busy, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        Alignment.Center,
    ) { Box(Modifier.size(63.dp).graphicsLayer { scaleX = size; scaleY = size }.background(if (busy) MaterialTheme.colorScheme.outline else Color.White, CircleShape)) }
}

/** A key with what it does written below its name. */
@Composable
fun BodyKey(name: String, about: String, on: Boolean, enabled: Boolean, onClick: () -> Unit) = Column(
    Modifier.size(62.dp, 52.dp).clip(MEDIUM).background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
        .selectable(on, enabled, Role.Checkbox, onClick = onClick),
    Arrangement.Center, Alignment.CenterHorizontally,
) {
    val tone = if (!enabled) MaterialTheme.colorScheme.outline else if (on) MaterialTheme.colorScheme.primary else Color.White
    Text(name, color = tone, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    Text(about, color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else tone, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, softWrap = false)
}

/** The switches at the top, for every mode except manual. What is switched on is lit. */
@Composable
fun TopTiles(ui: CameraUi, actions: CameraActions, menu: Boolean, shapes: Boolean, onShapes: () -> Unit, onMenu: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        TopKey(stringResource(R.string.fn_flash), state(ui.flash), ui.flash, actions.flash) { Icon(painterResource(if (ui.flash) R.drawable.ic_flash else R.drawable.ic_flash_off), null, Modifier.size(24.dp), it) }
        val timer = if (ui.timer == 0) state(false) else stringResource(R.string.timer_on, ui.timer)
        TopKey(stringResource(R.string.timer_off), timer, ui.timer > 0, actions.timer) { tone ->
            Icon(painterResource(R.drawable.ic_timer), null, Modifier.size(24.dp), tone)
            if (ui.timer > 0) Text(timer, color = tone, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        if (!ui.mode.isScan) TopKey(stringResource(R.string.fn_shape), ui.settings.shape.label, shapes, onShapes) { tone ->
            Text(ui.settings.shape.label, Modifier.border(1.6.dp, tone, RoundedCornerShape(6.dp)).padding(7.dp, 2.dp), tone, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
        }
        MenuKey(menu, onMenu)
    }
}

@Composable
fun MenuKey(open: Boolean, onClick: () -> Unit) = TopKey(stringResource(R.string.menu), stringResource(if (open) R.string.menu_close else R.string.fn_open), open, onClick) { Icon(painterResource(R.drawable.ic_tune), null, Modifier.size(24.dp), it) }

@Composable
private fun TopKey(name: String, value: String, lit: Boolean, onClick: () -> Unit, content: @Composable (Color) -> Unit) = Row(
    Modifier.height(48.dp).widthIn(min = 56.dp).clip(CircleShape).background(if (lit) Raised else Color.Transparent).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = name; stateDescription = value }.padding(horizontal = 12.dp),
    Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
) { content(if (lit) MaterialTheme.colorScheme.primary else Color.White) }

/** All shapes at once, each drawn as it will be. */
@Composable
fun ShapePanel(ui: CameraUi, screen: Float, onPick: (Shape) -> Unit) = Row(
    Modifier.fillMaxWidth().background(Panel, LARGE).horizontalScroll(rememberScrollState()).padding(6.dp),
) {
    Shape.entries.forEach { shape ->
        val on = shape == ui.settings.shape
        val tone = if (on) MaterialTheme.colorScheme.primary else Color.White
        Column(Modifier.width(56.dp).clip(MEDIUM).background(if (on) Raised else Color.Transparent).selectable(on, role = Role.RadioButton) { onPick(shape) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(34.dp)) {
                val tall = size.height.coerceAtMost(size.width * .72f * shape.on(screen))
                val box = Size(tall / shape.on(screen), tall)
                drawRoundRect(tone, Offset((size.width - box.width) / 2, (size.height - box.height) / 2), box, CornerRadius(2.dp.toPx()), if (on) Fill else Stroke(1.5f.dp.toPx()))
            }
            Text(shape.label, Modifier.padding(top = 4.dp), tone, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        }
    }
}

/** A key with a picture for the bottom of the camera. */
@Composable
fun IconKey(@DrawableRes icon: Int, about: String, on: Boolean, onClick: () -> Unit) = Column(
    Modifier.size(60.dp, 56.dp).clip(MEDIUM).background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).selectable(on, role = Role.Button, onClick = onClick),
    Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    val tone = if (on) MaterialTheme.colorScheme.primary else Color.White
    Icon(painterResource(icon), null, Modifier.size(24.dp), tone)
    Text(about, color = tone, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
}

/** A round key without words, for what everybody knows. */
@Composable
fun RoundKey(@DrawableRes icon: Int, name: String, onClick: () -> Unit) = Box(
    Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).clickable(role = Role.Button, onClick = onClick), Alignment.Center,
) { Icon(painterResource(icon), name, Modifier.size(24.dp), Color.White) }

@Composable
private fun state(on: Boolean) = stringResource(if (on) R.string.on else R.string.off)

/** A switch with a picture, or its value where a picture would say less. */
@Composable
private fun MenuKey(name: String, state: String, on: Boolean, modifier: Modifier, @DrawableRes icon: Int?, enabled: Boolean = true, onClick: () -> Unit) = Column(
    modifier.clip(MEDIUM).clickable(enabled, role = Role.Button, onClick = onClick).semantics { stateDescription = state }.padding(vertical = 8.dp),
    Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
) {
    val tone = if (!enabled) MaterialTheme.colorScheme.outline else if (on) MaterialTheme.colorScheme.onPrimary else Color.White
    Box(Modifier.size(48.dp).background(if (on) MaterialTheme.colorScheme.primary else Raised, CircleShape), Alignment.Center) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(24.dp), tone)
        else Text(state, color = tone, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
    Text(name, color = if (enabled) Color.White else tone, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
}

/** All switches at once. What is on is lit. */
@Composable
fun MenuPanel(ui: CameraUi, actions: CameraActions, info: Boolean, onInfo: () -> Unit, onShapes: () -> Unit, onFrame: () -> Unit, onMore: () -> Unit) {
    val s = ui.settings
    @Composable
    fun Switch(@StringRes name: Int, @DrawableRes icon: Int, on: Boolean, modifier: Modifier, next: Settings) = MenuKey(stringResource(name), state(on), on, modifier, icon) { actions.settings(next) }
    Column(Modifier.fillMaxWidth().background(Panel, LARGE).padding(8.dp, 8.dp, 8.dp, 4.dp)) {
        val pro = ui.mode == CameraMode.MANUAL
        val raw = pro && s.raw && ui.rawAble != false
        // The other modes have these at the top already.
        if (pro) Row {
            val part = Modifier.weight(1f)
            MenuKey(stringResource(R.string.fn_flash), state(ui.flash), ui.flash, part, if (ui.flash) R.drawable.ic_flash else R.drawable.ic_flash_off, onClick = actions.flash)
            MenuKey(stringResource(R.string.timer_off), if (ui.timer == 0) state(false) else stringResource(R.string.timer_on, ui.timer), ui.timer > 0, part, R.drawable.ic_timer.takeIf { ui.timer == 0 }, onClick = actions.timer)
            MenuKey(stringResource(R.string.fn_shape), s.shape.label, false, part, null, onClick = onShapes)
            MenuKey(stringResource(R.string.fn_file), if (raw) "RAW" else "JPEG", raw, part, null, enabled = ui.rawAble != false) { actions.settings(s.copy(raw = !s.raw)) }
        }
        Row {
            val part = Modifier.weight(1f)
            Switch(R.string.fn_grid, R.drawable.ic_grid, s.grid, part, s.copy(grid = !s.grid))
            if (pro) Switch(R.string.fn_histogram, R.drawable.ic_histogram, s.proHistogram, part, s.copy(proHistogram = !s.proHistogram)) else Switch(R.string.fn_histogram, R.drawable.ic_histogram, s.histogram, part, s.copy(histogram = !s.histogram))
            Switch(R.string.fn_peaks, R.drawable.ic_peaks, s.peaks, part, s.copy(peaks = !s.peaks))
            Switch(R.string.fn_coach, R.drawable.ic_coach, s.coach, part, s.copy(coach = !s.coach))
        }
        Row {
            val part = Modifier.weight(1f)
            MenuKey(stringResource(R.string.frame), state(s.frame), s.frame, part, R.drawable.ic_frame, onClick = onFrame)
            Switch(R.string.fn_stamp, R.drawable.ic_stamp, s.stamp, part, s.copy(stamp = !s.stamp))
            MenuKey(stringResource(if (info) R.string.fn_view_hide else R.string.fn_view_show), stringResource(if (info) R.string.fn_view_full else R.string.fn_view_clean), !info, part, R.drawable.ic_eye, onClick = onInfo)
            MenuKey(stringResource(R.string.fn_gallery), stringResource(R.string.fn_open), false, part, R.drawable.ic_photos, onClick = actions.pick)
        }
        Box(Modifier.fillMaxWidth().height(48.dp).clip(MEDIUM).clickable(role = Role.Button, onClick = onMore), Alignment.Center) {
            Text(stringResource(R.string.menu_more), color = MaterialTheme.colorScheme.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
