package com.trunks.cameraai

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trunks.cameraai.imaging.Bokeh
import com.trunks.cameraai.imaging.ColorAdvice
import com.trunks.cameraai.imaging.FocalAdvice
import com.trunks.cameraai.imaging.Hint
import com.trunks.cameraai.imaging.Lesson
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.Quad
import com.trunks.cameraai.imaging.SkillId
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

/** Everything the camera screen draws around and on top of the preview. */
data class CameraUi(
    val mode: CameraMode = CameraMode.PHOTO,
    val settings: Settings = Settings(),
    val hint: Hint? = null,
    val subject: com.trunks.cameraai.imaging.Box? = null,
    val target: com.trunks.cameraai.imaging.Box? = null,
    val tilt: Float? = null,
    val page: Quad? = null,
    val suggested: Look? = null,
    val thumbs: Map<Look, Bitmap> = emptyMap(),
    /** The assistant's proposals for the picture on screen. */
    val color: ColorAdvice? = null,
    val focal: FocalAdvice? = null,
    /** The colour proposal the user accepted. */
    val taken: ColorAdvice? = null,
    /** Stops above or below the right exposure while the user sets it. */
    val meter: Float? = null,
    val histogram: FloatArray? = null,
    val peaks: Bitmap? = null,
    val flash: Boolean = false,
    val timer: Int = 0,
    val countdown: Int = 0,
    val busy: Boolean = false,
    val lastShot: LastShot? = null,
    val pageCount: Int = 0,
    /** 0 when the front of a card is next, 1 when the back is. */
    val cardSide: Int = 0,
    val stops: List<Int> = emptyList(),
    val mm: Float = 0f,
    val manual: Manual = Manual(),
    val abilities: Abilities = Abilities(),
    val reading: Reading = Reading(),
    val focusSpot: Offset? = null,
    /** Exposure compensation in stops, made by sliding on the picture. */
    val quickEv: Float = 0f,
    val rawAble: Boolean? = null,
    /** Photo number in a burst, or 0. */
    val burst: Int = 0,
    val burstOf: Int = 0,
    val skill: ActiveSkill? = null,
    /** How well the picture follows the skill's angle. */
    val lesson: Lesson? = null,
    val suggestedSkill: SkillId? = null,
    val task: String? = null,
    val message: String? = null,
)

class CameraActions(
    val shoot: () -> Unit = {}, val mode: (CameraMode) -> Unit = {}, val flip: () -> Unit = {}, val flash: () -> Unit = {},
    val timer: () -> Unit = {}, val settings: (Settings) -> Unit = {}, val pick: () -> Unit = {}, val openLast: () -> Unit = {},
    val openPages: () -> Unit = {}, val focal: (Int) -> Unit = {}, val manual: (Manual) -> Unit = {},
    val takeColor: (ColorAdvice?) -> Unit = {}, val skill: (SkillId, Int) -> Unit = { _, _ -> }, val endSkill: () -> Unit = {},
)

enum class Dial(@param:StringRes val label: Int) { SHUTTER(R.string.dial_shutter), ISO(R.string.dial_iso), EV(R.string.dial_ev), FOCUS(R.string.dial_focus), BALANCE(R.string.dial_balance), LOOK(R.string.dial_look) }

internal val Shade = Color(0xB30B0B0C)

