package com.trunks.cameraai

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trunks.cameraai.imaging.Bokeh
import com.trunks.cameraai.imaging.Coaching
import com.trunks.cameraai.imaging.ColorAdvice
import com.trunks.cameraai.imaging.Direction
import com.trunks.cameraai.imaging.Hint
import com.trunks.cameraai.imaging.Idea
import com.trunks.cameraai.imaging.IdeaCoach
import com.trunks.cameraai.imaging.Lesson
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.Place
import com.trunks.cameraai.imaging.Quad
import com.trunks.cameraai.imaging.Say
import com.trunks.cameraai.imaging.SceneTag
import com.trunks.cameraai.imaging.ShotPlan
import com.trunks.cameraai.imaging.SkillId
import com.trunks.cameraai.imaging.Stage
import com.trunks.cameraai.imaging.Vantage
import com.trunks.cameraai.imaging.ZoomScale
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
    val tilt: Float? = null,
    val page: Quad? = null,
    val suggested: Look? = null,
    val thumbs: Map<Look, Bitmap> = emptyMap(),
    /** The assistant's proposals for the picture on screen. */
    val color: ColorAdvice? = null,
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
    val zoom: ZoomScale? = null,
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
    /** The way to a better framing. */
    val direction: Direction? = null,
    /** A height or slant that would suit the subject better. */
    val tip: Hint? = null,
    val suggestedSkill: SkillId? = null,
    val suggestedAngle: Int = 0,
    /** How the assistant is going to take the photo. */
    val plan: ShotPlan = ShotPlan.ONE,
    /** What the camera is looking at, and the text of a QR code in the picture. */
    val scene: SceneTag? = null,
    val code: String? = null,
    /** Where the photo is taken, as recognised or as the user said. */
    val place: Place? = null,
    /** What the user said it is, or null to leave it to the app. */
    val saidPlace: Place? = null,
    val people: Int = 0,
    val front: Boolean = false,
    /** Clockwise quarter turns of the phone. */
    val turns: Int = 0,
    /** Somebody in each of the poses. */
    val pictures: Map<String, Bitmap> = emptyMap(),
    /** Pictures of better framings, in the order of the direction's options. */
    val frames: List<FramePick> = emptyList(),
    /** The pose to copy in the AI mode. */
    val idea: IdeaCoach? = null,
    /** Whether the app chose that pose, and the poses in the order in which they suit. */
    val offered: Boolean = false,
    val order: List<Idea> = emptyList(),
    val coaching: Coaching? = null,
    val task: String? = null,
    val message: String? = null,
)

class CameraActions(
    val shoot: () -> Unit = {}, val mode: (CameraMode) -> Unit = {}, val flip: () -> Unit = {}, val flash: () -> Unit = {},
    val timer: () -> Unit = {}, val settings: (Settings) -> Unit = {}, val pick: () -> Unit = {}, val openLast: () -> Unit = {},
    val openPages: () -> Unit = {}, val focal: (Int) -> Unit = {}, val zoom: (Float, Boolean) -> Unit = { _, _ -> }, val manual: (Manual) -> Unit = {},
    val takeColor: (ColorAdvice?) -> Unit = {}, val skill: (SkillId, Int) -> Unit = { _, _ -> }, val endSkill: () -> Unit = {}, val resetEv: () -> Unit = {},
    val idea: (Idea?) -> Unit = {}, val flipPose: () -> Unit = {}, val nextPose: () -> Unit = {}, val frame: (Int?) -> Unit = {}, val tab: (AiTab) -> Unit = {}, val place: (Place?) -> Unit = {},
    val reach: () -> Unit = {}, val openCode: (String) -> Unit = {}, val copy: (String) -> Unit = {},
)

enum class Dial(@param:StringRes val label: Int) { SHUTTER(R.string.dial_shutter), ISO(R.string.dial_iso), EV(R.string.dial_ev), FOCUS(R.string.dial_focus), BALANCE(R.string.dial_balance), LOOK(R.string.dial_look) }

private val TOP = 52.dp
private val PANEL = 108.dp
private val DIAL = 140.dp

