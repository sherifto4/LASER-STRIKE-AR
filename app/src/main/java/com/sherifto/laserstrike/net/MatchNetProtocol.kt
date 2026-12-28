package com.sherifto.laserstrike.net

import com.sherifto.laserstrike.ActionError
import com.sherifto.laserstrike.MatchRules
import com.sherifto.laserstrike.MatchState
import com.sherifto.laserstrike.MatchStatus
import com.sherifto.laserstrike.PlayerId
import com.sherifto.laserstrike.RoundStatus
import com.sherifto.laserstrike.HitZone as RuleHitZone
import org.json.JSONException
import org.json.JSONObject

enum class HitZone { BODY, HEAD }
enum class DisconnectPolicy { PAUSE_AND_WAIT, FORFEIT_ROUND }

sealed interface MatchMessage {
    val matchId: String
    val roundId: Int
    val seq: Long
    val timestampMs: Long

    data class JoinRequest(
        override val matchId: String, override val roundId: Int = 1,
        override val seq: Long, override val timestampMs: Long, val playerId: String
    ) : MatchMessage

    data class JoinAck(
        override val matchId: String, override val roundId: Int,
        override val seq: Long, override val timestampMs: Long,
        val accepted: Boolean, val reason: String? = null
    ) : MatchMessage

    data class RoundStart(
        override val matchId: String, override val roundId: Int,
        override val seq: Long, override val timestampMs: Long,
        val durationSec: Int = 90, val suddenDeath: Boolean = false
    ) : MatchMessage

    data class ShotClaim(
        override val matchId: String, override val roundId: Int,
        override val seq: Long, override val timestampMs: Long,
        val shooterId: String, val targetId: String, val zone: HitZone
    ) : MatchMessage

    data class GrenadeClaim(
        override val matchId: String, override val roundId: Int,
        override val seq: Long, override val timestampMs: Long,
        val throwerId: String
    ) : MatchMessage

    data class StateSync(
        override val matchId: String, override val roundId: Int,
        override val seq: Long, override val timestampMs: Long,
        val hostHp: Int, val joinHp: Int, val remainingSec: Int,
        val suddenDeath: Boolean, val hostRoundsWon: Int, val joinRoundsWon: Int,
        val hostAmmo: Int = MatchRules.MAGAZINE_SIZE,
        val joinAmmo: Int = MatchRules.MAGAZINE_SIZE,
        val hostReloadingUntilMs: Long = 0L,
        val joinReloadingUntilMs: Long = 0L,
        val hostGrenadeAvailable: Boolean = true,
        val joinGrenadeAvailable: Boolean = true
    ) : MatchMessage

    data class RoundEnd(
        override val matchId: String, override val roundId: Int,
        override val seq: Long, override val timestampMs: Long,
        val winnerId: String?, val reason: String
    ) : MatchMessage

    data class MatchEnd(
        override val matchId: String, override val roundId: Int,
        override val seq: Long, override val timestampMs: Long,
        val winnerId: String?, val hostRoundsWon: Int,
        val joinRoundsWon: Int, val summaryReason: String
    ) : MatchMessage

    data class Heartbeat(
        override val matchId: String, override val roundId: Int,
        override val seq: Long, override val timestampMs: Long,
        val senderId: String
    ) : MatchMessage
}

/** Versioned JSON envelope. Unknown versions/types and malformed payloads are rejected. */
object MatchMessageCodec {
    private const val VERSION = 1