@Composable
fun CameraContent(ui: CameraUi, actions: CameraActions, startDial: Dial? = null, startFn: Boolean = false, preview: @Composable BoxScope.() -> Unit) {
    var picked by remember { mutableStateOf(startDial) }
    var more by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(startFn) }
    /** Whether the viewfinder shows its readings, or only the picture. */
    var info by remember { mutableStateOf(true) }
    /** The tip stays for a while after an angle is chosen, then only until the picture is right. */
    var fresh by remember(ui.skill?.way) { mutableStateOf(true) }
    LaunchedEffect(ui.skill?.way) { delay(6000); fresh = false }
    var skills by remember { mutableStateOf(false) }
    var strengthOpen by remember { mutableStateOf(false) }
    val pro = ui.mode == CameraMode.MANUAL
    val dial = picked?.takeIf { it != Dial.EV || ui.manual.program != Program.MANUAL } ?: ui.manual.program.dial
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (pro) ProTopBar(ui, actions, menu, { menu = !menu }) { picked = it; menu = false } else TopTiles(ui, actions, menu, { skills = true }) { menu = !menu }
        // The controls get their room first; on a short screen the preview shrinks instead of the shutter button.
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.TopCenter) {
            Box(Modifier.aspectRatio(3 / 4f).clip(RoundedCornerShape(4.dp)).background(Color.Black)) {
                preview()
                ui.peaks?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                if (info) Guides(ui)
                Column(Modifier.align(Alignment.TopCenter).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) { 
                    Notices(ui, hints = info && !pro)
                    if (info && ui.lesson != null && ui.settings.coach && ui.burst == 0 && ui.hint != Hint.GOOD) CheckRow(ui.lesson)
                }
                Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.padding(10.dp, 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                        if (menu) MenuPanel(ui, actions, info, { info = !info }) { menu = false; more = true }
                        else {
                            if (pro && dial == Dial.LOOK) LookPanel(ui, actions)
                            else if (pro && info && ui.manual.program == Program.MANUAL && ui.meter != null) ExposureMeter(ui.meter)
                            if ((ui.mode.hasLooks || ui.skill != null) && strengthOpen && ui.settings.look != Look.NONE) {
                                StrengthRow(ui.settings.strength, Modifier.fillMaxWidth().background(Shade, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp)) { actions.settings(ui.settings.copy(strength = it)) }
                            }
                            if (ui.skill != null && info && (fresh || ui.hint != Hint.GOOD)) SkillTip(ui.skill.way)
                            if (ui.mode == CameraMode.LONG) TrailsSwitch(ui.settings, actions.settings)
                            if (ui.mode == CameraMode.AI) ui.suggestedSkill?.let { SkillOffer(it) { actions.skill(it, 0) } }
                            if (ui.mode == CameraMode.AI) ui.focal?.let { FocalTip(it, actions.focal) }
                            if (!ui.mode.isScan && ui.stops.isNotEmpty()) FocalRow(ui, actions.focal)
                        }
                    }
                    if (info && !ui.mode.isScan) ViewfinderLine(ui)
                }
                if (ui.countdown > 0) Text("${ui.countdown}", Modifier.align(Alignment.Center), Color.White, fontSize = 96.sp, fontWeight = FontWeight.Light)
            }
        }
        // The same height in every mode, so that nothing jumps when the dial is turned.
        Box(Modifier.fillMaxWidth().height(98.dp), Alignment.Center) {
            if (ui.skill != null) SkillPanel(ui.skill, ui, actions) { strengthOpen = !strengthOpen } else when (ui.mode) {
                CameraMode.AI -> AiPanel(ui, actions)
                CameraMode.PHOTO, CameraMode.NIGHT, CameraMode.HDR, CameraMode.ACTION, CameraMode.LONG -> LookStrip(ui.thumbs, ui.settings.look, ui.suggested) {
                    // A second tap on the chosen look opens its strength.
                    if (it == ui.settings.look) strengthOpen = !strengthOpen else actions.settings(ui.settings.copy(look = it))
                }
                CameraMode.PORTRAIT -> PortraitRow(ui.settings, actions.settings)
                CameraMode.MANUAL -> Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    DialRow(ui, dial) { picked = it; menu = false }
                    CommandWheel(dial, ui, actions)
                }
                CameraMode.DOCUMENT -> TextButton({ actions.settings(ui.settings.copy(autoScan = !ui.settings.autoScan)) }) {
                    Text(stringResource(if (ui.settings.autoScan) R.string.auto_scan_on else R.string.auto_scan_off), color = pick(ui.settings.autoScan))
                }
                CameraMode.CARD -> Text(stringResource(if (ui.cardSide == 0) R.string.card_front else R.string.card_back), color = MaterialTheme.colorScheme.primary)
            }
        }
        ModeDial(ui.mode, actions.mode) {
            Box(Modifier.size(58.dp, 56.dp), Alignment.Center) {
                if (ui.mode.isScan) { if (ui.pageCount > 0) TextButton(actions.openPages, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.pages_so_far, ui.pageCount), maxLines = 1) } }
                else if (ui.lastShot != null) LastShotButton(ui.lastShot, actions.openLast)
                else IconButton(actions.pick, Modifier.size(56.dp)) { Icon(painterResource(R.drawable.ic_photos), stringResource(R.string.open_photo), Modifier.size(28.dp)) }
            }
            if (pro) BodyKey("AEL", stringResource(R.string.key_lock), ui.manual.locked, ui.manual.program != Program.MANUAL) { actions.manual(ui.manual.copy(locked = !ui.manual.locked)) }
            ShutterButton(ui.busy || ui.countdown > 0, actions.shoot)
            if (pro) BodyKey(if (ui.manual.focus == null) "AF" else "MF", stringResource(if (ui.manual.focus == null) R.string.key_af else R.string.key_mf), ui.manual.focus != null, ui.abilities.focus) {
                actions.manual(ui.manual.copy(focus = if (ui.manual.focus == null) 0f else null))
                picked = if (ui.manual.focus == null) Dial.FOCUS else null
                menu = false
            }
            Box(Modifier.size(58.dp, 56.dp), Alignment.Center) {
                IconButton(actions.flip, Modifier.size(56.dp)) { Icon(painterResource(R.drawable.ic_flip), stringResource(R.string.switch_camera), Modifier.size(28.dp)) }
            }
        }
    }
    if (skills) SkillSheet(ui, { actions.skill(it, 0); skills = false }, { actions.endSkill(); skills = false }) { skills = false }
    if (more) MoreSheet(ui.settings, actions.settings) { more = false }
}

