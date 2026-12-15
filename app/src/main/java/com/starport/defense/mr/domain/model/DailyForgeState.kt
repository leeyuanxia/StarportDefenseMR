package com.starport.defense.mr.domain.model

/** All counters here belong to exactly one local business day, starting at 04:00. */
data class ForgeDay(
    val dayKey: Long = Long.MIN_VALUE,
    val patrol: Boolean = false,
    val kills: Int = 0,
    val bestWave: Int = 0,
    val elite: Int = 0,
    val trial: Int = 0,
    val maze: Int = 0,
    val endless: Int = 0,
    val completeWaves: Int = 0,
    val claimed: Int = 0,
) {
    val modeCount: Int get() = listOf(elite >= 8, trial >= 6, maze >= 5, endless >= 5).count { it }
    val makeupCount: Int get() = minOf(completeWaves / 8, (2 - modeCount).coerceAtLeast(0))
    val battleDone: Boolean get() = bestWave >= 5 || completeWaves >= 16
    val killsDone: Boolean get() = kills >= 150 || bestWave >= 8 || completeWaves >= 16
    val activity: Int get() {
        val modes = modeCount + makeupCount
        return ((if (patrol) 10 else 0) +
            (if (battleDone) 20 else 0) +
            (if (killsDone) 10 else 0) +
            modes * 20 + (if (modes >= 2) 20 else 0) +
            (if (bestWave >= 10) 10 else 0)).coerceAtMost(100)
    }
}

/** Capture the tier before any first-clear rewards or a midnight rollover can change it. */
data class ForgeBattle(
    val start: ForgeDay,
    val mode: SortieMode,
    val stageId: Int,
    val tier: Int,
    val forgeUnlocked: Boolean,
)

/** Pending entries are the incremental reward, frozen when that threshold was reached. */
data class DailyForgeReward(
    val dayKey: Long,
    val threshold: Int,
    val tier: Int,
    val gold: Int,
    val blueprints: Int,
    val materials: Int,
    val manuals: Int,
    val fragments: Int,
    val points: Int,
    /** Extra compensation only when no skill needs fragments. */
    val potions: Int,
    val forgeUnlocked: Boolean,
    val qualifiesForPlans: Boolean = false,
) {
    // The recorded point increment is 1 / 1 / 2, including before gear forging unlocks.
    // Pending fragment remainders carry zero points, so reselecting a skill never pays twice.
    val guaranteedPotions: Int get() = points * 40
}

data class DailyForgeState(
    val today: ForgeDay = ForgeDay(),
    val battleId: Long = 0L,
    val battle: ForgeBattle? = null,
    val pending: List<DailyForgeReward> = emptyList(),
    val targets: List<String> = emptyList(),
    val forgeBalance: Int = 0,
    val lifetimeForgePoints: Int = 0,
    // Only unclaimed rounds from the retired forge, never earned by new activity.
    val legacyRounds: Int = 0,
    val weekProgress: Map<Long, Int> = emptyMap(),
    val pendingWeeks: Map<Long, Int> = emptyMap(), // Monday epoch day -> tier at 600
    val planDays: Int = 0,
    /** Directed fragments paid per earning day, including any still-open overdue days. */
    val directedByDay: Map<Long, Map<String, Int>> = emptyMap(),
) {
    val dayKey: Long get() = today.dayKey
    val activity: Int get() = today.activity
    val todayClaimed: Int get() = today.claimed
    val completeWaves: Int get() = today.completeWaves
    val makeupCount: Int get() = today.makeupCount
}
