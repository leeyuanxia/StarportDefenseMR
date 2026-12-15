package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.CosmeticItem
import com.starport.defense.mr.domain.model.PlayerSaveState
import kotlin.random.Random

object CollectionLoot {
    const val MERC_INTERVAL = 20
    const val MERC_AMOUNT = 5

    fun packSize(rarity: Int): Int = when (rarity) {
        7 -> 20
        6 -> 15
        5 -> 10
        4 -> 6
        else -> 4
    }

    fun missing(save: PlayerSaveState, item: CosmeticItem): Int {
        if (CollectionCopies.applies(item)) return CollectionCopies.missing(save, item)
        val stars = StarportCatalog.cosmeticStar(save, item.id).coerceIn(0, 5)
        val needed = (stars until 5).sumOf(StarportCatalog::shardsRequiredForNextStar)
        return (needed - save.cosmeticShards.getOrDefault(item.id, 0).coerceAtLeast(0)).coerceAtLeast(0)
    }

    private val guns by lazy {
        StarportCatalog.activeCosmetics.filter { it.category == CosmeticCategory.GUN }
    }

    val mercenaries by lazy {
        StarportCatalog.activeCosmetics.filter { it.category == CosmeticCategory.MERC }
    }

    data class Part(val item: CosmeticItem, val count: Int)
    data class Draw(
        val save: PlayerSaveState, val parts: List<Part>,
        val converted: Int, val choice: Int, val bonusStones: Int,
        val water: Int, val stones: Int, val materials: Int,
    )

    /** The pack's rarity determines quantity for all three resources and both shard categories. */
    fun draw(save: PlayerSaveState, rarity: Int, rng: Random = Random.Default): Draw {
        val ticket = rng.nextInt(100)
        val amount = packSize(rarity)
        val water = if (ticket < 45) amount else 0
        val stones = if (ticket in 45..74) amount else 0
        val materials = if (ticket in 75..84) amount else 0
        val pool = when (ticket) {
            in 85..94 -> guns
            in 95..99 -> mercenaries
            else -> emptyList()
        }.filterTo(mutableListOf()) { missing(save, it) > 0 }
        var remaining = amount - water - stones - materials
        val parts = mutableListOf<Part>()
        val shards = save.cosmeticShards.toMutableMap()
        // A partial fill only spills into the same category.
        while (remaining > 0 && pool.isNotEmpty()) {
            val item = pool.removeAt(rng.nextInt(pool.size))
            val amount = minOf(missing(save, item), remaining)
            parts += Part(item, amount)
            shards[item.id] = shards.getOrDefault(item.id, 0) + amount
            remaining -= amount
        }
        val progress = save.skinDrawProgress.coerceIn(0, MERC_INTERVAL - 1) + 1
        val reward = if (progress == MERC_INTERVAL) MERC_AMOUNT else 0
        val next = save.copy(cosmeticShards = shards, skinDrawProgress = progress % MERC_INTERVAL)
        val mercRoom = mercenaries.sumOf { missing(next, it) }
        val balance = save.mercChoiceShards.toLong().coerceAtLeast(0) + reward
        val choice = minOf(balance, mercRoom.toLong()).toInt()
        val converted = (remaining + balance - choice).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val bonus = if (rarity >= 4) 1 else 0
        return Draw(
            next.copy(
                mercChoiceShards = choice,
                forgeStones = (next.forgeStones.toLong() + stones).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                wallMaterials = (next.wallMaterials.toLong() + materials).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                potions = (next.potions.toLong() + water + converted + bonus).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            ),
            parts, converted, (choice - save.mercChoiceShards).coerceAtLeast(0), bonus, water, stones, materials,
        )
    }

    /** A player may spend up to five credits on a single eligible mercenary. Keep any change. */
    fun redeem(save: PlayerSaveState, id: String): PlayerSaveState {
        val target = mercenaries.firstOrNull { it.id == id } ?: return save
        val amount = minOf(MERC_AMOUNT, save.mercChoiceShards, missing(save, target))
        if (amount <= 0) return save
        return save.copy(
            mercChoiceShards = save.mercChoiceShards - amount,
            cosmeticShards = save.cosmeticShards + (id to (save.cosmeticShards.getOrDefault(id, 0) + amount)),
        )
    }
}
