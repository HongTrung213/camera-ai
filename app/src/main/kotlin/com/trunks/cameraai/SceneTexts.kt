package com.trunks.cameraai

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trunks.cameraai.imaging.SceneTag
import com.trunks.cameraai.imaging.SkillId
import java.text.SimpleDateFormat

val SceneTag.label: Int
    @StringRes get() = when (this) {
        SceneTag.ANIMAL -> R.string.scene_animal
        SceneTag.ART -> R.string.scene_art
        SceneTag.BIRD -> R.string.scene_bird
        SceneTag.BOAT -> R.string.scene_boat
        SceneTag.BRIDGE -> R.string.scene_bridge
        SceneTag.BUILDING -> R.string.scene_building
        SceneTag.CAFE -> R.string.scene_cafe
        SceneTag.CAR -> R.string.scene_car
        SceneTag.CAT -> R.string.scene_cat
        SceneTag.DOG -> R.string.scene_dog
        SceneTag.DRINK -> R.string.scene_drink
        SceneTag.FIELD -> R.string.scene_field
        SceneTag.FIREWORKS -> R.string.scene_fireworks
        SceneTag.FLOWER -> R.string.scene_flower
        SceneTag.FOG -> R.string.scene_fog
        SceneTag.FOOD -> R.string.scene_food
        SceneTag.FOREST -> R.string.scene_forest
        SceneTag.INDOOR -> R.string.scene_indoor
        SceneTag.INSECT -> R.string.scene_insect
        SceneTag.LAKE -> R.string.scene_lake
        SceneTag.MOTORBIKE -> R.string.scene_motorbike
        SceneTag.MOUNTAIN -> R.string.scene_mountain
        SceneTag.NIGHT -> R.string.scene_night
        SceneTag.PAPER -> R.string.scene_paper
        SceneTag.PLANE -> R.string.scene_plane
        SceneTag.PLANT -> R.string.scene_plant
        SceneTag.PLAYGROUND -> R.string.scene_playground
        SceneTag.POOL -> R.string.scene_pool
        SceneTag.SEA -> R.string.scene_sea
        SceneTag.SHOP -> R.string.scene_shop
        SceneTag.SKY -> R.string.scene_sky
        SceneTag.SNOW -> R.string.scene_snow
        SceneTag.SPORT -> R.string.scene_sport
        SceneTag.STAGE -> R.string.scene_stage
        SceneTag.STAIRS -> R.string.scene_stairs
        SceneTag.STREET -> R.string.scene_street
        SceneTag.SUNSET -> R.string.scene_sunset
        SceneTag.TEMPLE -> R.string.scene_temple
        SceneTag.THING -> R.string.scene_thing
        SceneTag.TRAIN -> R.string.scene_train
        SceneTag.WATERFALL -> R.string.scene_waterfall
        SceneTag.PERSON -> R.string.scene_person
        SceneTag.GROUP -> R.string.scene_group
    }

/** Other words that people may look for. */
private val SceneTag.words: Int
    @StringRes get() = when (this) {
        SceneTag.ANIMAL -> R.string.scene_animal_words
        SceneTag.ART -> R.string.scene_art_words
        SceneTag.BIRD -> R.string.scene_bird_words
        SceneTag.BOAT -> R.string.scene_boat_words
        SceneTag.BRIDGE -> R.string.scene_bridge_words
        SceneTag.BUILDING -> R.string.scene_building_words
        SceneTag.CAFE -> R.string.scene_cafe_words
        SceneTag.CAR -> R.string.scene_car_words
        SceneTag.CAT -> R.string.scene_cat_words
        SceneTag.DOG -> R.string.scene_dog_words
        SceneTag.DRINK -> R.string.scene_drink_words
        SceneTag.FIELD -> R.string.scene_field_words
        SceneTag.FIREWORKS -> R.string.scene_fireworks_words
        SceneTag.FLOWER -> R.string.scene_flower_words
        SceneTag.FOG -> R.string.scene_fog_words
        SceneTag.FOOD -> R.string.scene_food_words
        SceneTag.FOREST -> R.string.scene_forest_words
        SceneTag.INDOOR -> R.string.scene_indoor_words
        SceneTag.INSECT -> R.string.scene_insect_words
        SceneTag.LAKE -> R.string.scene_lake_words
        SceneTag.MOTORBIKE -> R.string.scene_motorbike_words
        SceneTag.MOUNTAIN -> R.string.scene_mountain_words
        SceneTag.NIGHT -> R.string.scene_night_words
        SceneTag.PAPER -> R.string.scene_paper_words
        SceneTag.PLANE -> R.string.scene_plane_words
        SceneTag.PLANT -> R.string.scene_plant_words
        SceneTag.PLAYGROUND -> R.string.scene_playground_words
        SceneTag.POOL -> R.string.scene_pool_words
        SceneTag.SEA -> R.string.scene_sea_words
        SceneTag.SHOP -> R.string.scene_shop_words
        SceneTag.SKY -> R.string.scene_sky_words
        SceneTag.SNOW -> R.string.scene_snow_words
        SceneTag.SPORT -> R.string.scene_sport_words
        SceneTag.STAGE -> R.string.scene_stage_words
        SceneTag.STAIRS -> R.string.scene_stairs_words
        SceneTag.STREET -> R.string.scene_street_words
        SceneTag.SUNSET -> R.string.scene_sunset_words
        SceneTag.TEMPLE -> R.string.scene_temple_words
        SceneTag.THING -> R.string.scene_thing_words
        SceneTag.TRAIN -> R.string.scene_train_words
        SceneTag.WATERFALL -> R.string.scene_waterfall_words
        SceneTag.PERSON -> R.string.scene_person_words
        SceneTag.GROUP -> R.string.scene_group_words
    }

