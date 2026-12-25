package com.trunks.cameraai

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trunks.cameraai.imaging.Better
import com.trunks.cameraai.imaging.Coaching
import com.trunks.cameraai.imaging.ColorAdvice
import com.trunks.cameraai.imaging.Eye
import com.trunks.cameraai.imaging.Idea
import com.trunks.cameraai.imaging.Ideas
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.Place
import com.trunks.cameraai.imaging.PoseShape
import com.trunks.cameraai.imaging.Say
import com.trunks.cameraai.imaging.Spot
import com.trunks.cameraai.imaging.Stage
import com.trunks.cameraai.imaging.Vantage
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

enum class AiTab(@param:StringRes val label: Int, @param:StringRes val switch: Int) { POSES(R.string.tab_poses, R.string.ai_poses), ANGLES(R.string.tab_angles, R.string.ai_angles), COLORS(R.string.tab_colors, 0) }

/** Name of each drawing, and what to tell the person in the picture. */
private val IDEA_TEXTS = mapOf(
    "wall" to (R.string.idea_wall to R.string.idea_wall_how),
    "lean" to (R.string.idea_lean to R.string.idea_lean_how),
    "steps" to (R.string.idea_steps to R.string.idea_steps_how),
    "side" to (R.string.idea_side to R.string.idea_side_how),
    "walk" to (R.string.idea_walk to R.string.idea_walk_how),
    "pocket" to (R.string.idea_pocket to R.string.idea_pocket_how),
    "open" to (R.string.idea_open to R.string.idea_open_how),
    "hat" to (R.string.idea_hat to R.string.idea_hat_how),
    "reach" to (R.string.idea_reach to R.string.idea_reach_how),
    "back" to (R.string.idea_back to R.string.idea_back_how),
    "dock" to (R.string.idea_dock to R.string.idea_dock_how),
    "chin" to (R.string.idea_chin to R.string.idea_chin_how),
    "table" to (R.string.idea_table to R.string.idea_table_how),
    "window" to (R.string.idea_window to R.string.idea_window_how),
    "flower" to (R.string.idea_flower to R.string.idea_flower_how),
    "ground" to (R.string.idea_ground to R.string.idea_ground_how),
    "knees" to (R.string.idea_knees to R.string.idea_knees_how),
    "rail" to (R.string.idea_rail to R.string.idea_rail_how),
    "bench" to (R.string.idea_bench to R.string.idea_bench_how),
    "crouch" to (R.string.idea_crouch to R.string.idea_crouch_how),
    "hair" to (R.string.idea_hair to R.string.idea_hair_how),
    "cross" to (R.string.idea_cross to R.string.idea_cross_how),
    "arms" to (R.string.idea_arms to R.string.idea_arms_how),
    "jaw" to (R.string.idea_jaw to R.string.idea_jaw_how),
    "hold2" to (R.string.idea_hold2 to R.string.idea_hold2_how),
    "walk2" to (R.string.idea_walk2 to R.string.idea_walk2_how),
    "friends2" to (R.string.idea_friends2 to R.string.idea_friends2_how),
    "sit2" to (R.string.idea_sit2 to R.string.idea_sit2_how),
    "three" to (R.string.idea_three to R.string.idea_three_how),
    "selfie2" to (R.string.idea_selfie2 to R.string.idea_selfie2_how),
    "selfie" to (R.string.idea_selfie to R.string.idea_selfie_how),
)

val Idea.title get() = IDEA_TEXTS.getValue(pose).first
val Idea.how get() = IDEA_TEXTS.getValue(pose).second

private val Eye.label: Int
    @StringRes get() = when (this) {
        Eye.KNEE -> R.string.eye_knee
        Eye.HIP -> R.string.eye_hip
        Eye.CHEST -> R.string.eye_chest
        Eye.FACE -> R.string.eye_face
        Eye.ABOVE -> R.string.eye_above
    }

val Place.label: Int
    @StringRes get() = when (this) {
        Place.SEA -> R.string.place_sea
        Place.LAKE -> R.string.place_lake
        Place.MOUNTAIN -> R.string.place_mountain
        Place.FOREST -> R.string.place_forest
        Place.FLOWERS -> R.string.place_flowers
        Place.GRASS -> R.string.place_grass
        Place.CAFE -> R.string.place_cafe
        Place.HOME -> R.string.place_home
        Place.WINDOW -> R.string.place_window
        Place.STREET -> R.string.place_street
        Place.STAIRS -> R.string.place_stairs
        Place.BUILDING -> R.string.place_building
        Place.WALL -> R.string.place_wall
        Place.TEMPLE -> R.string.place_temple
        Place.NIGHT -> R.string.place_night
        Place.SUNSET -> R.string.place_sunset
        Place.SPORT -> R.string.place_sport
        Place.SNOW -> R.string.place_snow
    }

