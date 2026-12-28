package com.sherifto.laserstrike

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.sherifto.laserstrike.net.HostMatchAuthority
import com.sherifto.laserstrike.net.MatchMessage
import com.sherifto.laserstrike.net.HitZone as NetHitZone
import com.sherifto.laserstrike.net.ClaimRejectReason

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
    @Test fun matchStartsWithSixHundredHealthAndTwentyOneRounds() {
        val match = MatchRules.newMatch(1_000L)
        assertEquals(600, match.playerOne.health)
        assertEquals(600, match.playerTwo.health)
        assertEquals(21, match.playerOne.ammo)
        assertTrue(match.playerOne.grenadeAvailable)
    }

    @Test fun bodyAndHeadDamageFollowFinalRules() {
        val start = MatchRules.newMatch(0L)
        val body = MatchRules.fire(start, PlayerId.ONE, HitZone.BODY, 10L)
        assertEquals(30, body.damage)
        assertEquals(570, body.state.playerTwo.health)
        val head = MatchRules.fire(start, PlayerId.ONE, HitZone.HEAD, 10L)
        assertEquals(60, head.damage)
        assertEquals(540, head.state.playerTwo.health)
    }

    @Test fun everyShotConsumesAmmoEvenOnMiss() {
        val result = MatchRules.fire(MatchRules.newMatch(0L), PlayerId.ONE, HitZone.MISS, 1L)
        assertEquals(0, result.damage)
        assertEquals(20, result.state.playerOne.ammo)
    }

    @Test fun reloadTakesTwoSecondsAndRestoresMagazine() {
        var state = MatchRules.fire(MatchRules.newMatch(0L), PlayerId.ONE, HitZone.MISS, 10L).state
        state = MatchRules.reload(state, PlayerId.ONE, 100L).state
        assertEquals(20, state.playerOne.ammo)
        assertEquals(2_100L, state.playerOne.reloadingUntilMs)
        assertEquals(ActionError.RELOADING, MatchRules.fire(state, PlayerId.ONE, HitZone.MISS, 2_000L).error)
        state = MatchRules.completeReload(state, PlayerId.ONE, 2_100L)
        assertEquals(21, state.playerOne.ammo)
    }

    @Test fun grenadeIsSingleUseAndRequiresVisibleOpponent() {
        val start = MatchRules.newMatch(0L)
        val hidden = MatchRules.grenade(start, PlayerId.ONE, false, 1L)
        assertEquals(ActionError.TARGET_NOT_VISIBLE, hidden.error)
        val hit = MatchRules.grenade(start, PlayerId.ONE, true, 2L)
        assertEquals(100, hit.damage)
        assertEquals(500, hit.state.playerTwo.health)
        assertFalse(hit.state.playerOne.grenadeAvailable)
        assertEquals(ActionError.GRENADE_USED,
            MatchRules.grenade(hit.state, PlayerId.ONE, true, 3L).error)
    }

    @Test fun timeoutAwardsRoundToPlayerWithMoreHealth() {
        val start = MatchRules.newMatch(0L).copy(
            playerOne = PlayerState(health = 400),
            playerTwo = PlayerState(health = 300)
        )
        val ended = MatchRules.tick(start, MatchRules.ROUND_DURATION_MS)
        assertEquals(1, ended.playerOneRounds)
        assertEquals(MatchStatus.WAITING, ended.matchStatus)
    }

    @Test fun tiedTimeoutEntersSuddenDeathAndNextDamageWins() {
        val start = MatchRules.newMatch(0L)
        val sudden = MatchRules.tick(start, MatchRules.ROUND_DURATION_MS)
        assertEquals(RoundStatus.SUDDEN_DEATH, sudden.roundStatus)
        val hit = MatchRules.fire(sudden, PlayerId.ONE, HitZone.BODY, 90_001L)
        assertEquals(1, hit.state.playerOneRounds)
        assertEquals(MatchStatus.WAITING, hit.state.matchStatus)
    }

    @Test fun firstPlayerToTwoRoundsFinishesMatch() {
        var state = MatchRules.newMatch(0L).copy(playerTwo = PlayerState(health = 30))
        state = MatchRules.fire(state, PlayerId.ONE, HitZone.BODY, 1L).state
        state = MatchRules.startNextRound(state, 2L)
        assertEquals(2, state.roundNumber)
        state = state.copy(playerTwo = PlayerState(health = 30))
        state = MatchRules.fire(state, PlayerId.ONE, HitZone.BODY, 3L).state
        assertEquals(MatchStatus.FINISHED, state.matchStatus)
        assertEquals(2, state.playerOneRounds)
    }

    @Test fun disconnectStopsMatchAndMarksPlayerOffline() {
        val start = MatchRules.newMatch(0L)
        val disconnected = MatchRules.setConnected(start, PlayerId.TWO, false)
        assertEquals(MatchStatus.DISCONNECTED, disconnected.matchStatus)
        assertFalse(disconnected.playerTwo.connected)
    }

    @Test fun hostAuthorityAcceptsOnlyAuthenticatedFreshShotClaims() {
        val authority = HostMatchAuthority("m-1", MatchRules.newMatch(0L), "host", "join")
        val claim = MatchMessage.ShotClaim("m-1", 1, 1L, 10L, "join", "host", NetHitZone.HEAD)
        val accepted = authority.accept(claim, "join", 11L) { true }
        assertTrue(accepted.accepted)
        assertEquals(540, accepted.state.playerOne.health)
        val replay = authority.accept(claim, "join", 12L) { true }
        assertFalse(replay.accepted)
        assertEquals(ClaimRejectReason.REPLAYED_SEQUENCE, replay.rejectReason)
    }

    @Test fun hostAuthorityRejectsSpoofedIdentityAndWrongRound() {
        val authority = HostMatchAuthority("m-2", MatchRules.newMatch(0L), "host", "join")
        val spoofed = MatchMessage.ShotClaim("m-2", 1, 1L, 1L, "host", "join", NetHitZone.BODY)
        assertEquals(ClaimRejectReason.WRONG_PLAYER,
            authority.accept(spoofed, "join", 2L) { true }.rejectReason)
        val wrongRound = spoofed.copy(roundId = 2, shooterId = "join", targetId = "host", seq = 2L)
        assertEquals(ClaimRejectReason.WRONG_ROUND,
            authority.accept(wrongRound, "join", 3L) { true }.rejectReason)
    }

    @Test fun hostAuthorityRejectsGrenadeWhenOpponentNotVisible() {
        val authority = HostMatchAuthority("m-3", MatchRules.newMatch(0L), "host", "join")
        val claim = MatchMessage.GrenadeClaim("m-3", 1, 1L, 1L, "join")
        val rejected = authority.accept(claim, "join", 2L) { false }
        assertFalse(rejected.accepted)
        assertEquals(ClaimRejectReason.TARGET_NOT_VISIBLE, rejected.rejectReason)
        assertTrue(rejected.state.playerOne.grenadeAvailable)
    }

    @Test fun hostAuthorityRejectsClaimFromUnknownSession() {
        val authority = HostMatchAuthority("m-4", MatchRules.newMatch(0L), "host", "join")
        val claim = MatchMessage.ShotClaim("m-4", 1, 1L, 1L, "join", "host", NetHitZone.BODY)
        assertEquals(ClaimRejectReason.WRONG_PLAYER,
            authority.accept(claim, "intruder", 2L) { true }.rejectReason)
    }

}
