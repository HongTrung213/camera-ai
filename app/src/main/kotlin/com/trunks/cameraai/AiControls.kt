package com.trunks.cameraai

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trunks.cameraai.imaging.ColorTip
import com.trunks.cameraai.imaging.FocalAdvice
import com.trunks.cameraai.imaging.FocalReason
import com.trunks.cameraai.imaging.SceneKind
import com.trunks.cameraai.imaging.ShotPlan

/** Colour help in the AI mode: done by itself, or proposed and left to the user. */
@Composable
fun AiPanel(ui: CameraUi, actions: CameraActions) {
    val s = ui.settings
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant, CircleShape).padding(3.dp)) {
                for ((auto, name) in listOf(true to R.string.ai_auto, false to R.string.ai_suggest)) {
                    val on = s.aiAuto == auto
                    Text(
                        stringResource(name), Modifier.clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .selectable(on, role = Role.RadioButton) { actions.settings(s.copy(aiAuto = auto)) }.padding(14.dp, 7.dp),
                        color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                    )
                }
            }
            Text(
                stringResource(R.string.ai_shutter), Modifier.clip(CircleShape).background(if (s.aiShutter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                    .selectable(s.aiShutter, role = Role.Switch) { actions.settings(s.copy(aiShutter = !s.aiShutter)) }.padding(14.dp, 10.dp),
                color = if (s.aiShutter) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            )
        }
        val advice = ui.taken.takeIf { !s.aiAuto } ?: ui.color
        if (advice == null) {
            Text(stringResource(R.string.ai_looking), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f, fill = false), horizontalAlignment = if (s.aiAuto) Alignment.CenterHorizontally else Alignment.Start) {
                val angle = ui.suggestedSkill?.let { stringResource(it.skill.angles[ui.suggestedAngle].name) }
                Text(listOfNotNull(stringResource(ui.suggestedSkill?.skill?.name ?: advice.kind.label), angle, stringResource(advice.look.label)).joinToString(" · "), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val plan = when (ui.plan.takeIf { s.aiAuto }) { ShotPlan.HDR -> R.string.plan_hdr; ShotPlan.NIGHT -> R.string.plan_night; else -> null }
                val tips = listOfNotNull(plan?.let { stringResource(it) }) + advice.tips.take(2).map { stringResource(it.label) }
                Text(if (tips.isEmpty()) stringResource(R.string.tip_none) else tips.joinToString(", ").replaceFirstChar { it.uppercase() }, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!s.aiAuto) {
                val used = ui.taken != null
                Text(
                    stringResource(if (used) R.string.ai_drop else R.string.ai_use),
                    Modifier.clip(CircleShape).background(if (used) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary).clickable(role = Role.Button) { actions.takeColor(if (used) null else advice) }.padding(16.dp, 8.dp),
                    color = if (used) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/** Tap to change to the proposed focal length. */
@Composable
fun FocalTip(advice: FocalAdvice, onUse: (Int) -> Unit) = Text(
    stringResource(advice.reason.label, advice.mm),
    Modifier.clip(CircleShape).background(Shade).clickable(role = Role.Button) { onUse(advice.mm) }.padding(16.dp, 9.dp),
    color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
)

private val SceneKind.label: Int
    @StringRes get() = when (this) {
        SceneKind.PERSON -> R.string.scene_person
        SceneKind.FOOD -> R.string.scene_food
        SceneKind.PET -> R.string.scene_pet
        SceneKind.LEAVES -> R.string.scene_leaves
        SceneKind.SKY -> R.string.scene_sky
        SceneKind.SUNSET -> R.string.scene_sunset
        SceneKind.NIGHT -> R.string.scene_night
        SceneKind.OTHER -> R.string.scene_other
    }

internal val ColorTip.label: Int
    @StringRes get() = when (this) {
        ColorTip.BRIGHTER -> R.string.tip_brighter
        ColorTip.DARKER -> R.string.tip_darker
        ColorTip.WARMER -> R.string.tip_warmer
        ColorTip.COOLER -> R.string.tip_cooler
        ColorTip.PUNCHIER -> R.string.tip_punchier
        ColorTip.CALMER_LIGHTS -> R.string.tip_lights
    }

private val FocalReason.label: Int
    @StringRes get() = when (this) {
        FocalReason.FACE_SHAPE -> R.string.focal_face
        FocalReason.REACH -> R.string.focal_reach
        FocalReason.ROOM -> R.string.focal_room
        FocalReason.LESS_STRETCH -> R.string.focal_stretch
    }
