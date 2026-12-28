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

    fun shoot(
        state: PracticeState,
        zone: HitZone,
        weapon: WeaponProfile
    ): ShotResult {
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
