package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.catalog.SkillFragmentDrops
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.CollectionLoot
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.CosmeticItem
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.PlayerSaveState

/** The same amounts drive the lobby previews and the actual local payouts. */
internal object RewardRules {
    const val ELITE_WAVES = 16
    const val MAZE_WAVES = 10
    const val MAZE_COINS = 120
    const val MAZE_SHOP_PRICE = 80
    const val ENDLESS_FIRST_WAVE = 3
    const val ENDLESS_FIRST_DIAMONDS = 15
    const val ENDLESS_STEP_WAVES = 5
    const val ENDLESS_STEP_DIAMONDS = 35

    fun endlessDiamonds(wave: Int): Int =
        wave / ENDLESS_STEP_WAVES * ENDLESS_STEP_DIAMONDS +
            if (wave >= ENDLESS_FIRST_WAVE) ENDLESS_FIRST_DIAMONDS else 0

    fun firstClearDiamonds(stageId: Int): Int = when (stageId) {
        in 1..50 -> 250
        in 51..100 -> 450
        in 101..150 -> 700
        else -> 0
    }

    fun repeatDiamonds(tier: Int, stars: Int) = 30 + 5 * (tier.coerceIn(1, 15) - 1) - 5 * (3 - stars.coerceIn(1, 3))
    fun repeatStones(tier: Int) = 1 + (tier.coerceIn(1, 15) - 1) / 5
    fun campaignForgeStones(stage: Int, first: Boolean) =
        (if (first && stage in 91..150) 10 else 0) + (if (stage == 150) 12 else 0)

    // First elite wins retain their original roll. Repeat rolls account for 3:1 synthesis.
    fun eliteGem(tier: Int, first: Boolean, roll: Float): Int = when {
        tier <= 2 -> 3
        first && tier <= 5 -> if (roll < .30f) 5 else 4
        first && tier <= 8 -> 5
        first -> if (roll < .22f) 6 else 5
        tier <= 5 -> if (roll < .30f) 4 else 3
        tier <= 8 -> if (roll < .12f) 5 else 4
        tier <= 11 -> when { roll < .01f -> 6; roll < .13f -> 5; else -> 4 }
        tier <= 14 -> when { roll < .02f -> 6; roll < .17f -> 5; else -> 4 }
        else -> when { roll < .03f -> 6; roll < .21f -> 5; else -> 4 }
    }

    fun stageGem(stage: Int, first: Boolean, roll: Float) = when {
        stage < 7 -> 2
        stage < 35 -> 3
        stage < 75 -> 4
        roll < when { first -> .25f; stage <= 100 -> .08f; stage <= 125 -> .10f; else -> .12f } -> 5
        else -> 4
    }

    fun endlessGem(tier: Int, wave: Int, roll: Float): Int = when {
        tier <= 2 -> 3
        wave < 10 -> 3
        tier <= 5 || wave < 20 -> 4
        roll < (if (tier < 9) .10f else .20f) -> 5
        else -> 4
    }

    fun quickGem(tier: Int, roll: Float): Int {
        val base = (2 + tier / 3).coerceAtMost(4)
        val chance = when { tier < 6 -> .30f; tier < 9 -> .05f; else -> .08f }
        return if (roll < chance) base + 1 else base
    }

    fun campaignVictoryGold(stageId: Int) = 2800 + 900 * stageId
    fun campaignVictoryBlueprints(tier: Int) = 5 + tier / 2
    fun victoryManuals(tier: Int) = 3 + tier / 3
    fun skillFragmentCount(save: PlayerSaveState, manuals: Int, dropTier: Int = StarportCatalog.sideModeTier(save)) =
        SkillFragmentDrops.count(save, manuals, dropTier)
    fun eliteBonusPotions(tier: Int) = if (tier >= 5) 1 else 0
    fun mazeBossBonusPotions(tier: Int) = 3 + tier / 3

    val trialElements = listOf(ElementType.FIRE, ElementType.ICE, ElementType.ELECTRIC, ElementType.WIND)

    data class Trial(val manuals: Int, val potions: Int)

    fun trial(element: ElementType, tier: Int): Trial {
        require(element in trialElements) { "Unsupported trial element: $element" }
        return Trial(manuals = victoryManuals(tier) + 9 + tier, potions = 1)
    }

    fun acceptsBrilliantKey(bannerId: String) = bannerId == "gem" || bannerId == "skin"

    data class ChestRoll(val rarity: Int, val pityLegendary: Int, val pityMythic: Int)

    fun counters(save: PlayerSaveState, banner: String): Pair<Int, Int> =
        save.chestPity[banner] ?: if (save.chestPity.isEmpty()) {
            // Old saves bring the shared balance to the first pool the player chooses.
            save.pityLegendary to save.pityMythic
        } else 0 to 0