internal val CameraMode.label: Int
    @StringRes get() = when (this) {
        CameraMode.AI -> R.string.mode_ai
        CameraMode.PHOTO -> R.string.mode_photo
        CameraMode.PORTRAIT -> R.string.mode_portrait
        CameraMode.NIGHT -> R.string.mode_night
        CameraMode.HDR -> R.string.mode_hdr
        CameraMode.ACTION -> R.string.mode_action
        CameraMode.LONG -> R.string.mode_long
        CameraMode.MANUAL -> R.string.mode_manual
        CameraMode.DOCUMENT -> R.string.mode_document
        CameraMode.CARD -> R.string.mode_card
    }

val Look.label: Int
    @StringRes get() = when (this) {
        Look.NONE -> R.string.look_none
        Look.TRUE_TONE -> R.string.look_true
        Look.VIVID -> R.string.look_vivid
        Look.DSLR_NEUTRAL -> R.string.look_dslr
        Look.DSLR_PORTRAIT -> R.string.look_dslr_portrait
        Look.EARLY_CCD -> R.string.look_ccd
        Look.PORTRAIT_FILM -> R.string.look_portrait_film
        Look.GOLD_FILM -> R.string.look_gold_film
        Look.SLIDE_FILM -> R.string.look_slide_film
        Look.CINEMA_NIGHT -> R.string.look_cinema
        Look.INSTANT -> R.string.look_instant
        Look.WARM_FILM -> R.string.look_warm_film
        Look.GREEN_FILM -> R.string.look_green_film
        Look.BLUE_HOUR -> R.string.look_blue_hour
        Look.FADED -> R.string.look_faded
        Look.MONO -> R.string.look_mono
        Look.MONO_HARD -> R.string.look_mono_hard
        Look.CLEAR -> R.string.look_clear
        Look.CINEMA_DAY -> R.string.look_cinema_day
        Look.MONO_WARM -> R.string.look_mono_warm
        Look.MONO_COOL -> R.string.look_mono_cool
    }

internal val WhiteBalance.label: Int
    @StringRes get() = when (this) {
        WhiteBalance.AUTO -> R.string.auto
        WhiteBalance.LAMP -> R.string.wb_lamp
        WhiteBalance.TUBE -> R.string.wb_tube
        WhiteBalance.SUN -> R.string.wb_sun
        WhiteBalance.CLOUD -> R.string.wb_cloud
        WhiteBalance.SHADE -> R.string.wb_shade
    }

@Composable
internal fun pick(on: Boolean) = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

@Composable
internal fun Choice(text: String, selected: Boolean, onClick: () -> Unit) = Text(
    text,
    Modifier.clip(CircleShape).selectable(selected, role = Role.Tab, onClick = onClick).padding(14.dp, 12.dp),
    color = pick(selected), fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, style = MaterialTheme.typography.bodyMedium,
)

