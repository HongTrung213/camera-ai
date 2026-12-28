package com.trunks.cameraai

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trunks.cameraai.imaging.CheckKind
import com.trunks.cameraai.imaging.Lesson
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.SkillId

/** Angles of the skill in use, and below them the colours that suit it. */
@Composable
fun SkillPanel(active: ActiveSkill, ui: CameraUi, actions: CameraActions, onStrength: () -> Unit) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
            active.skill.angles.forEachIndexed { i, angle ->
                val on = i == active.angle
                Row(
                    Modifier.height(48.dp).clip(MEDIUM).background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                        .selectable(on, role = Role.RadioButton) { actions.skill(active.id, i) }.padding(start = 8.dp, end = 13.dp),
                    Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
                ) {
                    val tone = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    TiltIcon(angle, tone)
                    Text(stringResource(angle.name), color = tone, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            (active.skill.looks + Look.NONE).forEach { look ->
                val on = look == ui.settings.look
                Row(
                    Modifier.height(48.dp).clip(MEDIUM).selectable(on, role = Role.RadioButton) {
                        // As on the strip of looks, a second tap opens the strength.
                        if (on) onStrength() else actions.settings(ui.settings.copy(look = look))
                    }.padding(4.dp, 0.dp, 10.dp, 0.dp),
                    Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).then(if (on) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)) {
                        ui.thumbs[look]?.let { Image(it.asImageBitmap(), null) }
                    }
                    Text(stringResource(look.label), color = pick(on), fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                }
            }
        }
    }
}

/** The phone from the side, tilted as this angle asks, and the direction it looks in. */
@Composable
internal fun TiltIcon(angle: Angle, color: Color) = Canvas(Modifier.size(26.dp)) {
    val pitch = angle.goal.pitch?.let { (it.start + it.endInclusive) / 2 } ?: 0f
    rotate(-pitch) {
        val body = Size(4.dp.toPx(), 16.dp.toPx())
        drawRoundRect(color, center - Offset(body.width / 2, body.height / 2), body, CornerRadius(1.5f.dp.toPx()))
        val from = center + Offset(4.dp.toPx(), 0f)
        for (side in listOf(-1, 1)) drawLine(color.copy(alpha = .75f), from, from + Offset(7.dp.toPx(), side * 4.dp.toPx()), 1.5f.dp.toPx())
    }
}

@Composable
internal fun OverlayText(text: String, color: Color, modifier: Modifier = Modifier) =
    Text(text, modifier.background(Shade, MEDIUM).padding(14.dp, 8.dp), color, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)

@Composable
fun SkillTip(angle: Angle) = OverlayText(stringResource(angle.tip), Color.White)

@Composable
fun TrailsSwitch(s: Settings, onChange: (Settings) -> Unit) = Row(Modifier.background(Shade, CircleShape).padding(3.dp)) {
    for ((trails, name) in listOf(false to R.string.long_smooth, true to R.string.long_trails)) {
        val on = s.trails == trails
        Text(
            stringResource(name), Modifier.clip(CircleShape).background(if (on) Raised else Color.Transparent)
                .selectable(on, role = Role.RadioButton) { onChange(s.copy(trails = trails)) }.padding(16.dp, 13.dp),
            color = if (on) MaterialTheme.colorScheme.primary else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
        )
    }
}

private val CheckKind.label: Int
    @StringRes get() = when (this) {
        CheckKind.LEVEL -> R.string.check_level
        CheckKind.ANGLE -> R.string.check_angle
        CheckKind.SIZE -> R.string.check_size
        CheckKind.PLACE -> R.string.check_place
    }