    fun pullChest(pityLegendary: Int, pityMythic: Int, brilliant: Boolean, gem: Boolean = false, roll: () -> Float): ChestRoll {
        val legendary = pityLegendary + 1
        val redEligible = !gem || brilliant
        val mythic = if (redEligible) pityMythic + 1 else pityMythic
        val floor = when {
            redEligible && mythic >= StarportCatalog.PITY_MYTHIC_THRESHOLD -> 6
            legendary >= StarportCatalog.PITY_LEGENDARY_THRESHOLD -> 5
            else -> 1
        }
        val natural = if (gem) StarportCatalog.rollGemChest(brilliant, roll()) else StarportCatalog.rollChestRarity(brilliant, roll())
        val rarity = maxOf(floor, natural)
        return ChestRoll(rarity, if (rarity >= 5) 0 else legendary, if (rarity >= 6) 0 else mythic)
    }

    const val TICKET_ID = "treasure_tickets"
    const val TICKETS_PER_PICK = 50
    const val GUN_SHARDS_PER_PICK = 10
    class MilestoneTarget(val item: CosmeticItem) {
        val id = item.id
        val category = item.category
        val name = item.name
        val assetPath = item.assetPath
        val unit = GUN_SHARDS_PER_PICK
    }

    val milestoneTargets by lazy {
        StarportCatalog.activeCosmetics.filter { it.category == CosmeticCategory.GUN }.map(::MilestoneTarget)
    }
    private val milestonesById by lazy { milestoneTargets.associateBy { it.id } }
    /** Stop once the stock covers all remaining stars. Keep unopened boxes for another choice. */
    fun milestoneUnit(id: String) = milestonesById[id]?.unit ?: 0

    fun milestoneBoxLimit(save: PlayerSaveState, id: String): Int {
        if (id == TICKET_ID) {
            val room = (Int.MAX_VALUE - save.treasureTickets.coerceAtLeast(0)) / TICKETS_PER_PICK
            return minOf(room, StarportCatalog.milestoneStages.size)
        }
        val target = milestonesById[id] ?: return 0
        val unit = target.unit
        return (CollectionLoot.missing(save, target.item) + unit - 1) / unit
    }

    fun shardProgress(save: PlayerSaveState, id: String, gained: Int): String {
        val stars = StarportCatalog.cosmeticStar(save, id)
        if (stars >= 5) return "已满 5★"
        val owned = (save.cosmeticShards[id] ?: 0) + gained
        val target = if (stars == 0) "解锁" else "升至${stars + 1}★"
        return "$target · 碎片 $owned/${StarportCatalog.shardsRequiredForNextStar(stars)}"
    }

    const val PATROL_MIN_SEC = 6 * 60
    const val PATROL_CAP_SEC = 12 * 3600

    data class PatrolGoods(val gold: Int, val gems: Int, val manuals: Int, val materials: Int) {
        operator fun plus(other: PatrolGoods) = PatrolGoods(
            gold + other.gold, gems + other.gems, manuals + other.manuals, materials + other.materials,
        )
        operator fun minus(other: PatrolGoods) = PatrolGoods(
            gold - other.gold, gems - other.gems, manuals - other.manuals, materials - other.materials,
        )
    }

    data class Patrol(val elapsedSec: Int, val nextCycleSec: Int, val goods: PatrolGoods) {
        val ready get() = elapsedSec >= PATROL_MIN_SEC
    }

    fun quickPatrol(tier: Int) = PatrolGoods(4800 + tier * 1400, 3, 6 + tier, 5 + tier)

    private val emptyPatrol = PatrolGoods(0, 0, 0, 0)

    // Apply the minimum amounts once per 12 hours of credited patrol time.
    // All rates use integer seconds so rounding cannot be exploited by splitting claims.
    private fun accrued(sec: Int): PatrolGoods {
        if (sec < PATROL_MIN_SEC) return emptyPatrol
        return PatrolGoods(
            gold = (sec * 1450 / 3600).coerceAtLeast(200),
            gems = (sec / 3600).coerceIn(1, 6),
            manuals = (sec / 1800).coerceAtLeast(1),
            materials = (sec / 2400).coerceAtLeast(2),
        )
    }

    fun patrol(save: PlayerSaveState, nowEpochSec: Long): Patrol {
        val elapsed = (nowEpochSec - save.patrolStartEpochSec).coerceIn(0L, PATROL_CAP_SEC.toLong()).toInt()
        val paid = save.patrolClaimedCycleSec.takeIf { it in 0 until PATROL_CAP_SEC } ?: 0
        if (elapsed < PATROL_MIN_SEC) return Patrol(elapsed, paid, emptyPatrol)
        val end = paid + elapsed
        val total = if (end >= PATROL_CAP_SEC) {
            accrued(PATROL_CAP_SEC) + accrued(end - PATROL_CAP_SEC)
        } else {
            accrued(end)
        }
        return Patrol(elapsed, end % PATROL_CAP_SEC, total - accrued(paid))
    }
}