    fun encode(message: MatchMessage): String {
        val json = JSONObject()
            .put("v", VERSION)
            .put("type", message::class.simpleName)
            .put("matchId", message.matchId)
            .put("roundId", message.roundId)
            .put("seq", message.seq)
            .put("timestampMs", message.timestampMs)
        when (message) {
            is MatchMessage.JoinRequest -> json.put("playerId", message.playerId)
            is MatchMessage.JoinAck -> json.put("accepted", message.accepted).put("reason", message.reason)
            is MatchMessage.RoundStart -> json.put("durationSec", message.durationSec).put("suddenDeath", message.suddenDeath)
            is MatchMessage.ShotClaim -> json.put("shooterId", message.shooterId).put("targetId", message.targetId).put("zone", message.zone.name)
            is MatchMessage.GrenadeClaim -> json.put("throwerId", message.throwerId)
            is MatchMessage.StateSync -> json.put("hostHp", message.hostHp).put("joinHp", message.joinHp)
                .put("remainingSec", message.remainingSec).put("suddenDeath", message.suddenDeath)
                .put("hostRoundsWon", message.hostRoundsWon).put("joinRoundsWon", message.joinRoundsWon)
                .put("hostAmmo", message.hostAmmo).put("joinAmmo", message.joinAmmo)
                .put("hostReloadingUntilMs", message.hostReloadingUntilMs)
                .put("joinReloadingUntilMs", message.joinReloadingUntilMs)
                .put("hostGrenadeAvailable", message.hostGrenadeAvailable)
                .put("joinGrenadeAvailable", message.joinGrenadeAvailable)
            is MatchMessage.RoundEnd -> json.put("winnerId", message.winnerId).put("reason", message.reason)
            is MatchMessage.MatchEnd -> json.put("winnerId", message.winnerId)
                .put("hostRoundsWon", message.hostRoundsWon).put("joinRoundsWon", message.joinRoundsWon)
                .put("summaryReason", message.summaryReason)
            is MatchMessage.Heartbeat -> json.put("senderId", message.senderId)
        }
        return json.toString()
    }

