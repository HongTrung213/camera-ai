package com.trunks.cameraai

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trunks.cameraai.imaging.ColorTip
import com.trunks.cameraai.imaging.Place

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSheet(settings: Settings, place: Place?, onPlace: (Place?) -> Unit, onChange: (Settings) -> Unit, onClose: () -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { AiOptions(settings, place, onPlace, onChange) }

/** Where the photo is taken, and what the assistant may do by itself. */
@Composable
fun AiOptions(s: Settings, place: Place?, onPlace: (Place?) -> Unit, onChange: (Settings) -> Unit) = Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp, 0.dp, 24.dp, 24.dp)) {
    PlaceChoice(place, onPlace)
    Text(stringResource(R.string.ai_options), Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.titleLarge)
    Toggle(R.string.ai_suggest, R.string.ai_suggest_why, s.aiSuggest) { onChange(s.copy(aiSuggest = it)) }
    Toggle(R.string.ai_frame, R.string.ai_frame_why, s.aiFrame) { onChange(s.copy(aiFrame = it)) }
    Toggle(R.string.ai_auto, R.string.ai_auto_why, s.aiAuto) { onChange(s.copy(aiAuto = it)) }
    Toggle(R.string.ai_shutter, R.string.ai_shutter_why, s.aiShutter) { onChange(s.copy(aiShutter = it)) }
}

/** Tap to change to the focal length that suits the angle. */
@Composable
fun LensTip(mm: Int, onUse: (Int) -> Unit) = Text(
    stringResource(R.string.say_lens, mm),
    Modifier.clip(CircleShape).background(Shade).clickable(role = Role.Button) { onUse(mm) }.padding(16.dp, 9.dp),
    color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
)

internal val ColorTip.label: Int
    @StringRes get() = when (this) {
        ColorTip.BRIGHTER -> R.string.tip_brighter
        ColorTip.DARKER -> R.string.tip_darker
        ColorTip.WARMER -> R.string.tip_warmer
        ColorTip.COOLER -> R.string.tip_cooler
        ColorTip.PUNCHIER -> R.string.tip_punchier
        ColorTip.CALMER_LIGHTS -> R.string.tip_lights
    }
