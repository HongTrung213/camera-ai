package com.trunks.cameraai

import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import com.trunks.cameraai.imaging.Bokeh
import com.trunks.cameraai.imaging.Box
import com.trunks.cameraai.imaging.Goal
import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.SkillId
import com.trunks.cameraai.imaging.Wanted

/** Lines over the picture that help to arrange it. */
enum class Guide { THIRDS, CENTER, SYMMETRY, DIAGONAL }

enum class SkillGroup(@param:StringRes val label: Int) { PEOPLE(R.string.skills_people), THINGS(R.string.skills_things), PLACES(R.string.skills_places) }

/**
 * One way of taking a skill's picture.
 *
 * @param mode when it differs from the skill's own mode
 * @param trails for long exposures: draw lights as lines
 */
data class Angle(@param:StringRes val name: Int, @param:StringRes val tip: Int, val goal: Goal, val guide: Guide, val mode: CameraMode? = null, val trails: Boolean = false)

/**
 * How to take one kind of picture. Choosing it sets the camera up and shows how to hold the phone.
 *
 * @param looks colours that suit it, the best first
 * @param ev brightness in stops
 */
data class Skill(
    val id: SkillId, @param:StringRes val name: Int, @param:StringRes val why: Int, @param:ArrayRes val steps: Int, val group: SkillGroup,
    val mode: CameraMode, val looks: List<Look>, val strength: Float, val ev: Float, val aperture: Float, val angles: List<Angle>,
)

val SkillId.skill get() = SKILLS[ordinal]

/** The skill in use. [before] is what the user had chosen, to go back to afterwards. */
data class ActiveSkill(val id: SkillId, val angle: Int, val mode: CameraMode, val before: Settings) {
    val skill get() = id.skill
    val way get() = skill.angles[angle]

    /** [now] with the colours and blur the user had before. */
    fun restore(now: Settings) = now.copy(look = before.look, strength = before.strength, aperture = before.aperture, bokeh = before.bokeh, trails = before.trails)
}

internal fun Settings.with(skill: Skill, angle: Angle) = copy(look = skill.looks.first(), strength = skill.strength, aperture = skill.aperture, bokeh = Bokeh.ROUND, trails = angle.trails)

