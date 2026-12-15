package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.CosmeticItem
import com.starport.defense.mr.domain.model.PlayerSaveState

/** Copies in the bag exclude the one already spent to unlock each collectible. */
object CollectionCopies {
    fun applies(item: CosmeticItem): Boolean =
        item.category == CosmeticCategory.COMMANDER || item.category == CosmeticCategory.CORE ||
            item.category == CosmeticCategory.WALL

    fun need(star: Int): Int = if (star in 0..4) 1 else 0

    private fun capacity(save: PlayerSaveState, id: String): Int =
        5 - StarportCatalog.cosmeticStar(save, id).coerceIn(0, 5)

    fun missing(save: PlayerSaveState, item: CosmeticItem): Int {
        if (!applies(item)) return 0
        return (capacity(save, item.id) - save.cosmeticCopies.getOrDefault(item.id, 0).coerceAtLeast(0))
            .coerceAtLeast(0)
    }

    fun grant(save: PlayerSaveState, item: CosmeticItem): PlayerSaveState {
        if (!applies(item)) return save
        val id = item.id
        val owned = save.cosmeticCopies.getOrDefault(id, 0).coerceAtLeast(0)
        // A previously banked piece (including a locked prism) waits for manual activation.
        if (owned == 0 && StarportCatalog.cosmeticStar(save, id) == 0 &&
            StarportCatalog.prismaticBlockers(save, id).isEmpty()
        ) return save.copy(cosmeticStars = save.cosmeticStars + (id to 1))
        if (owned >= capacity(save, id)) {
            return save.copy(universalStarCores = addCores(save.universalStarCores, 1L))
        }
        return save.copy(cosmeticCopies = save.cosmeticCopies + (id to owned + 1))
    }

    /** Only the absence of a matching piece permits substituting a confirmed universal core. */
    fun canSubstitute(save: PlayerSaveState, item: CosmeticItem): Boolean =
        applies(item) && save.universalStarCores > 0 &&
            StarportCatalog.cosmeticStar(save, item.id) in 1..4 &&
            save.cosmeticCopies.getOrDefault(item.id, 0) <= 0 &&
            StarportCatalog.prismaticBlockers(save, item.id).isEmpty()

    internal fun spend(save: PlayerSaveState, item: CosmeticItem, confirmCore: Boolean): PlayerSaveState {
        val id = item.id
        val star = StarportCatalog.cosmeticStar(save, id)
        if (!applies(item) || star !in 0..4 || StarportCatalog.prismaticBlockers(save, id).isNotEmpty()) return save
        val owned = save.cosmeticCopies.getOrDefault(id, 0)
        val stars = save.cosmeticStars + (id to star + 1)
        return when {
            owned > 0 -> save.copy(
                cosmeticStars = stars,
                cosmeticCopies = if (owned == 1) save.cosmeticCopies - id else save.cosmeticCopies + (id to owned - 1),
            )
            confirmCore && canSubstitute(save, item) ->
                save.copy(cosmeticStars = stars, universalStarCores = save.universalStarCores - 1)
            else -> save
        }
    }

    /** Convert the former 10 / 15 / 25 / 40 / 60 ladder from the current rank, rounding
     * partial progress up. Excess beyond 5★ uses the last price. Never grant a star on load. */
    private fun fromShards(start: Int, amount: Int): Int {
        var remaining = amount.coerceAtLeast(0)
        var pieces = 0
        for (star in start.coerceIn(0, 5) until 5) {
            if (remaining <= 0) return pieces
            remaining -= StarportCatalog.shardsRequiredForNextStar(star)
            pieces++
        }
        if (remaining > 0) pieces += 1 + (remaining - 1) / StarportCatalog.shardsRequiredForNextStar(4)
        return pieces
    }

    private fun addCores(stock: Int, extra: Long): Int =
        (stock.coerceAtLeast(0) + extra).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    /** Migrated shard keys are removed, so reloading the same profile cannot pay twice. */
    fun migrate(save: PlayerSaveState): PlayerSaveState {
        val shards = save.cosmeticShards
        val pieces = save.cosmeticCopies
        var converted: MutableMap<String, Int>? = null
        var retained: MutableMap<String, Int>? = null
        var extra = 0L
        for (id in shards.keys + pieces.keys) {
            val item = StarportCatalog.cosmeticOrNull(id) ?: continue
            if (!applies(item)) continue
            val room = capacity(save, id)
            val held = pieces.getOrDefault(id, 0)
            if (id !in shards && held in 0..room) continue
            if (id in shards) {
                if (retained == null) retained = shards.toMutableMap()
                retained.remove(id)
            }
            val count = held.coerceAtLeast(0).toLong() + fromShards(5 - room, shards.getOrDefault(id, 0))
            extra += (count - room).coerceAtLeast(0L)
            if (converted == null) converted = pieces.toMutableMap()
            if (count == 0L || room == 0) converted.remove(id) else converted[id] = count.coerceAtMost(room.toLong()).toInt()
        }
        return if (converted == null) save else save.copy(
            cosmeticShards = retained ?: shards,
            cosmeticCopies = converted,
            universalStarCores = addCores(save.universalStarCores, extra),
        )
    }
}