@Composable
fun CameraContent(ui: CameraUi, actions: CameraActions, startDial: Dial? = null, startFn: Boolean = false, startZoom: Boolean = false, startTab: AiTab = AiTab.POSES, preview: @Composable BoxScope.() -> Unit) {
    var picked by remember { mutableStateOf(startDial) }
    var more by remember { mutableStateOf(false) }
    var frame by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(startFn) }
    var shapes by remember { mutableStateOf(false) }
    var modes by remember { mutableStateOf(false) }
    /** Whether the viewfinder shows its readings, or only the picture. */
    var info by remember { mutableStateOf(true) }
    /** The tip stays for a while after an angle is chosen, then only until the picture is right. */
    var fresh by remember(ui.skill?.way) { mutableStateOf(true) }
    LaunchedEffect(ui.skill?.way, ui.idea?.idea) { fresh = true; delay(7000); fresh = false }
    var tab by remember { mutableStateOf(startTab) }
    // The pose steps aside while the framings are looked at, and is back with its own tab.
    @Suppress("NAME_SHADOWING") val ui = if (tab == AiTab.ANGLES && ui.mode == CameraMode.AI && ui.direction != null) ui.copy(idea = null) else ui
    // Poses for people, framings for everything else; but whoever is choosing colours goes on doing so.
    val posing = ui.offered && ui.idea != null
    val framed = ui.idea == null && ui.frames.isNotEmpty()
    LaunchedEffect(posing, framed) { if (tab != AiTab.COLORS) { if (posing) tab = AiTab.POSES else if (framed) tab = AiTab.ANGLES } }
    LaunchedEffect(tab) { actions.tab(tab) }
    var options by remember { mutableStateOf(false) }
    var skills by remember { mutableStateOf(false) }
    /** The text of the code whose window is open. */
    var code by remember { mutableStateOf<String?>(null) }
    /** The zoom ring is in use, so the notes above it step aside. */
    var zooming by remember { mutableStateOf(startZoom) }
    var strengthOpen by remember { mutableStateOf(false) }
    val pro = ui.mode == CameraMode.MANUAL
    val dial = picked?.takeIf { it != Dial.EV || ui.manual.program != Program.MANUAL } ?: ui.manual.program.dial
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        val top = insets.calculateTopPadding() + TOP
        val screen = maxHeight / maxWidth
        val ratio = ui.settings.shape.on(screen)
        // Long shapes take the whole width and reach below the controls, which then turn to glass.
        val glass = !ui.mode.isScan && ratio > 1.7f && maxWidth * ratio <= maxHeight + 1.dp
        val free = maxHeight - top - insets.calculateBottomPadding() - PANEL - DIAL
        // Size of the whole 3:4 picture. Of a long shape the sides hang over the edge of the screen, as they will be cut off.
        val tall = if (glass) maxWidth * ratio else minOf(free, maxWidth * 4 / 3)
        val shown = minOf(maxWidth, tall * 3 / 4)
        val y = if (!glass || top + tall <= maxHeight) top else maxHeight - tall
        Box(Modifier.align(Alignment.TopCenter).offset(y = y).requiredSize(tall * 3 / 4, tall).clip(if (glass) RectangleShape else RoundedCornerShape(12.dp)).background(Color.Black)) {
            preview()
            ui.peaks?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (info || glass) Guides(if (info) ui else CameraUi(settings = ui.settings.copy(grid = false)), ratio)
            Blink(ui.busy)
        }
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.background(if (glass) Shade else Color.Transparent).padding(top = insets.calculateTopPadding())) {
                if (pro) Compact { ProTopBar(ui, actions, menu, { menu = !menu; shapes = false }) { picked = it; menu = false } }
                else TopTiles(ui, actions, menu, shapes, { shapes = !shapes; menu = false }) { menu = !menu; shapes = false }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.TopCenter) {
                Box(if (glass) Modifier.fillMaxSize() else Modifier.size(shown, tall)) {
                    // A tap beside an open panel closes it.
                    if (menu || shapes) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { menu = false; shapes = false } })
                    Column(Modifier.align(Alignment.TopCenter).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (shapes) ShapePanel(ui, screen) { actions.settings(ui.settings.copy(shape = it)); shapes = false } else {
                            Notices(ui, hints = info && !pro, actions)
                            if (info && ui.lesson != null && ui.settings.coach && ui.burst == 0 && ui.direction?.target == null && ui.hint != Hint.GOOD) CheckRow(ui.lesson)
                        }
                    }
                    Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                        Column(Modifier.padding(10.dp, 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                            if (menu) MenuPanel(ui, actions, info, { info = !info }, { shapes = true; menu = false }, { menu = false; frame = true }) { menu = false; more = true }
                            else {
                                Status(ui)
                                if (pro && dial == Dial.LOOK) LookPanel(ui, actions)
                                else if (pro && dial == Dial.BALANCE && ui.abilities.kelvins.isNotEmpty() && ui.abilities.balances.size > 1) LightPanel(ui, actions)
                                else if (pro && info && ui.manual.program == Program.MANUAL && ui.meter != null) ExposureMeter(ui.meter)
                                if ((ui.mode.hasLooks || ui.skill != null) && strengthOpen && ui.settings.look != Look.NONE) {
                                    StrengthRow(ui.settings.strength, Modifier.fillMaxWidth().background(Shade, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp)) { actions.settings(ui.settings.copy(strength = it)) }
                                }
                                if (!zooming) {
                                    if (ui.skill != null && info && (fresh || ui.hint != Hint.GOOD)) SkillTip(ui.skill.way)
                                    if (ui.idea != null && info) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                                        ui.pictures[ui.idea.idea.pose]?.let { PosePicture(it, if (shown < 300.dp) Modifier.size(62.dp, 84.dp) else Modifier.size(78.dp, 106.dp), ui.idea.flipped) } ?: Spacer(Modifier)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { FlipPose(actions.flipPose); NextPose(actions.nextPose) }
                                    }
                                    if (ui.idea != null && info && (fresh || ui.coaching?.say == Say.COPY_POSE)) PoseTip(ui.idea.idea, ui.place, ui.offered)
                                    // Views have nobody to pose, so it is the camera that needs a good place.
                                    if (ui.mode == CameraMode.AI && ui.skill == null && ui.idea == null && ui.people == 0 && ui.place != null && !ui.front && tab != AiTab.COLORS && info && ui.settings.coach && ui.settings.aiAngles) {
                                        val views = remember(ui.place) { Vantage.of(ui.place) }
                                        var at by remember(ui.place) { mutableIntStateOf(0) }
                                        views.getOrNull(at)?.let { ViewTip(it, ui.place, ui.mm, ui.stops, actions.focal, if (views.size > 1) ({ at = (at + 1) % views.size }) else null) }
                                    }
                                    if (ui.mode == CameraMode.LONG) TrailsSwitch(ui.settings, actions.settings)
                                    // One more idea, but not while the user is busy with the first.
                                    if (ui.skill == null && info && ui.settings.coach && !pro && !ui.mode.isScan && ui.direction?.stage != Stage.GUIDING) {
                                        if (ui.mode != CameraMode.AI) ui.tip?.let { AngleTip(it) }
                                    }
                                    if (info && !pro && !ui.mode.isScan && ui.burst == 0 && ui.countdown == 0) {
                                        if (ui.code != null && ui.settings.codes) CodeChip(ui.code) { code = ui.code }
                                        else if (ui.scene != null && ui.settings.scenes && ui.mode == CameraMode.PHOTO && ui.skill == null && ui.direction?.stage != Stage.GUIDING) SceneChip(ui.scene, actions)
                                    }
                                    if (!pro && !ui.mode.isScan && ui.focusSpot == null && abs(ui.quickEv) > .05f) EvReset(ui.quickEv, actions.resetEv)
                                }
                                if (!ui.mode.isScan && ui.zoom != null && ui.mm > 0) Compact { ZoomBar(ui.zoom, ui.mm, zooming, { zooming = it }, actions.zoom) }
                            }
                        }
                        if (info && pro) ViewfinderLine(ui)
                    }
                    if (ui.countdown > 0) Text("${ui.countdown}", Modifier.align(Alignment.Center), Color.White, fontSize = 96.sp, fontWeight = FontWeight.Light)
                }
            }
            Column(Modifier.background(if (glass) Brush.verticalGradient(listOf(Color(0x73000000), Color(0xE0000000))) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))).padding(bottom = insets.calculateBottomPadding())) {
                // The same height in every mode, so that nothing jumps when the dial is turned.
                Box(Modifier.fillMaxWidth().height(PANEL), Alignment.Center) {
                    if (ui.skill != null) SkillPanel(ui.skill, ui, actions) { strengthOpen = !strengthOpen } else when (ui.mode) {
                        CameraMode.AI -> AiPanel(ui, actions, tab, { tab = it }) { options = true }
                        CameraMode.PHOTO, CameraMode.NIGHT, CameraMode.HDR, CameraMode.ACTION, CameraMode.LONG -> LookStrip(ui.thumbs, ui.settings.look, ui.suggested, strength = ui.settings.strength) {
                            // A second tap on the chosen look opens its strength.
                            if (it == ui.settings.look) strengthOpen = !strengthOpen else actions.settings(ui.settings.copy(look = it))
                        }
                        CameraMode.PORTRAIT -> PortraitRow(ui.settings, actions.settings)
                        CameraMode.MANUAL -> Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            DialRow(ui, dial) { picked = it; menu = false }
                            Compact { CommandWheel(dial, ui, actions) }
                        }
                        CameraMode.DOCUMENT -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(stringResource(R.string.auto_scan))
                            Switch(ui.settings.autoScan, { actions.settings(ui.settings.copy(autoScan = it)) })
                        }
                        CameraMode.CARD -> Text(stringResource(if (ui.cardSide == 0) R.string.card_front else R.string.card_back), color = MaterialTheme.colorScheme.primary)
                    }
                }
                ModeDial(ui.mode, actions.mode, onAll = { modes = true }) {
                    Box(Modifier.size(58.dp, 56.dp), Alignment.Center) {
                        if (ui.mode.isScan) { if (ui.pageCount > 0) PagesKey(ui.pageCount, actions.openPages) }
                        else if (ui.lastShot != null) LastShotButton(ui.lastShot, actions.openLast)
                        else RoundKey(R.drawable.ic_photos, stringResource(R.string.library_title), actions.openLast)
                    }
                    if (pro) BodyKey("AEL", stringResource(R.string.key_lock), ui.manual.locked, ui.manual.program != Program.MANUAL) { actions.manual(ui.manual.copy(locked = !ui.manual.locked)) }
                    else if (ui.mode.isScan) Spacer(Modifier.size(60.dp))
                    else IconKey(R.drawable.ic_skill, stringResource(R.string.skills), ui.skill != null) { skills = true }
                    ShutterButton(ui.busy, actions.shoot)
                    if (pro) BodyKey(if (ui.manual.focus == null) "AF" else "MF", stringResource(if (ui.manual.focus == null) R.string.key_af else R.string.key_mf), ui.manual.focus != null, ui.abilities.focus) {
                        actions.manual(ui.manual.copy(focus = if (ui.manual.focus == null) 0f else null))
                        picked = if (ui.manual.focus == null) Dial.FOCUS else null
                        menu = false
                    } else IconKey(R.drawable.ic_modes, stringResource(R.string.modes), false) { modes = true }
                    Box(Modifier.size(58.dp, 56.dp), Alignment.Center) {
                        RoundKey(R.drawable.ic_flip, stringResource(R.string.switch_camera), actions.flip)
                    }
                }
            }
        }
    }
    if (skills) SkillSheet(ui, { actions.skill(it, 0); skills = false }, { actions.endSkill(); skills = false }) { skills = false }
    if (modes) ModeSheet(ui.mode, { actions.mode(it); modes = false }) { modes = false }
    if (options) AiSheet(ui.settings, ui.saidPlace, actions.place, actions.settings) { options = false }
    code?.let { text -> CodeDialog(text, { code = null; actions.openCode(text) }, { code = null; actions.copy(text) }) { code = null } }
    if (more) MoreSheet(ui.settings, actions.settings, { more = false; frame = true }) { more = false }
    if (frame) FrameSheet(ui.settings, ui.mm.takeIf { it > 0 }?.roundToInt(), actions.settings) { frame = false }
}

