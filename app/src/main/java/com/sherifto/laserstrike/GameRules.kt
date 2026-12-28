package com.sherifto.laserstrike

enum class HitZone { HEAD, BODY, MISS }

data class HitTarget(
    val headX: Float?,
    val headY: Float?,
    val headRadius: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class WeaponProfile(val bodyDamage: Int, val heatPerShot: Int) {
    val headDamage: Int get() = bodyDamage * 2
}

/**
 * Legacy practice model retained temporarily for compatibility with the existing
 * camera screen. The production match rules are defined by MatchRules below.
 */
data class PracticeState(
    val health: Int = 100,
    val heat: Int = 0,
    val shots: Int = 0,
    val overheated: Boolean = false
)

data class ShotResult(
    val state: PracticeState,
    val zone: HitZone,
    val damage: Int,
    val blockedByHeat: Boolean
)

object GameRules {
    fun weapon(name: String): WeaponProfile = when (name) {
        "المسدس" -> WeaponProfile(bodyDamage = 10, heatPerShot = 8)
        "القناص" -> WeaponProfile(bodyDamage = 35, heatPerShot = 30)
        else -> WeaponProfile(bodyDamage = 7, heatPerShot = 5)
    }

    fun classifyHit(aimX: Float, aimY: Float, target: HitTarget?): HitZone {
        if (target == null) return HitZone.MISS
        val dx = (target.headX ?: Float.NaN) - aimX
        val dy = (target.headY ?: Float.NaN) - aimY
        if (dx.isFinite() && dy.isFinite() &&
            dx * dx + dy * dy <= target.headRadius * target.headRadius
        ) return HitZone.HEAD

        return if (aimX >= target.left && aimX <= target.right &&
            aimY >= target.top && aimY <= target.bottom
        ) HitZone.BODY else HitZone.MISS
    }

    fun shoot(state: PracticeState, zone: HitZone, weapon: WeaponProfile): ShotResult {
        if (state.overheated || state.heat >= 100) {
            return ShotResult(state, HitZone.MISS, 0, blockedByHeat = true)
        }
        val damage = when (zone) {
            HitZone.HEAD -> weapon.headDamage
            HitZone.BODY -> weapon.bodyDamage
            HitZone.MISS -> 0
        }
        return ShotResult(
            state = PracticeState(
                health = (state.health - damage).coerceAtLeast(0),
                heat = (state.heat + weapon.heatPerShot).coerceAtMost(100),
                shots = state.shots + 1,
                overheated = state.overheated || state.heat + weapon.heatPerShot >= 100
            ),
            zone = zone,
            damage = damage,
            blockedByHeat = false
        )
    }

    fun cool(heat: Int, amount: Int = 30): Int =
        (heat - amount.coerceAtLeast(0)).coerceAtLeast(0)

    fun cool(state: PracticeState, amount: Int = 30): PracticeState {
        val newHeat = cool(state.heat, amount)
        val wasOverheated = state.overheated || state.heat >= 100
        return state.copy(heat = newHeat, overheated = wasOverheated && newHeat > 30)
    }
}

enum class RoundStatus { ACTIVE, SUDDEN_DEATH, PLAYER_ONE_WON, PLAYER_TWO_WON, DRAW }
enum class MatchStatus { WAITING, PLAYING, FINISHED, DISCONNECTED }

data class PlayerState(
    val health: Int = MatchRules.STARTING_HEALTH,
    val ammo: Int = MatchRules.MAGAZINE_SIZE,
    val grenadeAvailable: Boolean = true,
    val reloadingUntilMs: Long = 0L,
    val connected: Boolean = true
)

data class MatchState(
    val playerOne: PlayerState = PlayerState(),
    val playerTwo: PlayerState = PlayerState(),
    val roundNumber: Int = 1,
    val playerOneRounds: Int = 0,
    val playerTwoRounds: Int = 0,
    val roundStartedAtMs: Long = 0L,
    val roundStatus: RoundStatus = RoundStatus.ACTIVE,
    val matchStatus: MatchStatus = MatchStatus.PLAYING,
    val suddenDeathStartedAtMs: Long? = null
)

enum class PlayerId { ONE, TWO }
enum class ActionError { MATCH_NOT_ACTIVE, PLAYER_DISCONNECTED, RELOADING, EMPTY_AMMO, GRENADE_USED, TARGET_NOT_VISIBLE }

data class ActionResult(
    val state: MatchState,
    val damage: Int = 0,
    val error: ActionError? = null
)

/**
 * Deterministic, host-authoritative game rules. The host must call these
 * functions and broadcast the resulting state; clients must never authoritatively
 * change an opponent's health.
 */
object MatchRules {
    const val STARTING_HEALTH = 600
    const val MAGAZINE_SIZE = 21
    const val RELOAD_DURATION_MS = 2_000L
    const val ROUND_DURATION_MS = 90_000L
    const val GRENADE_DAMAGE = 100
    const val BODY_DAMAGE = 30
    const val HEAD_DAMAGE = 60
    const val ROUNDS_TO_WIN = 2

    fun newMatch(nowMs: Long): MatchState = MatchState(roundStartedAtMs = nowMs)

    fun fire(state: MatchState, shooter: PlayerId, zone: HitZone, nowMs: Long): ActionResult {
        if (state.matchStatus != MatchStatus.PLAYING ||
            state.roundStatus !in setOf(RoundStatus.ACTIVE, RoundStatus.SUDDEN_DEATH)
        ) return ActionResult(state, error = ActionError.MATCH_NOT_ACTIVE)

        val player = state.player(shooter)
        if (!player.connected) return ActionResult(state, error = ActionError.PLAYER_DISCONNECTED)
        if (nowMs < player.reloadingUntilMs) return ActionResult(state, error = ActionError.RELOADING)
        if (player.ammo <= 0) return ActionResult(state, error = ActionError.EMPTY_AMMO)

        val damage = when (zone) {
            HitZone.HEAD -> HEAD_DAMAGE
            HitZone.BODY -> BODY_DAMAGE
            HitZone.MISS -> 0
        }
        val updatedShooter = player.copy(ammo = player.ammo - 1)
        val updatedTarget = if (shooter == PlayerId.ONE) state.playerTwo else state.playerOne
        val newTarget = if (damage > 0) updatedTarget.copy(health = (updatedTarget.health - damage).coerceAtLeast(0)) else updatedTarget
        var next = if (shooter == PlayerId.ONE) {
            state.copy(playerOne = updatedShooter, playerTwo = newTarget)
        } else {
            state.copy(playerTwo = updatedShooter, playerOne = newTarget)
        }
        if (damage > 0 && (newTarget.health == 0 || next.roundStatus == RoundStatus.SUDDEN_DEATH)) next = finishRound(next, shooter)
        return ActionResult(next, damage)
    }

    fun reload(state: MatchState, playerId: PlayerId, nowMs: Long): ActionResult {
        if (state.matchStatus != MatchStatus.PLAYING) return ActionResult(state, error = ActionError.MATCH_NOT_ACTIVE)
        val player = state.player(playerId)
        if (!player.connected) return ActionResult(state, error = ActionError.PLAYER_DISCONNECTED)
        if (nowMs < player.reloadingUntilMs) return ActionResult(state, error = ActionError.RELOADING)
        if (player.ammo == MAGAZINE_SIZE) return ActionResult(state)
        val updated = player.copy(reloadingUntilMs = nowMs + RELOAD_DURATION_MS)
        return ActionResult(state.withPlayer(playerId, updated))
    }

    fun completeReload(state: MatchState, playerId: PlayerId, nowMs: Long): MatchState {
        val player = state.player(playerId)
        if (player.reloadingUntilMs == 0L || nowMs < player.reloadingUntilMs) return state
        return state.withPlayer(playerId, player.copy(ammo = MAGAZINE_SIZE, reloadingUntilMs = 0L))
    }

    fun grenade(
        state: MatchState,
        shooter: PlayerId,
        opponentVisible: Boolean,
        nowMs: Long
    ): ActionResult {
        if (state.matchStatus != MatchStatus.PLAYING) return ActionResult(state, error = ActionError.MATCH_NOT_ACTIVE)
        val player = state.player(shooter)
        if (!player.connected) return ActionResult(state, error = ActionError.PLAYER_DISCONNECTED)
        if (!player.grenadeAvailable) return ActionResult(state, error = ActionError.GRENADE_USED)
        if (!opponentVisible) return ActionResult(state, error = ActionError.TARGET_NOT_VISIBLE)

        val updatedShooter = player.copy(grenadeAvailable = false)
        val targetId = if (shooter == PlayerId.ONE) PlayerId.TWO else PlayerId.ONE
        val target = state.player(targetId)
        val updatedTarget = target.copy(health = (target.health - GRENADE_DAMAGE).coerceAtLeast(0))
        var next = state.withPlayer(shooter, updatedShooter).withPlayer(targetId, updatedTarget)
        if (updatedTarget.health == 0 || next.roundStatus == RoundStatus.SUDDEN_DEATH) next = finishRound(next, shooter)
        return ActionResult(next, GRENADE_DAMAGE)
    }

    fun tick(state: MatchState, nowMs: Long): MatchState {
        var next = completeReload(completeReload(state, PlayerId.ONE, nowMs), PlayerId.TWO, nowMs)
        if (next.matchStatus != MatchStatus.PLAYING) return next
        if (next.roundStatus == RoundStatus.ACTIVE && nowMs - next.roundStartedAtMs >= ROUND_DURATION_MS) {
            next = when {
                next.playerOne.health > next.playerTwo.health -> finishRound(next, PlayerId.ONE)
                next.playerTwo.health > next.playerOne.health -> finishRound(next, PlayerId.TWO)
                else -> next.copy(roundStatus = RoundStatus.SUDDEN_DEATH, suddenDeathStartedAtMs = nowMs)
            }
        }
        return next
    }

    fun startNextRound(state: MatchState, nowMs: Long): MatchState {\n        if (state.matchStatus != MatchStatus.WAITING ||\n            state.playerOneRounds >= ROUNDS_TO_WIN || state.playerTwoRounds >= ROUNDS_TO_WIN\n        ) return state\n        return state.copy(\n            playerOne = PlayerState(connected = state.playerOne.connected),\n            playerTwo = PlayerState(connected = state.playerTwo.connected),\n            roundNumber = state.roundNumber + 1,\n            roundStartedAtMs = nowMs,\n            roundStatus = RoundStatus.ACTIVE,\n            matchStatus = MatchStatus.PLAYING,\n            suddenDeathStartedAtMs = null\n        )\n    }\n\n    fun setConnected(state: MatchState, playerId: PlayerId, connected: Boolean): MatchState {
        val updated = state.player(playerId).copy(connected = connected)
        if (!connected && state.matchStatus == MatchStatus.PLAYING) {
            return state.withPlayer(playerId, updated).copy(matchStatus = MatchStatus.DISCONNECTED)
        }
        return state.withPlayer(playerId, updated)
    }

    private fun finishRound(state: MatchState, winner: PlayerId): MatchState {
        val one = state.playerOneRounds + if (winner == PlayerId.ONE) 1 else 0
        val two = state.playerTwoRounds + if (winner == PlayerId.TWO) 1 else 0
        val finished = one >= ROUNDS_TO_WIN || two >= ROUNDS_TO_WIN
        return state.copy(
            playerOneRounds = one,
            playerTwoRounds = two,
            roundStatus = when {
                finished && one > two -> RoundStatus.PLAYER_ONE_WON
                finished && two > one -> RoundStatus.PLAYER_TWO_WON
                else -> if (winner == PlayerId.ONE) RoundStatus.PLAYER_ONE_WON else RoundStatus.PLAYER_TWO_WON
            },
            matchStatus = if (finished) MatchStatus.FINISHED else MatchStatus.WAITING
        )
    }

    private fun MatchState.player(id: PlayerId) = if (id == PlayerId.ONE) playerOne else playerTwo
    private fun MatchState.withPlayer(id: PlayerId, player: PlayerState) =
        if (id == PlayerId.ONE) copy(playerOne = player) else copy(playerTwo = player)
}
