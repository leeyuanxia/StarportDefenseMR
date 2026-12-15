package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.model.EnemyTier

/** Solo campaign bands specify absolute spawn HP. Other modes and legacy controls use multipliers. */
data class CampaignHp @JvmOverloads constructor(
    val normal: Float, val elite: Float, val boss: Float, val fixed: Boolean = false,
) {
    init {
        require(normal.isFinite() && normal > 0f && elite.isFinite() && elite > 0f &&
            boss.isFinite() && boss > 0f)
    }

    fun forTier(tier: EnemyTier): Float = when (tier) {
        EnemyTier.NORMAL -> normal
        EnemyTier.ELITE -> elite
        EnemyTier.BOSS -> boss
    }

    /** Normal is the first-wave baseline. Timed elites and bosses keep a full, fixed bar. */
    fun spawnHp(tier: EnemyTier, wave: Int): Float =
        if (fixed && tier == EnemyTier.NORMAL) normal * ((wave.coerceIn(1, 20) + 9) / 10f)
        else forTier(tier)

    fun scaledBy(m: CampaignHp): CampaignHp =
        copy(normal = normal * m.normal, elite = elite * m.elite, boss = boss * m.boss)

    companion object {
        val STANDARD = CampaignHp(1f, 1f, 1f)

        // First-wave HP, calibrated offline in five-stage bands. No per-account scaling.
        // The 1,000 planned minions span 2,318.6 first-wave HP equivalents.
        private val minions = floatArrayOf(
            115f, 410f, 1_120f, 2_450f, 4_900f,  // 1–25
            9_000f, 16_800f, 27_000f, 48_500f, 67_000f,  // 26–50
            91_500f, 118_000f, 177_000f, 245_000f, 315_000f,  // 51–75
            404_000f, 490_000f, 650_000f, 815_000f, 1_660_000f,  // 76–100
            3_930_000f, 8_400_000f, 20_000_000f, 44_000_000f, 108_000_000f,  // 101–125
            236_000_000f, 422_000_000f, 684_000_000f, 1_030_000_000f, 1_950_000_000f,  // 126–150
        )

        // Per enemy, including both bosses on dual-boss maps. In a one-elite, one-boss
        // encounter this leaves about 97% of the planned health on the regular waves.
        private val campaign = minions.map { normal ->
            CampaignHp(normal, normal * 20f, normal * 42f, fixed = true)
        }

        fun minionAttackScale(wave: Int): Float = (wave.coerceIn(1, 5) + 5) / 10f

        fun forStage(id: Int): CampaignHp = campaign[(id.coerceIn(1, campaign.size * 5) - 1) / 5]

        // Only primary campaign strikes call this, after the normal enemy attack calculation.
        internal fun breachPressure(stage: Int): Float =
            1f + ((stage - 105) / 41f).coerceIn(0f, 1f) * .64f

        // Sustained fire is earned by holding the last wave. It never changes percent-hit caps,
        // healing, teleport, execution or the 30-minute siege clock.
        internal fun sustainedFire(seconds: Float): Int = when {
            seconds < 900f -> 1
            else -> 2 + ((seconds - 900f) / 60f).toInt().coerceAtMost(14)
        }
    }
}
