package com.sherifto.laserstrike

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameRulesTest {
    private val target = HitTarget(
        headX = 50f, headY = 20f, headRadius = 12f,
        left = 20f, top = 35f, right = 80f, bottom = 120f
    )

    @Test fun detectsHeadHit() {
        assertEquals(HitZone.HEAD, GameRules.classifyHit(54f, 22f, target))
    }

    @Test fun detectsBodyHit() {
        assertEquals(HitZone.BODY, GameRules.classifyHit(50f, 70f, target))
    }

    @Test fun detectsMissAndMissingTarget() {
        assertEquals(HitZone.MISS, GameRules.classifyHit(5f, 5f, target))
        assertEquals(HitZone.MISS, GameRules.classifyHit(5f, 5f, null))
    }

    @Test fun headDealsDoubleBodyDamage() {
        val rifle = GameRules.weapon("البندقية")
        assertEquals(7, GameRules.shoot(PracticeState(), HitZone.BODY, rifle).damage)
        assertEquals(14, GameRules.shoot(PracticeState(), HitZone.HEAD, rifle).damage)
    }

    @Test fun healthNeverDropsBelowZero() {
        val result = GameRules.shoot(
            PracticeState(health = 5), HitZone.HEAD, GameRules.weapon("القناص")
        )
        assertEquals(0, result.state.health)
    }

    @Test fun heatCapsAtOneHundredAndBlocksNextShot() {
        val rifle = GameRules.weapon("البندقية")
        val heated = GameRules.shoot(PracticeState(heat = 98), HitZone.MISS, rifle)
        assertEquals(100, heated.state.heat)
        val blocked = GameRules.shoot(heated.state, HitZone.HEAD, rifle)
        assertTrue(blocked.blockedByHeat)
        assertEquals(heated.state, blocked.state)
        assertTrue(heated.state.overheated)
    }

    @Test fun coolingStopsAtZero() {
        assertEquals(70, GameRules.cool(100))
        assertEquals(0, GameRules.cool(10))
    }

    @Test fun overheatedWeaponUnlocksOnlyAtThirtyPercentOrLower() {
        var state = PracticeState(heat = 100, overheated = true)
        state = GameRules.cool(state)
        assertEquals(70, state.heat)
        assertTrue(state.overheated)
        state = GameRules.cool(state)
        assertEquals(40, state.heat)
        assertTrue(state.overheated)
        state = GameRules.cool(state)
        assertEquals(10, state.heat)
        assertFalse(state.overheated)
    }

    @Test fun aMissStillConsumesOneShotAndWeaponHeat() {
        val result = GameRules.shoot(
            PracticeState(), HitZone.MISS, GameRules.weapon("المسدس")
        )
        assertEquals(0, result.damage)
        assertEquals(1, result.state.shots)
        assertEquals(8, result.state.heat)
        assertFalse(result.blockedByHeat)
    }
}