@Composable
private fun FocalRow(ui: CameraUi, onPick: (Int) -> Unit) {
    val current = ui.stops.minBy { abs(it - ui.mm) }
    Row(Modifier.background(Shade, CircleShape).horizontalScroll(rememberScrollState()).padding(3.dp)) {
        ui.stops.forEach { stop ->
            val on = stop == current
            // After a pinch the chip shows the exact length in between.
            val text = if (on) "${ui.mm.roundToInt()}mm" else "$stop"
            Text(
                text,
                Modifier.widthIn(min = 40.dp).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .selectable(on, role = Role.RadioButton) { onPick(stop) }.padding(8.dp, 9.dp),
                color = if (on) MaterialTheme.colorScheme.onPrimary else Color.White, textAlign = TextAlign.Center, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            )
        }
    }
}

@Composable
private fun PortraitRow(s: Settings, onChange: (Settings) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        APERTURES.forEach { f -> Choice("f/$f", f == s.aperture) { onChange(s.copy(aperture = f)) } }
        Box(Modifier.padding(horizontal = 6.dp).size(1.dp, 20.dp).background(MaterialTheme.colorScheme.outline))
        Bokeh.entries.forEach { b -> Choice(stringResource(b.label), b == s.bokeh) { onChange(s.copy(bokeh = b)) } }
    }
}

val APERTURES = listOf(1.4f, 2f, 2.8f, 4f, 5.6f)

val Bokeh.label: Int
    @StringRes get() = when (this) {
        Bokeh.ROUND -> R.string.bokeh_round
        Bokeh.SWIRL -> R.string.bokeh_swirl
        Bokeh.SOFT -> R.string.bokeh_soft
        Bokeh.HEXAGON -> R.string.bokeh_hexagon
    }

@Composable
private fun LastShotButton(shot: LastShot?, onClick: () -> Unit) {
    val picture = shot?.thumbnail ?: return
    val label = stringResource(R.string.last_photo)
    Box(Modifier.size(56.dp), Alignment.Center) {
        Image(
            picture.asImageBitmap(), label,
            Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick), contentScale = ContentScale.Crop,
        )
        shot.progress?.let { CircularProgressIndicator({ it }, Modifier.size(40.dp), trackColor = Color(0x66000000)) }
    }
}

@Composable
private fun Notices(ui: CameraUi, hints: Boolean) {
    val good = ui.burst == 0 && if (ui.mode.isScan) ui.page != null else ui.hint == Hint.GOOD
    val hint = when {
        ui.burst > 0 -> stringResource(if (ui.mode == CameraMode.ACTION) R.string.action_running else R.string.night_hold, ui.burst, ui.burstOf)
        ui.mode.isScan -> stringResource(if (ui.page == null) R.string.hint_find_page else if (ui.mode == CameraMode.DOCUMENT && ui.settings.autoScan) R.string.hint_hold_page else R.string.hint_page_found)
        !hints || !ui.settings.coach || ui.hint == null -> null
        good && ui.skill != null -> stringResource(R.string.skill_good)
        else -> stringResource(ui.hint.label)
    }
    @Composable
    fun Chip(text: String, back: Color, front: Color) = Text(
        text, Modifier.padding(bottom = 6.dp).background(back, CircleShape).padding(16.dp, 8.dp), front, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, fontSize = 15.sp,
    )
    if (hint != null) Chip(hint, if (good) Confirm else Shade, if (good) Color.Black else Color.White)
    if (ui.focusSpot != null && ui.quickEv == 0f && !ui.mode.isScan) Chip(stringResource(R.string.slide_ev), Shade, Color.White)
    ui.message?.let { Chip(it, Color(0xE60B0B0C), Color.White) }
    ui.task?.let { Chip(it, Shade, Color.White) }
    ui.lastShot?.progress?.let { Chip(stringResource(R.string.sharpening, (it * 100).toInt()), Shade, Color.White) }
    if (!canPreviewLooks && !ui.mode.isScan && (ui.settings.look != Look.NONE || ui.mode == CameraMode.AI && (ui.settings.aiAuto || ui.taken != null))) Chip(stringResource(R.string.look_later), Shade, Color.White)
}

