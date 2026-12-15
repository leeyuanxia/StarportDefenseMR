package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.*
import kotlin.random.Random

/** Progress uses the business date of the activity, independent of when its chest is opened. */
object WeeklyActivity {
    const val TARGET = 600
    const val TICKETS = 120
    const val DAILY_GUN_FRAGMENTS = 2
    const val GUN_FRAGMENTS = 10
    private const val LEGACY_TICKETS = 100

    fun weekOf(day: Long): Long =
        if (day == Long.MIN_VALUE) day else day - Math.floorMod(day + 3L, 7L)

    fun progress(save: PlayerSaveState): Int = with(save.dailyForge) {
        weekProgress[weekOf(dayKey)] ?: today.activity
    }

    fun claimed(save: PlayerSaveState): Boolean = with(save.dailyForge) {
        progress(save) >= TARGET && weekOf(dayKey) !in pendingWeeks
    }

    fun readyCount(save: PlayerSaveState): Int = with(save.dailyForge) {
        pendingWeeks.size + if (legacyRounds > 0) 1 else 0
    }

    fun record(d: DailyForgeState, before: ForgeDay, after: ForgeDay, tier: Int): DailyForgeState {
        val week = weekOf(before.dayKey)
        val previous = d.weekProgress[week] ?: before.activity
        val total = (previous + (after.activity - before.activity).coerceAtLeast(0)).coerceAtMost(TARGET)
        val earned = previous < TARGET && total == TARGET
        val progress = when {
            week != weekOf(d.dayKey) -> d.weekProgress - week // last battle of the old week
            total == previous -> d.weekProgress
            else -> d.weekProgress + (week to total)
        }
        return d.copy(
            weekProgress = progress,
            pendingWeeks = if (earned) d.pendingWeeks + (week to tier.coerceIn(1, 15)) else d.pendingWeeks,
        )
    }

    fun gemRarity(tier: Int, weekly: Boolean): Int {
        val rarity = when {
            tier >= 9 -> 5
            tier >= 6 -> 4
            tier >= 3 -> 3
            else -> 2
        }
        return if (weekly) rarity + 1 else rarity
    }

    data class Receipt(
        val save: PlayerSaveState,
        val detail: String,
        val walls: List<CosmeticItem> = emptyList(),
    )

    private fun gem(save: PlayerSaveState, tier: Int, weekly: Boolean, id: String, rng: Random): PlayerSaveState {
        val reward = StarportCatalog.rollGem(gemRarity(tier, weekly), uid = id, rng = rng)
        val bag = save.gemBag + reward
        return save.copy(gemBag = bag, mergeableBagGems = bag.size)
    }

    private val guns by lazy { StarportCatalog.activeCosmetics.filter { it.category == CosmeticCategory.GUN } }

    /** Fill a random incomplete item, spilling the excess into another eligible skin. */
    private fun gun(save: PlayerSaveState, amount: Int, rng: Random): PlayerSaveState {
        val pool = guns.filterTo(mutableListOf()) { CollectionLoot.missing(save, it) > 0 }
        val shards = save.cosmeticShards.toMutableMap()
        var remaining = amount
        while (remaining > 0 && pool.isNotEmpty()) {
            val item = pool.removeAt(rng.nextInt(pool.size))
            val count = minOf(remaining, CollectionLoot.missing(save, item))
            shards[item.id] = (shards[item.id] ?: 0) + count
            remaining -= count
        }
        return save.copy(cosmeticShards = shards,
            potions = (save.potions.toLong() + remaining).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    }

    fun gunGains(before: PlayerSaveState, after: PlayerSaveState): Map<String, Int> = buildMap {
        for (gun in guns) {
            val count = (after.cosmeticShards[gun.id] ?: 0) - (before.cosmeticShards[gun.id] ?: 0)
            if (count > 0) put(gun.id, count)
        }
    }

    private fun receipt(before: PlayerSaveState, after: PlayerSaveState, walls: List<CosmeticItem> = emptyList()): Receipt {
        val detail = buildList {
            val tickets = after.treasureTickets - before.treasureTickets
            if (tickets > 0) add("宝藏券 +$tickets")
            if (walls.isNotEmpty()) add(if (walls.size == 1) walls.first().name else "黄色城墙 ×${walls.size}")
            val cores = after.universalStarCores - before.universalStarCores
            if (cores > 0) add("溢出转通用升星晶核 ×$cores")
            val fragments = gunGains(before, after).values.sum()
            if (fragments > 0) add("枪械碎片 ×$fragments")
            val potions = after.potions - before.potions
            if (potions > 0) add("洗练水 +$potions")
            val gems = after.gemBag.size - before.gemBag.size
            if (gems > 0) add(if (gems == 1) "宝石 · ${after.gemBag.last().displayLabel}" else "宝石 ×$gems")
        }
        return Receipt(after, detail.joinToString(" · "), walls)
    }

    fun dailyExtras(save: PlayerSaveState, rewards: List<DailyForgeReward>): Receipt {
        var result = save
        for (r in rewards) {
            if (r.points <= 0) continue
            val rng = Random("${save.userId}:day:${r.dayKey}:${r.threshold}".hashCode())
            result = when (r.threshold) {
                60 -> gun(result, DAILY_GUN_FRAGMENTS, rng)
                100 -> gem(result, r.tier, false, "activity_day_${r.dayKey}", rng)
                else -> result
            }
        }
        return receipt(save, result)
    }

    fun claim(
        save: PlayerSaveState, now: Long = System.currentTimeMillis() / 1000L, rng: Random = Random.Default,
    ): Receipt {
        val current = DailyForge.refresh(save, now)
        val d = current.dailyForge
        if (readyCount(current) == 0) return Receipt(current, if (claimed(current)) "本周奖励已领取" else "周活跃尚未达标")
        // Limit catch-up work per click, including malformed old saves with very large counters.
        val legacy = d.legacyRounds.coerceIn(0, 50)
        val tickets = d.pendingWeeks.size.toLong() * TICKETS + legacy * LEGACY_TICKETS
        if (tickets + current.treasureTickets > Int.MAX_VALUE) return Receipt(current, "宝藏券已达上限，奖励已保留")
        val walls = mutableListOf<CosmeticItem>()
        var result = current
        for ((week, tier) in d.pendingWeeks.toSortedMap()) {
            val wall = CollectionBoxes.yellowWalls.random(rng)
            walls += wall
            result = CollectionCopies.grant(result, wall)
            result = gun(result, GUN_FRAGMENTS, rng)
            result = gem(result, tier, true, "activity_week_$week", rng)
        }
        repeat(legacy) { i ->
            result = gem(result, StarportCatalog.sideModeTier(current), true, "legacy_forge_${d.legacyRounds - i}", rng)
        }
        result = result.copy(
            treasureTickets = current.treasureTickets + tickets.toInt(),
            dailyForge = d.copy(pendingWeeks = emptyMap(), legacyRounds = d.legacyRounds - legacy),
        )
        return receipt(current, result, walls)
    }
}