/** What is right already and what is not. */
@Composable
fun CheckRow(lesson: Lesson) = Row(Modifier.background(Shade, CircleShape).padding(12.dp, 5.dp), Arrangement.spacedBy(12.dp)) {
    lesson.checks.forEach { check ->
        val tone = if (check.ok) Confirm else Color.White
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(12.dp)) {
                val line = 1.8.dp.toPx()
                if (check.ok) { drawLine(tone, Offset(size.width * .1f, center.y), Offset(size.width * .4f, size.height * .8f), line, StrokeCap.Round); drawLine(tone, Offset(size.width * .4f, size.height * .8f), Offset(size.width * .95f, size.height * .2f), line, StrokeCap.Round) }
                else drawCircle(tone, size.width / 2 - line, style = Stroke(line))
            }
            Text(stringResource(check.kind.label), color = tone, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** Where the subject belongs. */
internal fun DrawScope.goalFrame(frame: com.trunks.cameraai.imaging.Box, good: Boolean, accent: Color) {
    val at = Offset(frame.left * size.width, frame.top * size.height)
    val area = Size(frame.width * size.width, frame.height * size.height)
    val dashes = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 7.dp.toPx()))
    val round = CornerRadius(16.dp.toPx())
    // The dark line below keeps it visible on bright pictures.
    drawRoundRect(Color(0x73000000), at, area, round, Stroke(4.dp.toPx(), pathEffect = dashes))
    drawRoundRect(if (good) Confirm else accent, at, area, round, Stroke(2.dp.toPx(), pathEffect = dashes))
}

internal fun DrawScope.skillGuide(guide: Guide, inside: Rect) {
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(Color(0x66FFFFFF), Offset(inside.left + x1 * inside.width, inside.top + y1 * inside.height), Offset(inside.left + x2 * inside.width, inside.top + y2 * inside.height), 1.dp.toPx())
    when (guide) {
        Guide.THIRDS -> for (i in 1..2) { line(i / 3f, 0f, i / 3f, 1f); line(0f, i / 3f, 1f, i / 3f) }
        Guide.CENTER -> { line(.5f, .44f, .5f, .56f); line(.42f, .5f, .58f, .5f); drawCircle(Color(0x66FFFFFF), inside.width * .33f, inside.center, style = Stroke(1.dp.toPx())) }
        Guide.SYMMETRY -> { line(.5f, 0f, .5f, 1f); line(0f, .5f, 1f, .5f); line(.2f, 0f, .2f, 1f); line(.8f, 0f, .8f, 1f) }
        Guide.DIAGONAL -> { line(0f, 0f, 1f, 1f); line(1f, 0f, 0f, 1f) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillSheet(ui: CameraUi, onPick: (SkillId) -> Unit, onEnd: () -> Unit, onClose: () -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { SkillList(ui.skill, ui.suggestedSkill, onPick, onEnd) }

@Composable
fun SkillList(active: ActiveSkill?, suggested: SkillId?, onPick: (SkillId) -> Unit, onEnd: () -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 24.dp), Arrangement.spacedBy(8.dp)) {
        if (active != null) Steps(active.skill, onEnd) else {
            Text(stringResource(R.string.skills_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.skills_about), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        if (suggested != null && suggested != active?.id) {
            Heading(R.string.skills_suggested)
            SkillCard(suggested.skill, false, true, Modifier.fillMaxWidth()) { onPick(suggested) }
        }
        SkillGroup.entries.forEach { group ->
            Heading(group.label)
            SKILLS.filter { it.group == group }.chunked(2).forEach { pair ->
                Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                    pair.forEach { SkillCard(it, it.id == active?.id, false, Modifier.weight(1f).fillMaxHeight()) { onPick(it.id) } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SkillCard(skill: Skill, on: Boolean, star: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.clip(MEDIUM).background(MaterialTheme.colorScheme.surfaceVariant)
        .then(if (on || star) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, MEDIUM) else Modifier)
        .selectable(on, role = Role.Button, onClick = onClick).padding(16.dp, 13.dp),
    Arrangement.spacedBy(2.dp),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (star) Icon(painterResource(R.drawable.ic_ai), null, Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
        Text(stringResource(skill.name), color = if (on || star) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp)
    }
    Text(stringResource(skill.why), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
}

/** How to take the picture, in a few steps. */
@Composable
private fun Steps(skill: Skill, onEnd: () -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(skill.name), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.skill_end), Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).clickable(role = Role.Button, onClick = onEnd).padding(18.dp, 14.dp),
            fontSize = 14.sp, fontWeight = FontWeight.Medium,
        )
    }
    stringArrayResource(skill.steps).forEachIndexed { i, step ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${i + 1}", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(step, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