/** In the order of [SkillId]. */
val SKILLS = listOf(
    Skill(SkillId.PORTRAIT, R.string.skill_portrait, R.string.skill_portrait_why, R.array.skill_portrait_steps, SkillGroup.PEOPLE, CameraMode.PORTRAIT, listOf(Look.DSLR_PORTRAIT, Look.PORTRAIT_FILM, Look.CLEAR), .7f, 0f, 2f, listOf(
        Angle(R.string.angle_portrait_1, R.string.angle_portrait_1_tip, Goal(Wanted.PERSON, -12f..8f, Box(.2f, .18f, .8f, 1f), 75), Guide.THIRDS),
        Angle(R.string.angle_portrait_2, R.string.angle_portrait_2_tip, Goal(Wanted.PERSON, -12f..8f, Box(.05f, .2f, .6f, 1f), 50), Guide.THIRDS),
        Angle(R.string.angle_portrait_3, R.string.angle_portrait_3_tip, Goal(Wanted.PERSON, -38f..-12f, Box(.2f, .15f, .8f, 1f), 50), Guide.THIRDS),
    )),
    Skill(SkillId.FULL_BODY, R.string.skill_full_body, R.string.skill_full_body_why, R.array.skill_full_body_steps, SkillGroup.PEOPLE, CameraMode.PORTRAIT, listOf(Look.PORTRAIT_FILM, Look.CLEAR, Look.DSLR_NEUTRAL), .7f, 0f, 2.8f, listOf(
        Angle(R.string.angle_full_body_1, R.string.angle_full_body_1_tip, Goal(Wanted.PERSON, -6f..6f, Box(.32f, .12f, .68f, .92f), 50), Guide.THIRDS),
        Angle(R.string.angle_full_body_2, R.string.angle_full_body_2_tip, Goal(Wanted.PERSON, 6f..25f, Box(.3f, .1f, .7f, .97f), 35), Guide.CENTER),
        Angle(R.string.angle_full_body_3, R.string.angle_full_body_3_tip, Goal(Wanted.PERSON, -6f..10f, Box(.58f, .5f, .76f, .92f), 23), Guide.THIRDS),
    )),
    Skill(SkillId.GROUP, R.string.skill_group, R.string.skill_group_why, R.array.skill_group_steps, SkillGroup.PEOPLE, CameraMode.PHOTO, listOf(Look.DSLR_NEUTRAL, Look.PORTRAIT_FILM, Look.VIVID), .7f, 0f, 2.8f, listOf(
        Angle(R.string.angle_group_1, R.string.angle_group_1_tip, Goal(Wanted.PEOPLE, -8f..6f, Box(.08f, .25f, .92f, .95f), 35), Guide.THIRDS),
        Angle(R.string.angle_group_2, R.string.angle_group_2_tip, Goal(Wanted.PEOPLE, -45f..-14f, Box(.08f, .2f, .92f, .95f), 23), Guide.CENTER),
    )),
    Skill(SkillId.KIDS, R.string.skill_kids, R.string.skill_kids_why, R.array.skill_kids_steps, SkillGroup.PEOPLE, CameraMode.ACTION, listOf(Look.VIVID, Look.DSLR_PORTRAIT, Look.PORTRAIT_FILM), .7f, 0f, 2f, listOf(
        Angle(R.string.angle_kids_1, R.string.angle_kids_1_tip, Goal(Wanted.PERSON, -15f..8f, Box(.25f, .25f, .75f, .95f), 50), Guide.THIRDS),
        Angle(R.string.angle_kids_2, R.string.angle_kids_2_tip, Goal(Wanted.PERSON, 5f..32f, Box(.25f, .12f, .75f, .85f), 23), Guide.CENTER),
    )),
    Skill(SkillId.PET, R.string.skill_pet, R.string.skill_pet_why, R.array.skill_pet_steps, SkillGroup.PEOPLE, CameraMode.PORTRAIT, listOf(Look.DSLR_PORTRAIT, Look.WARM_FILM, Look.TRUE_TONE), .7f, 0f, 2f, listOf(
        Angle(R.string.angle_pet_1, R.string.angle_pet_1_tip, Goal(Wanted.PET, -14f..10f, Box(.2f, .25f, .8f, .92f), 50), Guide.THIRDS),
        Angle(R.string.angle_pet_2, R.string.angle_pet_2_tip, Goal(Wanted.PET, -85f..-40f, Box(.2f, .18f, .8f, .85f), 35), Guide.CENTER),
        Angle(R.string.angle_pet_3, R.string.angle_pet_3_tip, Goal(Wanted.PET, -20f..10f, Box(.25f, .3f, .75f, .85f), 50), Guide.THIRDS, CameraMode.ACTION),
    )),
    Skill(SkillId.FOOD, R.string.skill_food, R.string.skill_food_why, R.array.skill_food_steps, SkillGroup.THINGS, CameraMode.PHOTO, listOf(Look.VIVID, Look.WARM_FILM, Look.PORTRAIT_FILM), .7f, .3f, 2f, listOf(
        Angle(R.string.angle_food_1, R.string.angle_food_1_tip, Goal(Wanted.TABLE, -60f..-30f, Box(.12f, .2f, .88f, .85f), 50), Guide.THIRDS),
        Angle(R.string.angle_food_2, R.string.angle_food_2_tip, Goal(Wanted.TABLE, -90f..-76f, Box(.08f, .12f, .92f, .88f), 35), Guide.CENTER),
        Angle(R.string.angle_food_3, R.string.angle_food_3_tip, Goal(Wanted.TABLE, -14f..6f, Box(.2f, .25f, .8f, .88f), 75), Guide.THIRDS, CameraMode.PORTRAIT),
    )),
    Skill(SkillId.PRODUCT, R.string.skill_product, R.string.skill_product_why, R.array.skill_product_steps, SkillGroup.THINGS, CameraMode.PHOTO, listOf(Look.DSLR_NEUTRAL, Look.CLEAR, Look.TRUE_TONE), .6f, .3f, 2.8f, listOf(
        Angle(R.string.angle_product_1, R.string.angle_product_1_tip, Goal(Wanted.ANY, -34f..-10f, Box(.2f, .25f, .8f, .85f), 75), Guide.THIRDS),
        Angle(R.string.angle_product_2, R.string.angle_product_2_tip, Goal(Wanted.ANY, -8f..6f, Box(.22f, .2f, .78f, .85f), 75), Guide.SYMMETRY),
        Angle(R.string.angle_product_3, R.string.angle_product_3_tip, Goal(Wanted.ANY, -90f..-76f, Box(.12f, .15f, .88f, .85f), 50), Guide.CENTER),
    )),
    Skill(SkillId.PLANT, R.string.skill_plant, R.string.skill_plant_why, R.array.skill_plant_steps, SkillGroup.THINGS, CameraMode.PORTRAIT, listOf(Look.GREEN_FILM, Look.VIVID, Look.PORTRAIT_FILM), .7f, 0f, 1.4f, listOf(
        Angle(R.string.angle_plant_1, R.string.angle_plant_1_tip, Goal(Wanted.NOTHING, -20f..8f, null, 75), Guide.THIRDS),
        Angle(R.string.angle_plant_2, R.string.angle_plant_2_tip, Goal(Wanted.NOTHING, 15f..80f, null, 23), Guide.CENTER, CameraMode.PHOTO),
        Angle(R.string.angle_plant_3, R.string.angle_plant_3_tip, Goal(Wanted.NOTHING, -90f..-68f, null, 50), Guide.CENTER, CameraMode.PHOTO),
    )),
    Skill(SkillId.LANDSCAPE, R.string.skill_landscape, R.string.skill_landscape_why, R.array.skill_landscape_steps, SkillGroup.PLACES, CameraMode.HDR, listOf(Look.SLIDE_FILM, Look.VIVID, Look.TRUE_TONE), .7f, 0f, 2.8f, listOf(
        Angle(R.string.angle_landscape_1, R.string.angle_landscape_1_tip, Goal(Wanted.NOTHING, -24f..-4f, null, 23), Guide.THIRDS),
        Angle(R.string.angle_landscape_2, R.string.angle_landscape_2_tip, Goal(Wanted.NOTHING, 3f..22f, null, 23), Guide.THIRDS),
        Angle(R.string.angle_landscape_3, R.string.angle_landscape_3_tip, Goal(Wanted.NOTHING, -7f..7f, null, 75), Guide.THIRDS),
    )),
    Skill(SkillId.SUNSET, R.string.skill_sunset, R.string.skill_sunset_why, R.array.skill_sunset_steps, SkillGroup.PLACES, CameraMode.PHOTO, listOf(Look.GOLD_FILM, Look.WARM_FILM, Look.CINEMA_DAY), .7f, -.7f, 2f, listOf(
        Angle(R.string.angle_sunset_1, R.string.angle_sunset_1_tip, Goal(Wanted.NOTHING, 2f..20f, null, 23), Guide.THIRDS),
        Angle(R.string.angle_sunset_2, R.string.angle_sunset_2_tip, Goal(Wanted.PERSON, -4f..16f, Box(.35f, .35f, .65f, .92f), 50), Guide.THIRDS),
        Angle(R.string.angle_sunset_3, R.string.angle_sunset_3_tip, Goal(Wanted.NOTHING, 0f..14f, null, 75), Guide.THIRDS),
    )),
    Skill(SkillId.BUILDING, R.string.skill_building, R.string.skill_building_why, R.array.skill_building_steps, SkillGroup.PLACES, CameraMode.HDR, listOf(Look.TRUE_TONE, Look.DSLR_NEUTRAL, Look.MONO_HARD), .7f, 0f, 2.8f, listOf(
        Angle(R.string.angle_building_1, R.string.angle_building_1_tip, Goal(Wanted.NOTHING, -3.5f..3.5f, null, 23), Guide.SYMMETRY),
        Angle(R.string.angle_building_2, R.string.angle_building_2_tip, Goal(Wanted.NOTHING, 30f..90f, null, 23), Guide.CENTER),
        Angle(R.string.angle_building_3, R.string.angle_building_3_tip, Goal(Wanted.NOTHING, -5f..12f, null, 35), Guide.DIAGONAL),
    )),
    Skill(SkillId.STREET, R.string.skill_street, R.string.skill_street_why, R.array.skill_street_steps, SkillGroup.PLACES, CameraMode.PHOTO, listOf(Look.CINEMA_DAY, Look.MONO, Look.FADED), .7f, 0f, 2.8f, listOf(
        Angle(R.string.angle_street_1, R.string.angle_street_1_tip, Goal(Wanted.NOTHING, -6f..12f, null, 35), Guide.THIRDS),
        Angle(R.string.angle_street_2, R.string.angle_street_2_tip, Goal(Wanted.PERSON, -7f..9f, Box(.58f, .45f, .78f, .95f), 35), Guide.THIRDS),
        Angle(R.string.angle_street_3, R.string.angle_street_3_tip, Goal(Wanted.NOTHING, -65f..-22f, null, 50), Guide.DIAGONAL),
    )),
    Skill(SkillId.NIGHT_CITY, R.string.skill_night_city, R.string.skill_night_city_why, R.array.skill_night_city_steps, SkillGroup.PLACES, CameraMode.NIGHT, listOf(Look.CINEMA_NIGHT, Look.BLUE_HOUR, Look.TRUE_TONE), .7f, 0f, 2.8f, listOf(
        Angle(R.string.angle_night_city_1, R.string.angle_night_city_1_tip, Goal(Wanted.NOTHING, -10f..10f, null, 23), Guide.THIRDS),
        Angle(R.string.angle_night_city_2, R.string.angle_night_city_2_tip, Goal(Wanted.NOTHING, -25f..6f, null, 23), Guide.DIAGONAL, CameraMode.LONG, trails = true),
        Angle(R.string.angle_night_city_3, R.string.angle_night_city_3_tip, Goal(Wanted.NOTHING, -25f..-3f, null, 35), Guide.SYMMETRY),
    )),
    Skill(SkillId.WATER, R.string.skill_water, R.string.skill_water_why, R.array.skill_water_steps, SkillGroup.PLACES, CameraMode.LONG, listOf(Look.TRUE_TONE, Look.SLIDE_FILM, Look.BLUE_HOUR), .7f, -.3f, 2.8f, listOf(
        Angle(R.string.angle_water_1, R.string.angle_water_1_tip, Goal(Wanted.NOTHING, -12f..10f, null, 35), Guide.THIRDS),
        Angle(R.string.angle_water_2, R.string.angle_water_2_tip, Goal(Wanted.NOTHING, -32f..-6f, null, 23), Guide.DIAGONAL),
        Angle(R.string.angle_water_3, R.string.angle_water_3_tip, Goal(Wanted.NOTHING, -20f..25f, null, 75), Guide.THIRDS),
    )),
)