private val Hint.label: Int
    @StringRes get() = when (this) {
        Hint.HOLD_STILL -> R.string.hint_hold_still
        Hint.TOO_DARK -> R.string.hint_too_dark
        Hint.TOO_BRIGHT -> R.string.hint_too_bright
        Hint.ROTATE_CLOCKWISE -> R.string.hint_rotate_cw
        Hint.ROTATE_COUNTERCLOCKWISE -> R.string.hint_rotate_ccw
        Hint.MOVE_BACK -> R.string.hint_move_back
        Hint.MOVE_CLOSER -> R.string.hint_move_closer
        Hint.TILT_UP -> R.string.hint_tilt_up
        Hint.TILT_DOWN -> R.string.hint_tilt_down
        Hint.PAN_LEFT -> R.string.hint_pan_left
        Hint.PAN_RIGHT -> R.string.hint_pan_right
        Hint.LOWER_TO_EYES -> R.string.hint_lower_eyes
        Hint.RAISE_TO_EYES -> R.string.hint_raise_eyes
        Hint.LOWER_TO_PET -> R.string.hint_lower_pet
        Hint.LOOK_DOWN -> R.string.hint_look_down
        Hint.FROM_ABOVE -> R.string.hint_from_above
        Hint.POINT_LOWER -> R.string.hint_point_lower
        Hint.POINT_HIGHER -> R.string.hint_point_higher
        Hint.FIND_SUBJECT -> R.string.hint_find_subject
        Hint.GOOD -> R.string.hint_good
    }

