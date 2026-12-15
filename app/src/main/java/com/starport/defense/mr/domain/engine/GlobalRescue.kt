package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.SkillFragmentDrops
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.*
import kotlin.random.Random

/** Each rescue has its own numbered elite prerequisite. Selecting a high stage never unlocks it. */
internal object GlobalRescue {
    val difficulties = 1..15
    const val WAVES = 10
    const val GEM_COUNT = 2
    private const val FRAGMENT_ROLLS = 2

    fun checkpoint(difficulty: Int): Int {
        require(difficulty in difficulties)
        return 1 + (difficulty - 1) * 10
    }

    fun difficultyOf(stageId: Int): Int? =
        if (stageId in 1..141 step 10) (stageId - 1) / 10 + 1 else null

    fun canChallengeElite(save: PlayerSaveState, stageId: Int): Boolean =
        difficultyOf(stageId) != null && (save.stageStars[stageId] ?: 0) > 0

    fun unlocked(save: PlayerSaveState, difficulty: Int): Boolean {
        if (difficulty !in difficulties) return false
        val id = checkpoint(difficulty)
        return canChallengeElite(save, id) && id in save.eliteClearedStages
    }

    /** Rescue awards the next tier. Clearing the final stage opens T17 in the final rescue. */
    fun tierForDifficulty(save: PlayerSaveState, difficulty: Int): Int {
        require(difficulty in difficulties)
        return if (difficulty == difficulties.last && (save.stageStars[150] ?: 0) > 0)
            GearForging.MAX_TIER else difficulty + 1
    }

    fun stoneCount(difficulty: Int) = 2 + difficulty
    fun fragmentCount(save: PlayerSaveState, difficulty: Int): Int =
        SkillFragmentDrops.count(save, FRAGMENT_ROLLS, difficulty)

    /** Independent draws. Yellow is the game's R5 传说 tier. */
    fun gemRarity(ticket: Int): Int = when (ticket) {
        in 0..599 -> 1
        in 600..899 -> 2
        in 900..998 -> 3
        999 -> 5
        else -> error("Invalid rescue gem ticket")
    }

    data class Receipt(
        val save: PlayerSaveState,
        val gear: EquipSlot? = null,
        val gearTier: Int = 0,
        val opened: Int? = null,
        val fragments: Map<String, Int> = emptyMap(),
        val gems: List<GemItem> = emptyList(),
        val stones: Int = 0,
    ) {
        val gearLabel: String? get() = gear?.let { "${gearTier}阶${it.displayName}×1" }
    }

    /**
     * Consume the same battle receipt as daily progress. This uses the stage captured on start,
     * never the mutable lobby selection. Campaign and elite keep their regular rewards in the VM.
     */
    fun finish(
        save: PlayerSaveState, battleId: Long, result: BattleResultSummary, practice: Boolean,
        rng: Random = Random.Default,
    ): Receipt {
        val run = save.dailyForge.battle ?: return Receipt(save)
        if (result.isCoop || battleId <= 0 || battleId != save.dailyForge.battleId) return Receipt(save)
        val daily = DailyForge.finishBattle(save, battleId, result)
        if (!result.victory || practice || run.stageId !in 1..150) return Receipt(daily)
        val stage = run.stageId
        val difficulty = difficultyOf(stage)
        if (run.mode == SortieMode.ELITE) {
            if (difficulty == null || !canChallengeElite(save, stage) || stage in save.eliteClearedStages ||
                result.reachedWave < RewardRules.ELITE_WAVES) return Receipt(daily)
            return Receipt(daily.copy(eliteClearedStages = daily.eliteClearedStages + stage), opened = difficulty)
        }
        if (run.mode != SortieMode.RESCUE || difficulty == null || !unlocked(save, difficulty) ||
            result.reachedWave < WAVES) return Receipt(daily)
        val slot = EquipSlot.entries.random(rng)
        val tier = tierForDifficulty(save, difficulty)
        val gems = List(GEM_COUNT) { index ->
            StarportCatalog.rollGem(gemRarity(rng.nextInt(1000)), uid = "rescue_${battleId}_$index", rng = rng)
        }
        val fragments = SkillFragmentDrops.roll(save, FRAGMENT_ROLLS, rng = rng, dropTier = difficulty)
        val stones = stoneCount(difficulty)
        val next = GearForging.addGear(daily, slot, tier).copy(
            rescueCleared = daily.rescueCleared + difficulty,
            forgeStones = (daily.forgeStones.toLong() + stones).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            skillFragments = SkillFragmentDrops.add(daily.skillFragments, fragments),
            gemBag = daily.gemBag + gems,
        )
        return Receipt(next, slot, tier, fragments = fragments, gems = gems, stones = next.forgeStones - daily.forgeStones)
    }
}