/** A framing to go to, with a picture of what the photo would be. */
class FramePick(val picture: Bitmap, val reason: Better)

/** What the assistant offers. Poses and framings each have their own switch, next to their name. */
@Composable
fun AiPanel(ui: CameraUi, actions: CameraActions, tab: AiTab, onTab: (AiTab) -> Unit, onOptions: () -> Unit) = Column(Modifier.fillMaxWidth()) {
    val s = ui.settings
    Row(Modifier.fillMaxWidth().height(40.dp).padding(start = 8.dp, end = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        AiTabKey(AiTab.POSES, tab, onTab, s.aiPoses) { actions.settings(s.copy(aiPoses = it)) }
        AiTabKey(AiTab.ANGLES, tab, onTab, s.aiAngles) { actions.settings(s.copy(aiAngles = it)) }
        AiTabKey(AiTab.COLORS, tab, onTab)
        Box(Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onOptions), Alignment.Center) {
            Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.ai_options), Modifier.size(20.dp))
        }
    }
    Box(Modifier.fillMaxWidth().height(58.dp), Alignment.Center) {
        when (tab) {
            AiTab.POSES -> if (!s.aiPoses) Note(R.string.poses_off) else {
                // The order stays while an idea is in use, so that the cards do not run away.
                val plain = remember(ui.place, ui.people, ui.front, ui.idea == null) { Ideas.suggest(ui.place, ui.people, ui.front) }
                val ideas = ui.order.ifEmpty { plain }
                Cards(ideas, ideas.indexOf(ui.idea?.idea)) { idea ->
                    val on = ui.idea?.idea == idea
                    IdeaCard(on, stringResource(idea.title), if (idea.eye == Eye.ABOVE) stringResource(R.string.idea_from_above) else stringResource(R.string.idea_from, stringResource(idea.eye.label)), { actions.idea(if (on) null else idea) }) {
                        ui.pictures[idea.pose]?.let { PosePicture(it, Modifier.size(40.dp, 52.dp)) }
                    }
                }
            }
            AiTab.ANGLES -> if (!s.aiAngles) Note(R.string.angles_off) else if (ui.frames.isEmpty()) Note(if (ui.direction?.target != null) R.string.follow_dot else if (ui.direction?.arrived == true) R.string.angles_done else if (ui.direction?.stage == Stage.READY) R.string.angles_none else R.string.angles_wait) else {
                val chosen = ui.direction?.chosen ?: -1
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(7.dp)) {
                    // All of them side by side, so that they can be compared at a glance.
                    ui.frames.forEachIndexed { at, frame -> FrameCard(frame, at == chosen, Modifier.weight(1f)) { actions.frame(if (at == chosen) null else at) } }
                }
            }
            AiTab.COLORS -> LookStrip(ui.thumbs, ui.taken?.look ?: Look.NONE, ui.color?.look, small = true) { look ->
                // Only the proposal itself comes with corrections of the light.
                actions.takeColor(if (look == Look.NONE) null else ui.color?.takeIf { it.look == look } ?: ColorAdvice(look = look))
            }
        }
    }
}

private val Better.label: Int
    @StringRes get() = when (this) {
        Better.CENTRED -> R.string.frame_centred
        Better.THIRD -> R.string.frame_third
        Better.CLOSER -> R.string.frame_closer
        Better.LESS_SKY -> R.string.frame_less_sky
        Better.LESS_GROUND -> R.string.frame_less_ground
        Better.SIMPLER -> R.string.frame_simpler
        Better.SYMMETRY -> R.string.frame_symmetry
        Better.LINES -> R.string.frame_lines
    }

