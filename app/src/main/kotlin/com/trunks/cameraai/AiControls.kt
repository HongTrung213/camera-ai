package com.trunks.cameraai

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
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
import com.trunks.cameraai.imaging.Stage

/** What the assistant sees and does, with pictures of the framings it proposes. */
@Composable
fun AiPanel(ui: CameraUi, actions: CameraActions, onOptions: () -> Unit) {
    val s = ui.settings
    val advice = ui.taken.takeIf { !s.aiAuto } ?: ui.color
    val guiding = ui.direction?.stage == Stage.GUIDING
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (guiding && ui.choices.isNotEmpty()) Row(Modifier.selectableGroup(), Arrangement.spacedBy(6.dp)) {
            ui.choices.forEachIndexed { i, picture ->
                val on = i == ui.direction?.chosen
                Image(
                    picture.asImageBitmap(), stringResource(R.string.framing, i + 1),
                    Modifier.size(52.dp, 70.dp).clip(RoundedCornerShape(8.dp)).then(if (on) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier)
                        .selectable(on, role = Role.RadioButton) { actions.choose(i) },
                    contentScale = ContentScale.Crop, alpha = if (on) 1f else .65f,
                )
            }
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            if (advice == null) Text(stringResource(R.string.ai_looking), color = muted, fontSize = 14.sp) else {
                Text(stringResource(ui.suggestedSkill?.skill?.name ?: advice.kind.label), fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val plan = when (ui.plan.takeIf { s.aiAuto }) { ShotPlan.HDR -> R.string.plan_hdr; ShotPlan.NIGHT -> R.string.plan_night; else -> null }
                val tips = listOfNotNull(stringResource(R.string.ai_look, stringResource(advice.look.label)), plan?.let { stringResource(it) }) + advice.tips.take(2).map { stringResource(it.label) }
                Text(tips.joinToString(", "), color = muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!s.aiAuto && advice != null) {
            val used = ui.taken != null
            Text(
                stringResource(if (used) R.string.ai_drop else R.string.ai_use),
                Modifier.clip(CircleShape).background(if (used) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary).clickable(role = Role.Button) { actions.takeColor(if (used) null else advice) }.padding(16.dp, 11.dp),
                color = if (used) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            )
        }
        Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).clickable(role = Role.Button, onClick = onOptions), Alignment.Center) {
            Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.ai_options), Modifier.size(22.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSheet(settings: Settings, onChange: (Settings) -> Unit, onClose: () -> Unit) = ModalBottomSheet(onClose) { AiOptions(settings, onChange) }

/** What the assistant may do by itself. */
@Composable
fun AiOptions(s: Settings, onChange: (Settings) -> Unit) = Column(Modifier.padding(24.dp, 0.dp, 24.dp, 24.dp)) {
    Text(stringResource(R.string.ai_options), Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.titleLarge)
    Toggle(R.string.ai_frame, R.string.ai_frame_why, s.aiFrame) { onChange(s.copy(aiFrame = it)) }
    Toggle(R.string.ai_auto, R.string.ai_auto_why, s.aiAuto) { onChange(s.copy(aiAuto = it)) }
    Toggle(R.string.ai_shutter, R.string.ai_shutter_why, s.aiShutter) { onChange(s.copy(aiShutter = it)) }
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