/** All words by which a photo can be found. */
fun searchText(context: Context, shot: Shot, tags: List<SceneTag>, liked: Boolean): String = buildList {
    tags.forEach { add(context.getString(it.label)); add(context.getString(it.words)) }
    add(day(shot.time))
    add(SimpleDateFormat("d/M/yyyy dd MM", VIETNAMESE).format(shot.time))
    if (liked) add(context.getString(R.string.library_liked))
    shot.photos.forEach { add(context.getString(it.kind.label)) }
}.joinToString(" ")

/** What the app can do for a scene: one of its skills, or another mode. */
class Offer(val skill: SkillId? = null, val mode: CameraMode? = null)

val SceneTag.offer: Offer?
    get() = when (this) {
        SceneTag.FOOD, SceneTag.DRINK -> SkillId.FOOD
        SceneTag.CAT, SceneTag.DOG, SceneTag.ANIMAL -> SkillId.PET
        SceneTag.FLOWER, SceneTag.PLANT, SceneTag.INSECT -> SkillId.PLANT
        SceneTag.SEA, SceneTag.LAKE, SceneTag.MOUNTAIN, SceneTag.FIELD, SceneTag.FOREST, SceneTag.SKY, SceneTag.SNOW, SceneTag.FOG -> SkillId.LANDSCAPE
        SceneTag.SUNSET -> SkillId.SUNSET
        SceneTag.BUILDING, SceneTag.TEMPLE, SceneTag.BRIDGE, SceneTag.STAIRS -> SkillId.BUILDING
        SceneTag.STREET, SceneTag.SHOP -> SkillId.STREET
        SceneTag.NIGHT, SceneTag.FIREWORKS -> SkillId.NIGHT_CITY
        SceneTag.WATERFALL -> SkillId.WATER
        SceneTag.THING -> SkillId.PRODUCT
        SceneTag.PERSON -> SkillId.PORTRAIT
        SceneTag.GROUP -> SkillId.GROUP
        else -> null
    }?.let { Offer(skill = it) } ?: when (this) {
        SceneTag.PAPER -> CameraMode.DOCUMENT
        SceneTag.SPORT, SceneTag.BIRD -> CameraMode.ACTION
        SceneTag.STAGE -> CameraMode.NIGHT
        else -> null
    }?.let { Offer(mode = it) }

/** Says what the camera is looking at. A touch uses what suits it; nothing changes by itself. */
@Composable
fun SceneChip(tag: SceneTag, actions: CameraActions) {
    val name = stringResource(tag.label)
    val offer = tag.offer
    val text = when {
        offer?.skill != null -> stringResource(R.string.scene_use_skill, name, stringResource(offer.skill.skill.name).lowercase(VIETNAMESE))
        offer?.mode != null -> stringResource(R.string.scene_use_mode, name, stringResource(offer.mode.label).lowercase(VIETNAMESE))
        else -> name
    }
    Note(text, R.drawable.ic_eye, if (offer == null) null else ({ offer.skill?.let { actions.skill(it, 0) } ?: offer.mode?.let(actions.mode) }))
}

@Composable
fun CodeChip(text: String, onOpen: () -> Unit) = Note(stringResource(R.string.code_found, text.removePrefix("https://").removePrefix("http://").replace('\n', ' ')), R.drawable.ic_qr, onOpen)

@Composable
private fun Note(text: String, icon: Int, onClick: (() -> Unit)?) = Row(
    Modifier.clip(CircleShape).background(Shade).then(if (onClick != null) Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick) else Modifier).padding(14.dp, 8.dp),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    val tone = if (onClick != null) MaterialTheme.colorScheme.primary else Color.White
    Icon(painterResource(icon), null, Modifier.size(18.dp), tone)
    Text(text, color = tone, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Shows where a code leads before anything is opened. */
@Composable
fun CodeDialog(text: String, onOpen: () -> Unit, onCopy: () -> Unit, onClose: () -> Unit) = AlertDialog(
    onClose,
    { if (canOpen(text)) TextButton(onOpen) { Text(stringResource(R.string.code_open)) } },
    dismissButton = {
        TextButton(onCopy) { Text(stringResource(R.string.copy)) }
        TextButton(onClose) { Text(stringResource(R.string.close)) }
    },
    title = { Text(stringResource(R.string.code_title)) },
    text = { SelectionContainer { Text(text, maxLines = 12, overflow = TextOverflow.Ellipsis) } },
)

/** Only addresses that a browser, the phone or a mail app understands; a code must not start anything else. */
fun canOpen(text: String) = listOf("https://", "http://", "tel:", "mailto:").any { text.startsWith(it, ignoreCase = true) }