/** The name opens the tab, the switch beside it turns that kind of suggestion on or off. */
@Composable
private fun AiTabKey(t: AiTab, tab: AiTab, onTab: (AiTab) -> Unit, on: Boolean? = null, onSwitch: (Boolean) -> Unit = {}) = Row(verticalAlignment = Alignment.CenterVertically) {
    val here = t == tab
    Box(Modifier.height(40.dp).clip(CircleShape).selectable(here, role = Role.Tab) { onTab(t) }.padding(start = 10.dp, end = if (on == null) 10.dp else 3.dp), Alignment.Center) {
        Text(stringResource(t.label), color = pick(here), fontSize = 14.sp, fontWeight = if (here) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
    if (on == null) return@Row
    val name = stringResource(t.switch)
    Box(Modifier.size(46.dp, 40.dp).toggleable(on, role = Role.Switch) { onSwitch(it); if (it) onTab(t) }.semantics { contentDescription = name }, Alignment.Center) {
        Box(Modifier.size(36.dp, 20.dp).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, CircleShape).border(1.dp, if (on) Color.Transparent else MaterialTheme.colorScheme.outline, CircleShape).padding(3.dp), if (on) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.size(14.dp).background(if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, CircleShape))
        }
    }
}

@Composable
private fun Note(@StringRes text: Int) = Text(stringResource(text), Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)

/** Somebody in the pose, on a light ground so that dark hair and clothes can be seen. */
@Composable
fun PosePicture(picture: Bitmap, modifier: Modifier, flipped: Boolean = false) = Image(
    picture.asImageBitmap(), null, modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFFE9E4DC)).padding(3.dp).graphicsLayer { if (flipped) scaleX = -1f }, contentScale = ContentScale.Fit,
)

@Composable
private fun <T : Any> Cards(all: List<T>, chosen: Int, card: @Composable (T) -> Unit) {
    val state = rememberLazyListState(chosen.coerceAtLeast(0))
    LaunchedEffect(all, chosen) { if (chosen >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == chosen && it.offset >= 0 && it.offset + it.size <= state.layoutInfo.viewportEndOffset }) state.animateScrollToItem(chosen) }
    LazyRow(Modifier.fillMaxWidth(), state, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) { items(all) { card(it) } }
}