@Composable
private fun Guides(ui: CameraUi) {
    val accent = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize()) {
        if (ui.mode.isScan) {
            val points = ui.page?.corners?.map { Offset(it.x * size.width, it.y * size.height) } ?: return@Canvas
            val outline = Path().apply { moveTo(points[0].x, points[0].y); points.drop(1).forEach { lineTo(it.x, it.y) }; close() }
            drawPath(outline, accent.copy(alpha = 0.18f))
            drawPath(outline, accent, style = Stroke(3.dp.toPx()))
            return@Canvas
        }
        // What the chosen shape leaves out. The preview is always 4:3, upright.
        val kept = minOf(size.width, size.height / ui.settings.shape.ratio)
        val keptHeight = minOf(size.height, size.width * ui.settings.shape.ratio)
        val inside = androidx.compose.ui.geometry.Rect(Offset((size.width - kept) / 2, (size.height - keptHeight) / 2), Size(kept, keptHeight))
        if (inside.width < size.width - 1) for (x in listOf(0f, inside.right)) drawRect(Shade, Offset(x, 0f), Size(inside.left, size.height))
        if (inside.height < size.height - 1) for (y in listOf(0f, inside.bottom)) drawRect(Shade, Offset(0f, y), Size(size.width, inside.top))

        if (ui.skill != null) skillGuide(ui.skill.way.guide, inside)
        else if (ui.settings.grid) for (i in 1..2) {
            val x = inside.left + inside.width * i / 3
            val y = inside.top + inside.height * i / 3
            drawLine(Color(0x59FFFFFF), Offset(x, inside.top), Offset(x, inside.bottom), 1.dp.toPx())
            drawLine(Color(0x59FFFFFF), Offset(inside.left, y), Offset(inside.right, y), 1.dp.toPx())
        }
        ui.histogram?.let { bars ->
            val w = 92.dp.toPx()
            val h = 44.dp.toPx()
            val at = Offset(10.dp.toPx(), 10.dp.toPx())
            drawRoundRect(Shade, at, Size(w, h), androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()))
            bars.forEachIndexed { i, v -> drawRect(Color.White, Offset(at.x + w * i / bars.size, at.y + h * (1 - v)), Size(w / bars.size, h * v)) }
        }
        ui.focusSpot?.let { spot ->
            val at = Offset(spot.x * size.width, spot.y * size.height)
            val half = 32.dp.toPx()
            // The dark line below keeps the mark visible on bright and orange things.
            for ((color, width) in listOf(Color(0x99000000) to 4.dp, accent to 2.dp)) for (sx in listOf(-1, 1)) for (sy in listOf(-1, 1)) {
                val corner = at + Offset(sx * half, sy * half)
                drawLine(color, corner, corner - Offset(sx * half * .5f, 0f), width.toPx(), StrokeCap.Square)
                drawLine(color, corner, corner - Offset(0f, sy * half * .5f), width.toPx(), StrokeCap.Square)
            }
            // The sun next to it moves with the finger and shows the brightness.
            if (!ui.mode.isScan) {
                val side = if (at.x + half * 2 < size.width) 1 else -1
                val x = at.x + side * (half + 20.dp.toPx())
                val y = at.y - ui.quickEv.coerceIn(-3f, 3f) / 3 * half * 1.4f
                drawCircle(Color(0x99000000), 13.dp.toPx(), Offset(x, y))
                drawLine(accent.copy(alpha = .5f), Offset(x, at.y - half * 1.5f), Offset(x, at.y + half * 1.5f), 1.dp.toPx())
                drawCircle(accent, 5.dp.toPx(), Offset(x, y))
                for (i in 0 until 8) {
                    val r = Math.toRadians(i * 45.0)
                    val d = Offset(cos(r).toFloat(), sin(r).toFloat())
                    drawLine(accent, Offset(x, y) + d * 7.dp.toPx(), Offset(x, y) + d * 10.dp.toPx(), 1.5f.dp.toPx())
                }
            }
        }
        if (!ui.settings.coach) return@Canvas
        // Horizon: turns against the phone, so it stays level with the world.
        ui.tilt?.let { tilt ->
            val level = abs(tilt) < 1.5f
            val angle = Math.toRadians(if (level) 0.0 else -tilt.toDouble())
            val reach = Offset(cos(angle).toFloat(), sin(angle).toFloat()) * 44.dp.toPx()
            drawLine(if (level) Confirm else Color.White, center - reach, center + reach, 2.5.dp.toPx(), StrokeCap.Round)
        }
        ui.lesson?.frame?.let { goalFrame(it, ui.hint == Hint.GOOD, accent) }
        ui.subject?.let { box ->
            val color = if (ui.hint == Hint.GOOD) Confirm else Color.White
            val l = box.left * size.width; val r = box.right * size.width
            val t = box.top * size.height; val b = box.bottom * size.height
            val arm = minOf(22.dp.toPx(), (r - l) / 3, (b - t) / 3)
            for ((x, dx) in listOf(l to arm, r to -arm)) for ((y, dy) in listOf(t to arm, b to -arm)) {
                drawLine(color, Offset(x, y), Offset(x + dx, y), 3.dp.toPx(), StrokeCap.Round)
                drawLine(color, Offset(x, y), Offset(x, y + dy), 3.dp.toPx(), StrokeCap.Round)
            }
            // Bring the dot into the ring.
            ui.target?.let { goal ->
                val from = Offset(box.centerX * size.width, box.centerY * size.height)
                val to = Offset(goal.centerX * size.width, goal.centerY * size.height)
                drawLine(accent.copy(alpha = .6f), from, to, 2.dp.toPx())
                drawCircle(Color.White, 6.dp.toPx(), from)
                drawCircle(accent, 18.dp.toPx(), to, style = Stroke(3.dp.toPx()))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreSheet(settings: Settings, onChange: (Settings) -> Unit, onClose: () -> Unit) = ModalBottomSheet(onClose) { MoreSettings(settings, onChange) }

@Composable
fun MoreSettings(s: Settings, onChange: (Settings) -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp, 0.dp, 24.dp, 24.dp)) {
        Toggle(R.string.set_sharpen, R.string.set_sharpen_why, s.autoSharpen) { onChange(s.copy(autoSharpen = it)) }
        Toggle(R.string.set_coach, R.string.set_coach_why, s.coach) { onChange(s.copy(coach = it)) }
        Toggle(R.string.set_grid, null, s.grid) { onChange(s.copy(grid = it)) }
        Toggle(R.string.set_histogram, R.string.set_histogram_why, s.histogram) { onChange(s.copy(histogram = it)) }
        Toggle(R.string.set_peaks, R.string.set_peaks_why, s.peaks) { onChange(s.copy(peaks = it)) }
        Toggle(R.string.set_frame, R.string.set_frame_why, s.frame) { onChange(s.copy(frame = it)) }
        Toggle(R.string.set_stamp, R.string.set_stamp_why, s.stamp) { onChange(s.copy(stamp = it)) }
        OutlinedTextField(
            s.frameName, { onChange(s.copy(frameName = it.take(40))) }, Modifier.fillMaxWidth().padding(top = 12.dp),
            label = { Text(stringResource(R.string.set_frame_name)) }, singleLine = true,
        )
    }
}

@Composable
private fun Toggle(@StringRes title: Int, @StringRes why: Int?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(title))
            if (why != null) Text(stringResource(why), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Switch(on, onChange)
    }
}