    fun decode(raw: String): MatchMessage? {
        return try {
        val j = JSONObject(raw)
        if (j.optInt("v", -1) != VERSION) return null
        val id = j.getString("matchId")
        val round = j.getInt("roundId")
        val seq = j.getLong("seq")
        val time = j.getLong("timestampMs")
        if (id.isBlank() || round < 1 || seq < 0L || time < 0L) return null
        when (j.getString("type")) {
            "JoinRequest" -> MatchMessage.JoinRequest(id, round, seq, time, j.getString("playerId"))
            "JoinAck" -> MatchMessage.JoinAck(id, round, seq, time, j.getBoolean("accepted"), j.optString("reason").takeIf { it.isNotBlank() })
            "RoundStart" -> MatchMessage.RoundStart(id, round, seq, time, j.optInt("durationSec", 90), j.optBoolean("suddenDeath"))
            "ShotClaim" -> MatchMessage.ShotClaim(id, round, seq, time, j.getString("shooterId"), j.getString("targetId"), HitZone.valueOf(j.getString("zone")))
            "GrenadeClaim" -> MatchMessage.GrenadeClaim(id, round, seq, time, j.getString("throwerId"))
            "StateSync" -> MatchMessage.StateSync(
                id, round, seq, time, j.getInt("hostHp"), j.getInt("joinHp"),
                j.getInt("remainingSec"), j.getBoolean("suddenDeath"),
                j.getInt("hostRoundsWon"), j.getInt("joinRoundsWon"),
                j.optInt("hostAmmo", MatchRules.MAGAZINE_SIZE),
                j.optInt("joinAmmo", MatchRules.MAGAZINE_SIZE),
                j.optLong("hostReloadingUntilMs"), j.optLong("joinReloadingUntilMs"),
                j.optBoolean("hostGrenadeAvailable", true), j.optBoolean("joinGrenadeAvailable", true)
            )
            "RoundEnd" -> MatchMessage.RoundEnd(id, round, seq, time, j.optString("winnerId").takeIf { it.isNotBlank() && it != "null" }, j.getString("reason"))
            "MatchEnd" -> MatchMessage.MatchEnd(id, round, seq, time, j.optString("winnerId").takeIf { it.isNotBlank() && it != "null" }, j.getInt("hostRoundsWon"), j.getInt("joinRoundsWon"), j.getString("summaryReason"))
            "Heartbeat" -> MatchMessage.Heartbeat(id, round, seq, time, j.getString("senderId"))
            else -> null
        }
    } catch (_: JSONException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
    }
}

enum class ClaimRejectReason {
    WRONG_MATCH, WRONG_ROUND, MATCH_NOT_ACTIVE, WRONG_PLAYER, WRONG_TARGET,
    REPLAYED_SEQUENCE, INVALID_SEQUENCE, EMPTY_AMMO, RELOADING, GRENADE_USED,
    TARGET_NOT_VISIBLE, INVALID_MESSAGE
}

data class ClaimDecision(
    val accepted: Boolean,
    val state: MatchState,
    val damage: Int = 0,
    val rejectReason: ClaimRejectReason? = null
)

/**
 * Single source of truth on the Host. authenticatedPlayerId is derived from the
 * socket session, never trusted from message fields. Visibility is evaluated by
 * the Host's local perception callback, not asserted by the remote client.
 */
class HostMatchAuthority(
    val matchId: String,
    initialState: MatchState,
    private val hostPlayerId: String,
    private val joinPlayerId: String
) {
    var state: MatchState = initialState
        private set
    private val lastSeq = mutableMapOf(PlayerId.ONE to -1L, PlayerId.TWO to -1L)

    @Synchronized
    fun accept(
        message: MatchMessage,
        authenticatedPlayerId: String,
        hostNowMs: Long,
        opponentVisible: (PlayerId) -> Boolean
    ): ClaimDecision {
        if (message.matchId != matchId) return reject(ClaimRejectReason.WRONG_MATCH)
        if (message.roundId != state.roundNumber) return reject(ClaimRejectReason.WRONG_ROUND)
        if (state.matchStatus != MatchStatus.PLAYING ||
            state.roundStatus !in setOf(RoundStatus.ACTIVE, RoundStatus.SUDDEN_DEATH)
        ) return reject(ClaimRejectReason.MATCH_NOT_ACTIVE)

        val player = when (authenticatedPlayerId) {
            hostPlayerId -> PlayerId.ONE
            joinPlayerId -> PlayerId.TWO
            else -> return reject(ClaimRejectReason.WRONG_PLAYER)
        }
        if (message.seq < 0L) return reject(ClaimRejectReason.INVALID_SEQUENCE)
        if (message.seq <= (lastSeq[player] ?: -1L)) return reject(ClaimRejectReason.REPLAYED_SEQUENCE)

        val action = when (message) {
            is MatchMessage.ShotClaim -> {
                val expectedShooter = if (player == PlayerId.ONE) hostPlayerId else joinPlayerId
                val expectedTarget = if (player == PlayerId.ONE) joinPlayerId else hostPlayerId
                if (message.shooterId != expectedShooter) return reject(ClaimRejectReason.WRONG_PLAYER)
                if (message.targetId != expectedTarget) return reject(ClaimRejectReason.WRONG_TARGET)
                val result = MatchRules.fire(state, player, when (message.zone) {
                    HitZone.BODY -> RuleHitZone.BODY
                    HitZone.HEAD -> RuleHitZone.HEAD
                }, hostNowMs)
                result
            }
            is MatchMessage.GrenadeClaim -> {
                val expected = if (player == PlayerId.ONE) hostPlayerId else joinPlayerId
                if (message.throwerId != expected) return reject(ClaimRejectReason.WRONG_PLAYER)
                if (!opponentVisible(player)) return reject(ClaimRejectReason.TARGET_NOT_VISIBLE)
                MatchRules.grenade(state, player, opponentVisible = true, nowMs = hostNowMs)
            }
            else -> return reject(ClaimRejectReason.INVALID_MESSAGE)
        }

        val error = action.error
        if (error != null) return reject(error.toRejectReason())
        lastSeq[player] = message.seq
        state = action.state
        return ClaimDecision(true, state, action.damage)
    }

    private fun reject(reason: ClaimRejectReason) = ClaimDecision(false, state, rejectReason = reason)

    private fun ActionError.toRejectReason(): ClaimRejectReason = when (this) {
        ActionError.EMPTY_AMMO -> ClaimRejectReason.EMPTY_AMMO
        ActionError.RELOADING -> ClaimRejectReason.RELOADING
        ActionError.GRENADE_USED -> ClaimRejectReason.GRENADE_USED
        ActionError.TARGET_NOT_VISIBLE -> ClaimRejectReason.TARGET_NOT_VISIBLE
        else -> ClaimRejectReason.MATCH_NOT_ACTIVE
    }
}