@Composable
private fun IdeaCard(on: Boolean, name: String, about: String, onClick: () -> Unit, picture: @Composable () -> Unit) {
    val tone = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.height(58.dp).clip(RoundedCornerShape(12.dp)).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
            .selectable(on, role = Role.RadioButton, onClick = onClick).padding(start = 8.dp, end = 13.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        picture()
        Column {
            Text(name, color = tone, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(about, color = tone.copy(alpha = .75f), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
        }
    }
}

@Composable
private fun FrameCard(frame: FramePick, on: Boolean, modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.height(58.dp).clip(RoundedCornerShape(12.dp)).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
        .selectable(on, role = Role.RadioButton, onClick = onClick).padding(4.dp),
    Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
) {
    Image(frame.picture.asImageBitmap(), null, Modifier.height(50.dp).widthIn(max = 56.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
    Text(stringResource(frame.reason.label), color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 3)
}

/** Where the photo is being taken, for when the app got it wrong. */
@Composable
fun PlaceChoice(place: Place?, onPick: (Place?) -> Unit) = Column(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
    Text(stringResource(R.string.place_title), style = MaterialTheme.typography.titleLarge)
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf(null) + Place.entries.filter { it != Place.SNOW && it != Place.SPORT }).forEach { p ->
            val on = p == place
            Text(
                stringResource(p?.label ?: R.string.place_auto),
                Modifier.clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant).selectable(on, role = Role.RadioButton) { onPick(p) }.padding(14.dp, 10.dp),
                color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, fontSize = 14.sp,
            )
        }
    }
}

private fun metres(m: Float) = ((m * 2).roundToInt() / 2f).coerceAtLeast(.5f).let { if (it % 1 == 0f) "${it.toInt()}" else String.format(Locale.forLanguageTag("vi"), "%.1f", it) }

/** The focal length to use, on one of the marks of the zoom bar when it is near one. */
fun lens(wanted: Float, stops: List<Int>): Int = stops.minByOrNull { abs(it - wanted) }?.takeIf { abs(it - wanted) < wanted * .13f } ?: wanted.roundToInt()

@Composable
fun words(coaching: Coaching, idea: Idea, stops: List<Int>): String = when (coaching.say) {
    Say.COME_IN -> stringResource(R.string.say_come_in)
    Say.SECOND_PERSON -> stringResource(R.string.say_second)
    Say.LOWER -> stringResource(R.string.say_lower, stringResource(idea.eye.label))
    Say.RAISE -> if (idea.eye == Eye.ABOVE) stringResource(R.string.say_above) else stringResource(R.string.say_raise, stringResource(idea.eye.label))
    Say.STEP_BACK -> if (coaching.amount > 0) stringResource(R.string.say_back_m, metres(coaching.amount)) else stringResource(R.string.hint_move_back)
    Say.STEP_CLOSER -> if (coaching.amount > 0) stringResource(R.string.say_closer_m, metres(coaching.amount)) else stringResource(R.string.hint_move_closer)
    Say.USE_LENS -> stringResource(R.string.say_lens, lens(coaching.amount, stops))
    Say.LEVEL_LEFT -> stringResource(R.string.hint_rotate_ccw)
    Say.LEVEL_RIGHT -> stringResource(R.string.hint_rotate_cw)
    Say.TURN_LEFT -> stringResource(R.string.hint_pan_left)
    Say.TURN_RIGHT -> stringResource(R.string.hint_pan_right)
    Say.TURN_UP -> stringResource(R.string.hint_tilt_up)
    Say.TURN_DOWN -> stringResource(R.string.hint_tilt_down)
    Say.FACE_LIGHT -> stringResource(R.string.say_light)
    Say.COPY_POSE -> stringResource(R.string.say_pose)
    Say.READY -> stringResource(R.string.say_ready)
}

/** Why this pose was offered, and what to tell the person in the picture. */
@Composable
fun PoseTip(idea: Idea, place: Place?, offered: Boolean) = Column(
    Modifier.clip(RoundedCornerShape(12.dp)).background(Shade).padding(14.dp, 8.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally,
) {
    val name = stringResource(idea.title)
    Text(
        if (!offered) name else if (place == null) stringResource(R.string.offer, name) else stringResource(R.string.offer_place, stringResource(place.label), name),
        color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
    )
    Text(stringResource(idea.how), color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
}

private val Vantage.words: Pair<Int, Int>
    get() = when (this) {
        Vantage.WAVES -> R.string.view_waves to R.string.view_waves_how
        Vantage.MIRROR -> R.string.view_mirror to R.string.view_mirror_how
        Vantage.FOREGROUND -> R.string.view_foreground to R.string.view_foreground_how
        Vantage.SHORE -> R.string.view_shore to R.string.view_shore_how
        Vantage.LAYERS -> R.string.view_layers to R.string.view_layers_how
        Vantage.PATH -> R.string.view_path to R.string.view_path_how
        Vantage.CROWNS -> R.string.view_crowns to R.string.view_crowns_how
        Vantage.LONELY -> R.string.view_lonely to R.string.view_lonely_how
        Vantage.THROUGH -> R.string.view_through to R.string.view_through_how
        Vantage.ONE_FLOWER -> R.string.view_one_flower to R.string.view_one_flower_how
        Vantage.TABLE_TOP -> R.string.view_table_top to R.string.view_table_top_how
        Vantage.TABLE_SIDE -> R.string.view_table_side to R.string.view_table_side_how
        Vantage.CORNER -> R.string.view_corner to R.string.view_corner_how
        Vantage.WINDOW_FRAME -> R.string.view_window_frame to R.string.view_window_frame_how
        Vantage.ROAD -> R.string.view_road to R.string.view_road_how
        Vantage.CROWDED -> R.string.view_crowded to R.string.view_crowded_how
        Vantage.PUDDLE -> R.string.view_puddle to R.string.view_puddle_how
        Vantage.FROM_ABOVE -> R.string.view_from_above to R.string.view_from_above_how
        Vantage.CLIMB -> R.string.view_climb to R.string.view_climb_how
        Vantage.FACADE -> R.string.view_facade to R.string.view_facade_how
        Vantage.LOOK_UP -> R.string.view_look_up to R.string.view_look_up_how
        Vantage.GATE -> R.string.view_gate to R.string.view_gate_how
        Vantage.ROOF -> R.string.view_roof to R.string.view_roof_how
        Vantage.HIGH_UP -> R.string.view_high_up to R.string.view_high_up_how
        Vantage.BIG_SKY -> R.string.view_big_sky to R.string.view_big_sky_how
        Vantage.SILHOUETTE -> R.string.view_silhouette to R.string.view_silhouette_how
    }

/** Where to stand for a view of [place]. After a while only its name stays, so that the view can be seen; a tap opens it again. */
@Composable
fun ViewTip(view: Vantage, place: Place, mm: Float, stops: List<Int>, onLens: (Int) -> Unit, onNext: (() -> Unit)?) {
    var open by remember(view, place) { mutableStateOf(true) }
    var kept by remember(view, place) { mutableStateOf(false) }
    LaunchedEffect(view, place) { delay(10_000); if (!kept) open = false }
    val (name, how) = view.words
    Column(
        Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(12.dp)).background(Shade).clickable(role = Role.Button) { open = !open; kept = true }.padding(horizontal = 14.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.view_place, stringResource(place.label), stringResource(name)), Modifier.padding(vertical = if (open) 8.dp else 11.dp), color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (!open) return@Column
        Text(stringResource(how), color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
        // Only a lens the phone has and that is not in use.
        val lens = view.mm?.let { wanted -> stops.minByOrNull { abs(it - wanted) }?.takeIf { abs(it - wanted) < wanted * .4f && abs(it - mm) > it * .15f } }
        if (lens == null && onNext == null) Box(Modifier.height(8.dp)) else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (lens != null) TipKey(stringResource(R.string.use_lens, lens)) { onLens(lens) }
            if (onNext != null) TipKey(stringResource(R.string.other_view), onNext)
        }
    }
}

@Composable
private fun TipKey(text: String, onClick: () -> Unit) = Box(Modifier.height(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp), Alignment.Center) {
    Text(text, color = MaterialTheme.colorScheme.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
fun NextPose(onNext: () -> Unit) = Row(
    Modifier.height(44.dp).clip(CircleShape).background(Shade).clickable(role = Role.Button, onClick = onNext).padding(start = 14.dp, end = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
) {
    Text(stringResource(R.string.other_pose), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    Icon(painterResource(R.drawable.ic_next), null, Modifier.size(18.dp), Color.White)
}

@Composable
fun FlipPose(onFlip: () -> Unit) = Box(Modifier.size(44.dp).clip(CircleShape).background(Shade).clickable(role = Role.Button, onClick = onFlip), Alignment.Center) {
    Icon(painterResource(R.drawable.ic_mirror), stringResource(R.string.flip_pose), Modifier.size(22.dp), Color.White)
}

/** A soft curve through the points of a drawing. */
private fun smooth(spots: List<Spot>, closed: Boolean, at: (Spot) -> Offset) = Path().apply {
    val p = spots.map(at)
    if (p.size < 3) { p.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }; return@apply }
    fun middle(a: Offset, b: Offset) = (a + b) / 2f
    if (closed) {
        val start = middle(p.last(), p.first())
        moveTo(start.x, start.y)
        p.forEachIndexed { i, o -> middle(o, p[(i + 1) % p.size]).let { quadraticTo(o.x, o.y, it.x, it.y) } }
        close()
    } else {
        moveTo(p.first().x, p.first().y)
        for (i in 1 until p.lastIndex) middle(p[i], p[i + 1]).let { quadraticTo(p[i].x, p[i].y, it.x, it.y) }
        lineTo(p.last().x, p.last().y)
    }
}

/**
 * Draws a pose where it belongs in the photo.
 *
 * @param inside the part of the canvas that will be in the photo
 * @param turns how the phone is turned, in clockwise quarter turns, so that the people stand on their feet
 */
internal fun DrawScope.pose(shape: PoseShape, inside: Rect, color: Color, width: Float, flipped: Boolean, turns: Int = 0, props: Color? = null) = clipRect(inside.left, inside.top, inside.right, inside.bottom) {
    val placing = shape.place(if (turns % 2 == 0) inside.width / inside.height else inside.height / inside.width, flipped)
    fun at(dx: Float) = { s: Spot ->
        val p = placing.at(s, dx)
        val (x, y) = when (turns) { 1 -> p.y to 1 - p.x; 2 -> 1 - p.x to 1 - p.y; 3 -> 1 - p.y to p.x; else -> p.x to p.y }
        Offset(inside.left + x * inside.width, inside.top + y * inside.height)
    }
    if (props != null) shape.props.forEach { drawPath(smooth(it.flatMap { s -> listOf(s, s) }, false, at(0f)), props, style = Stroke(width, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(width * 4, width * 3)))) }
    for (figure in shape.figures) {
        val outline = Path().apply { fillType = PathFillType.EvenOdd; figure.edges.forEach { addPath(smooth(it, true, at(figure.dx))) } }
        drawPath(outline, color.copy(alpha = .2f))
        if (props != null) drawPath(outline, Color(0x66000000), style = Stroke(width * 2.2f, join = StrokeJoin.Round))
        drawPath(outline, color, style = Stroke(width, join = StrokeJoin.Round))
        figure.lines.forEach { drawPath(smooth(it, false, at(figure.dx)), color.copy(alpha = .85f), style = Stroke(width * .7f, cap = StrokeCap.Round)) }
    }
}
