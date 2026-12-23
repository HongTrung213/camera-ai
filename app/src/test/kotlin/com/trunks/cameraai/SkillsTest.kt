package com.trunks.cameraai

import com.trunks.cameraai.imaging.Look
import com.trunks.cameraai.imaging.SkillId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillsTest {
    @Test fun `every skill is there and can be used`() {
        assertEquals(SkillId.entries, SKILLS.map { it.id })
        for (skill in SKILLS) {
            assertTrue(skill.angles.size >= 2)
            assertEquals(3, skill.looks.distinct().size)
            assertTrue(skill.aperture in APERTURES)
            for (angle in skill.angles) {
                val mode = angle.mode ?: skill.mode
                assertTrue(!mode.isScan && mode != CameraMode.AI && mode != CameraMode.MANUAL)
                assertTrue(angle.goal.pitch!!.let { it.start < it.endInclusive })
                angle.goal.frame?.let { assertTrue(it.left < it.right && it.top < it.bottom && it.right <= 1 && it.bottom <= 1) }
            }
        }
    }

    @Test fun `ending a skill brings the old colours back and keeps other changes`() {
        val before = Settings(look = Look.MONO, strength = .4f, aperture = 4f)
        val active = ActiveSkill(SkillId.NIGHT_CITY, 1, CameraMode.PHOTO, before)
        val during = before.with(active.skill, active.way)
        assertTrue(during.trails)
        assertEquals(before.copy(grid = false), active.restore(during.copy(grid = false)))
    }
}
