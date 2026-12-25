package com.trunks.cameraai

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trunks.cameraai.imaging.Coaching
import com.trunks.cameraai.imaging.ColorAdvice
import com.trunks.cameraai.imaging.Eye
import com.trunks.cameraai.imaging.Idea
import com.trunks.cameraai.imaging.IdeaCoach
import com.trunks.cameraai.imaging.Ideas
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.Place
import com.trunks.cameraai.imaging.PoseShape
import com.trunks.cameraai.imaging.Say
import com.trunks.cameraai.imaging.SkillId
import com.trunks.cameraai.imaging.Spot
import com.trunks.cameraai.imaging.Step
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class AiTab(@param:StringRes val label: Int) { POSES(R.string.tab_poses), ANGLES(R.string.tab_angles), COLORS(R.string.tab_colors) }

/** An angle of a skill used on its own, without the skill's mode and colours. */
data class PickedAngle(val id: SkillId, val number: Int) { val way get() = id.skill.angles[number] }

/** Name of each drawing, and what to tell the person in the picture. */
private val IDEA_TEXTS = mapOf(
    "pocket" to (R.string.idea_pocket to R.string.idea_pocket_how),
    "hip" to (R.string.idea_hip to R.string.idea_hip_how),
    "walk" to (R.string.idea_walk to R.string.idea_walk_how),
    "back" to (R.string.idea_back to R.string.idea_back_how),
    "open" to (R.string.idea_open to R.string.idea_open_how),
    "wall" to (R.string.idea_wall to R.string.idea_wall_how),
    "steps" to (R.string.idea_steps to R.string.idea_steps_how),
    "stepup" to (R.string.idea_stepup to R.string.idea_stepup_how),
    "chin" to (R.string.idea_chin to R.string.idea_chin_how),
    "cup" to (R.string.idea_cup to R.string.idea_cup_how),
    "ground" to (R.string.idea_ground to R.string.idea_ground_how),
    "crouch" to (R.string.idea_crouch to R.string.idea_crouch_how),
    "flower" to (R.string.idea_flower to R.string.idea_flower_how),
    "hat" to (R.string.idea_hat to R.string.idea_hat_how),
    "cross" to (R.string.idea_cross to R.string.idea_cross_how),
    "sill" to (R.string.idea_sill to R.string.idea_sill_how),
    "tiny" to (R.string.idea_tiny to R.string.idea_tiny_how),
    "collar" to (R.string.idea_collar to R.string.idea_collar_how),
    "jaw" to (R.string.idea_jaw to R.string.idea_jaw_how),
    "hold2" to (R.string.idea_hold2 to R.string.idea_hold2_how),
    "face2" to (R.string.idea_face2 to R.string.idea_face2_how),
    "lean2" to (R.string.idea_lean2 to R.string.idea_lean2_how),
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

/** What the assistant offers. The one that is on the picture comes first. */
@Composable
fun AiPanel(ui: CameraUi, actions: CameraActions, tab: AiTab, onTab: (AiTab) -> Unit, onOptions: () -> Unit) = Column(Modifier.fillMaxWidth()) {
    Row(Modifier.fillMaxWidth().height(36.dp).padding(start = 8.dp, end = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Row {
            AiTab.entries.forEach { t ->
                val on = t == tab
                Box(Modifier.height(36.dp).clip(CircleShape).selectable(on, role = Role.Tab) { onTab(t) }.padding(horizontal = 11.dp), Alignment.Center) {
                    Text(stringResource(t.label), color = pick(on), fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        Row(
            Modifier.height(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).clickable(role = Role.Button, onClick = onOptions).padding(start = 12.dp, end = 10.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            Text(stringResource(ui.place?.label ?: R.string.place_unknown), Modifier.widthIn(max = 116.dp), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.ai_options), Modifier.size(16.dp))
        }
    }
    Box(Modifier.height(62.dp), Alignment.Center) {
        when (tab) {
            AiTab.POSES -> {
                // The order stays while an idea is in use, so that the cards do not run away.
                val plain = remember(ui.place, ui.people, ui.front, ui.idea == null) { Ideas.suggest(ui.place, ui.people, ui.front) }
                val ideas = ui.order.ifEmpty { plain }
                Cards(ideas, ideas.indexOf(ui.idea?.idea)) { idea ->
                    val on = ui.idea?.idea == idea
                    IdeaCard(on, stringResource(idea.title), if (idea.eye == Eye.ABOVE) stringResource(R.string.idea_from_above) else stringResource(R.string.idea_from, stringResource(idea.eye.label), idea.mm), { actions.idea(if (on) null else idea) }) {
                        ui.poses[idea.pose]?.let { shape -> Canvas(Modifier.size(40.dp, 52.dp)) { pose(shape, Rect(Offset.Zero, size), if (on) Color.Black else Color.White, 1.dp.toPx(), false) } }
                    }
                }
            }
            AiTab.ANGLES -> {
                val views = remember(ui.place, ui.suggestedSkill, ui.angle?.id) { (listOfNotNull(ui.angle?.id, ui.suggestedSkill?.takeIf { it.skill.group != SkillGroup.PEOPLE || it == SkillId.PET }) + Ideas.views(ui.place)).distinct().flatMap { id -> id.skill.angles.indices.map { PickedAngle(id, it) } } }
                Cards(views, views.indexOf(ui.angle)) { view ->
                    val on = ui.angle == view
                    IdeaCard(on, stringResource(view.way.name), stringResource(view.id.skill.name), { actions.angle(if (on) null else view) }) { TiltIcon(view.way, if (on) Color.Black else Color.White) }
                }
            }
            AiTab.COLORS -> LookStrip(ui.thumbs, ui.taken?.look ?: Look.NONE, ui.color?.look, small = true) { look ->
                // Only the proposal itself comes with corrections of the light.
                actions.takeColor(if (look == Look.NONE) null else ui.color?.takeIf { it.look == look } ?: ColorAdvice(look = look))
            }
        }
    }
}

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

private val Step.label: Int
    @StringRes get() = when (this) {
        Step.PEOPLE -> R.string.step_people
        Step.HEIGHT -> R.string.step_height
        Step.DISTANCE -> R.string.step_distance
        Step.PLACE -> R.string.step_place
        Step.LIGHT -> R.string.step_light
        Step.POSE -> R.string.step_pose
    }

@Composable
fun StepRow(coaching: Coaching) = Row(Modifier.background(Shade, CircleShape).padding(10.dp, 5.dp), Arrangement.spacedBy(7.dp)) {
    // The light is only worth a word when it is wrong.
    coaching.done.filterKeys { it != Step.PEOPLE && it != Step.LIGHT }.forEach { (step, ok) -> Text((if (ok) "✓ " else "○ ") + stringResource(step.label), color = if (ok) Confirm else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false) }
}

/** The scene from the side: how high the camera belongs, and where it is now. */
@Composable
fun SideView(coach: IdeaCoach, coaching: Coaching?, small: Boolean = false) {
    val accent = MaterialTheme.colorScheme.primary
    val now = coaching?.stand?.eye
    val right = coaching?.done?.get(Step.HEIGHT) == true
    Column(Modifier.clip(RoundedCornerShape(12.dp)).background(Shade).padding(8.dp, 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(if (small) Modifier.size(60.dp, 54.dp) else Modifier.size(84.dp, 76.dp)) {
            val ground = size.height - 3.dp.toPx()
            val unit = (ground - 2.dp.toPx()) / 1.2f
            fun y(height: Float) = ground - height * unit
            drawLine(Color.White.copy(alpha = .5f), Offset(0f, ground), Offset(size.width, ground), 1.dp.toPx())
            val figure = coach.shape.figures.first()
            val at = { s: Spot -> Offset(size.width * .74f + s.x * unit, y(s.y)) }
            figure.edges.forEach { drawPath(smooth(it, true, at), Color.White.copy(alpha = .85f)) }
            val target = y(coach.eye.coerceAtMost(1.16f))
            val tone = if (right) Confirm else accent
            drawLine(tone, Offset(14.dp.toPx(), target), Offset(size.width * .74f, y(if (coach.eye > 1) .93f else coach.eye)), 1.5f.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
            val phone = Size(6.dp.toPx(), 13.dp.toPx())
            if (now != null && !right) {
                val here = y(now.coerceIn(.05f, 1.15f))
                drawRoundRect(Color.White, Offset(5.dp.toPx(), here - phone.height / 2), phone, CornerRadius(1.5f.dp.toPx()), Stroke(1.2f.dp.toPx()))
            }
            drawRoundRect(tone, Offset(5.dp.toPx(), target - phone.height / 2), phone, CornerRadius(1.5f.dp.toPx()))
        }
        if (!coach.idea.selfie) Text(stringResource(R.string.side_far, metres(coach.metres)), color = Color.White, fontSize = 12.sp, lineHeight = 15.sp)
    }
}

/** What was recognised and what goes with it, for a proposal the user did not ask for. */
@Composable
fun Offer(ui: CameraUi) {
    val pose = ui.idea?.idea
    val text = when {
        pose != null -> stringResource(pose.title).let { if (pose.people == 1) stringResource(R.string.offer_one, it) else stringResource(R.string.offer_more, pose.people, it) }
        ui.angle != null -> stringResource(if (ui.angle.id == SkillId.GROUP) R.string.offer_group else R.string.offer_way, stringResource(ui.angle.way.name))
        else -> return
    }
    Text(text, Modifier.clip(CircleShape).background(Shade).padding(14.dp, 7.dp), MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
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