/** The picture goes dark for an instant when a photo is taken. */
@Composable
private fun BoxScope.Blink(busy: Boolean) {
    val dark = remember { Animatable(0f) }
    LaunchedEffect(busy) { if (busy) { dark.snapTo(.7f); dark.animateTo(0f, tween(220)) } }
    if (dark.value > 0) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = dark.value)))
}

@Composable
private fun EvReset(ev: Float, onReset: () -> Unit) = Text(
    stringResource(R.string.ev_reset, evLabel(ev)), Modifier.clip(CircleShape).background(Shade).clickable(role = Role.Button, onClick = onReset).padding(16.dp, 9.dp),
    MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
)

@Composable
private fun PagesKey(count: Int, onClick: () -> Unit) = Column(
    Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary).clickable(role = Role.Button, onClick = onClick), Arrangement.Center, Alignment.CenterHorizontally,
) {
    Text("$count", color = MaterialTheme.colorScheme.onPrimary, fontSize = 18.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
    Text(stringResource(R.string.pages), color = MaterialTheme.colorScheme.onPrimary, fontSize = 12.sp, lineHeight = 15.sp)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeSheet(mode: CameraMode, onPick: (CameraMode) -> Unit, onClose: () -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { ModeList(mode, onPick) }

/** In the order people look for them, which is not that of the dial. */
private val MODE_LIST = listOf(CameraMode.AI, CameraMode.PHOTO, CameraMode.PORTRAIT, CameraMode.NIGHT, CameraMode.HDR, CameraMode.ACTION, CameraMode.LONG, CameraMode.MANUAL, CameraMode.DOCUMENT, CameraMode.CARD)

@Composable
fun ModeList(mode: CameraMode, onPick: (CameraMode) -> Unit) = Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 24.dp), Arrangement.spacedBy(8.dp)) {
    Text(stringResource(R.string.modes_title), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
    MODE_LIST.chunked(2).forEach { pair ->
        Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
            pair.forEach { m ->
                val on = m == mode
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(LARGE).background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                        .selectable(on, role = Role.RadioButton) { onPick(m) }.padding(16.dp, 14.dp),
                    Arrangement.spacedBy(4.dp),
                ) {
                    val tone = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(m.icon), null, Modifier.size(24.dp), tone)
                        Text(stringResource(m.label), color = tone, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    Text(stringResource(m.about), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
                }
            }
        }
    }
}

private val CameraMode.icon: Int
    @DrawableRes get() = when (this) {
        CameraMode.AI -> R.drawable.ic_ai
        CameraMode.PHOTO -> R.drawable.ic_camera
        CameraMode.PORTRAIT -> R.drawable.ic_portrait
        CameraMode.NIGHT -> R.drawable.ic_night
        CameraMode.HDR -> R.drawable.ic_hdr
        CameraMode.ACTION -> R.drawable.ic_action
        CameraMode.LONG -> R.drawable.ic_long
        CameraMode.MANUAL -> R.drawable.ic_manual
        CameraMode.DOCUMENT -> R.drawable.ic_document
        CameraMode.CARD -> R.drawable.ic_card
    }

private val CameraMode.about: Int
    @StringRes get() = when (this) {
        CameraMode.AI -> R.string.about_ai
        CameraMode.PHOTO -> R.string.about_photo
        CameraMode.PORTRAIT -> R.string.about_portrait
        CameraMode.NIGHT -> R.string.about_night
        CameraMode.HDR -> R.string.about_hdr
        CameraMode.ACTION -> R.string.about_action
        CameraMode.LONG -> R.string.about_long
        CameraMode.MANUAL -> R.string.about_manual
        CameraMode.DOCUMENT -> R.string.about_document
        CameraMode.CARD -> R.string.about_card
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
private fun Chip(text: String, back: Color, front: Color, modifier: Modifier = Modifier) = Text(
    text, modifier.background(back, RoundedCornerShape(20.dp)).padding(16.dp, 8.dp), front, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, fontSize = 15.sp, lineHeight = 19.sp,
)

/** How to hold the camera. */
@Composable
private fun Notices(ui: CameraUi, hints: Boolean, actions: CameraActions) {
    val coaching = ui.coaching?.takeIf { ui.idea != null }
    val good = ui.burst == 0 && if (ui.mode.isScan) ui.page != null else if (ui.idea != null) coaching?.say == Say.READY else ui.hint == Hint.GOOD
    // Praise is short; after that the green marks say enough and the picture stays free.
    var praise by remember(good, ui.idea) { mutableStateOf(true) }
    LaunchedEffect(good, ui.idea) { if (good) { delay(2500); praise = false } }
    val idle = ui.mode == CameraMode.AI && ui.idea == null && ui.skill == null && ui.direction?.target == null
    var inviting by remember(idle) { mutableStateOf(true) }
    LaunchedEffect(idle) { if (idle) { delay(6000); inviting = false } }
    val way = ui.direction?.takeIf { it.target != null }
    val hint = when {
        ui.burst > 0 -> stringResource(if (ui.mode == CameraMode.ACTION) R.string.action_running else R.string.night_hold, ui.burst, ui.burstOf)
        ui.mode.isScan -> stringResource(if (ui.page == null) R.string.hint_find_page else if (ui.mode == CameraMode.DOCUMENT && ui.settings.autoScan) R.string.hint_hold_page else R.string.hint_page_found)
        !hints || !ui.settings.coach || ui.hint == null || good && !praise -> null
        ui.idea != null && ui.hint != Hint.TOO_BRIGHT -> coaching?.let { words(it, ui.idea.idea, ui.stops) }
        // Without anything to lead to there is nothing to say for long.
        ui.hint == Hint.SEARCHING && idle -> if (!inviting || ui.direction == null) null else stringResource(if (ui.frames.isEmpty()) R.string.hint_searching else R.string.pick_frame)
        good && ui.direction != null -> stringResource(if (ui.direction.arrived) R.string.frame_reached else R.string.frame_fine)
        ui.hint == Hint.SEARCHING && ui.mode != CameraMode.AI -> null
        good && ui.lesson != null -> stringResource(R.string.skill_good)
        way != null && ui.hint == Hint.MOVE_CLOSER -> stringResource(R.string.reach_closer, way.zoom)
        way != null && ui.hint == Hint.MOVE_BACK -> stringResource(R.string.reach_back)
        // The arrow says where to; the words say how.
        way != null && !way.centred && ui.hint != Hint.TOO_BRIGHT && ui.hint != Hint.TOO_DARK -> stringResource(R.string.follow_dot)
        else -> stringResource(ui.hint.label)
    }
    if (hint != null) Row(
        Modifier.padding(bottom = 6.dp).clip(CircleShape).background(if (good) Confirm else Shade)
            .then(
                if (way?.centred == true) Modifier.clickable(role = Role.Button, onClick = actions.reach)
                else if (coaching?.say == Say.USE_LENS) Modifier.clickable(role = Role.Button) { actions.focal(lens(coaching.amount, ui.stops)) } else Modifier,
            ).padding(16.dp, 8.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        if (way != null && !way.centred && ui.burst == 0) Arrow(way.target!!)
        Text(hint, color = if (good) Color.Black else Color.White, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, fontSize = 15.sp, lineHeight = 19.sp)
    }
    if (ui.focusSpot != null && ui.quickEv == 0f && !ui.mode.isScan) Chip(stringResource(R.string.slide_ev), Shade, Color.White)
}

/** Points the way the camera has to turn. */
@Composable
private fun Arrow(to: com.trunks.cameraai.imaging.Box) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(18.dp)) {
        // The frame is taller than wide, and the arrow should point where the finger would.
        val degrees = Math.toDegrees(kotlin.math.atan2((to.centerY - .5) * 4 / 3, to.centerX - .5)).toFloat()
        rotate(degrees) {
            val tip = Offset(size.width - 1.dp.toPx(), center.y)
            val line = 2.5.dp.toPx()
            drawLine(color, Offset(1.dp.toPx(), center.y), tip, line, StrokeCap.Round)
            for (side in listOf(-1, 1)) drawLine(color, tip, tip + Offset(-6.dp.toPx(), side * 6.dp.toPx()), line, StrokeCap.Round)
        }
    }
}

@Composable
private fun AngleTip(tip: Hint) = Chip(stringResource(R.string.also_try, stringResource(tip.label).replaceFirstChar { it.lowercase() }), Shade, MaterialTheme.colorScheme.primary)

/** What the app is doing or has done, one thing at a time and low in the picture, away from faces. */
@Composable
private fun Status(ui: CameraUi) {
    val later = !canPreviewLooks && !ui.mode.isScan && (ui.settings.look != Look.NONE || ui.mode == CameraMode.AI && (ui.settings.aiAuto || ui.taken != null))
    val text = ui.message ?: ui.task ?: ui.lastShot?.progress?.let { stringResource(R.string.sharpening, (it * 100).toInt()) } ?: if (later) stringResource(R.string.look_later) else return
    Chip(text, Color(0xE60B0B0C), Color.White)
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
        Hint.SEARCHING -> R.string.hint_searching
        Hint.NOTHING_HERE -> R.string.hint_nothing
        Hint.GOOD -> R.string.hint_good
    }

@Composable
private fun Guides(ui: CameraUi, ratio: Float) {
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
        val kept = minOf(size.width, size.height / ratio)
        val keptHeight = minOf(size.height, size.width * ratio)
        val inside = androidx.compose.ui.geometry.Rect(Offset((size.width - kept) / 2, (size.height - keptHeight) / 2), Size(kept, keptHeight))
        if (inside.width < size.width - 1) for (x in listOf(0f, inside.right)) drawRect(Shade, Offset(x, 0f), Size(inside.left, size.height))
        if (inside.height < size.height - 1) for (y in listOf(0f, inside.bottom)) drawRect(Shade, Offset(0f, y), Size(size.width, inside.top))

        val way = ui.skill?.way
        if (way != null) skillGuide(way.guide, inside)
        else if (ui.settings.grid) for (i in 1..2) {
            val x = inside.left + inside.width * i / 3
            val y = inside.top + inside.height * i / 3
            drawLine(Color(0x59FFFFFF), Offset(x, inside.top), Offset(x, inside.bottom), 1.dp.toPx())
            drawLine(Color(0x59FFFFFF), Offset(inside.left, y), Offset(inside.right, y), 1.dp.toPx())
        }
        ui.histogram?.let { bars ->
            val w = 92.dp.toPx()
            val h = 44.dp.toPx()
            val at = inside.topLeft + Offset(10.dp.toPx(), 10.dp.toPx())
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
        val good = ui.hint == Hint.GOOD
        ui.direction?.target?.let { return@Canvas wayTo(it, inside, ui.direction.centred, accent) }
        // Horizon: turns against the phone, so it stays level with the world. Only shown while it is needed.
        ui.tilt?.let { tilt ->
            if (abs(tilt) !in 1.5f..25f) return@let
            val angle = Math.toRadians(-tilt.toDouble())
            val reach = Offset(cos(angle).toFloat(), sin(angle).toFloat()) * 44.dp.toPx()
            for ((color, width) in listOf(Color(0x80000000) to 5.dp, Color.White to 2.5.dp)) drawLine(color, center - reach, center + reach, width.toPx(), StrokeCap.Round)
        }
        if (ui.idea != null) {
            val ready = ui.coaching?.say == Say.READY
            pose(ui.idea.shape, inside, if (ready) Confirm else Color.White, 2.dp.toPx(), ui.idea.flipped, ui.turns, accent)
            if (ready) corners(inside.deflate(9.dp.toPx()), Confirm, 26.dp.toPx())
            return@Canvas
        }
        ui.lesson?.frame?.let { frame ->
            goalFrame(frame, good, accent)
            ui.subject?.let { corners(rect(it), if (good) Confirm else Color.White, 22.dp.toPx()) }
        }
        if (good && ui.lesson?.frame == null) corners(inside.deflate(9.dp.toPx()), Confirm, 26.dp.toPx())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreSheet(settings: Settings, onChange: (Settings) -> Unit, onFrame: () -> Unit, onClose: () -> Unit) = ModalBottomSheet(onClose) { MoreSettings(settings, onFrame, onChange) }

@Composable
fun MoreSettings(s: Settings, onFrame: () -> Unit, onChange: (Settings) -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 24.dp)) {
        Text(stringResource(R.string.menu), style = MaterialTheme.typography.titleLarge)
        Heading(R.string.set_group_view)
        Group {
            Toggle(R.string.set_coach, R.string.set_coach_why, s.coach) { onChange(s.copy(coach = it)) }
            Toggle(R.string.set_scenes, R.string.set_scenes_why, s.scenes) { onChange(s.copy(scenes = it)) }
            Toggle(R.string.set_codes, R.string.set_codes_why, s.codes) { onChange(s.copy(codes = it)) }
            Toggle(R.string.set_grid, null, s.grid) { onChange(s.copy(grid = it)) }
            Toggle(R.string.set_histogram, R.string.set_histogram_why, s.histogram) { onChange(s.copy(histogram = it)) }
            Toggle(R.string.set_peaks, R.string.set_peaks_why, s.peaks) { onChange(s.copy(peaks = it)) }
        }
        Heading(R.string.set_group_photo)
        Group {
            Toggle(R.string.set_sharpen, R.string.set_sharpen_why, s.autoSharpen) { onChange(s.copy(autoSharpen = it)) }
            Toggle(R.string.set_stamp, R.string.set_stamp_why, s.stamp) { onChange(s.copy(stamp = it)) }
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onFrame).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(stringResource(R.string.frame_edit), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.set_frame_why), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                Icon(painterResource(R.drawable.ic_next), null, Modifier.size(24.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun Toggle(@StringRes title: Int, @StringRes why: Int?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(title))
            if (why != null) Text(stringResource(why), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Switch(on, onChange)
    }
}
