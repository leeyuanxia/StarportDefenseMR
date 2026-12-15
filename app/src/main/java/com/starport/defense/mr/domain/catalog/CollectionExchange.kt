package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.CosmeticItem
import com.starport.defense.mr.domain.model.PlayerSaveState
import kotlin.random.Random

/** The redeemed group keeps fixed odds even when some entries are complete. */
object CollectionExchange {
    data class Open(val save: PlayerSaveState, val item: CosmeticItem, val converted: Int, val message: String)

    fun available(save: PlayerSaveState, box: CollectionBoxes.Box): Boolean =
        box.items.any { CollectionCopies.missing(save, it) > 0 }

    fun exchange(save: PlayerSaveState, boxId: String, rng: Random = Random.Default): Open? {
        val box = CollectionBoxes.boxes.firstOrNull { it.id == boxId } ?: return null
        if (save.redCrystals < box.cost || !available(save, box)) return null
        val item = CollectionBoxes.pick(box, rng)
        val next = CollectionCopies.grant(save, item).copy(redCrystals = save.redCrystals - box.cost)
        val excess = next.universalStarCores - save.universalStarCores
        val status = when {
            excess > 0 -> "同款已足，转为通用升星晶核 ×$excess"
            next.cosmeticStars != save.cosmeticStars -> "已解锁 1★"
            StarportCatalog.cosmeticStar(next, item.id) == 0 -> "整件入库，满足前置后可解锁"
            else -> "整件 +1，可用于升星"
        }
        return Open(next, item, excess, "${item.name} · $status")
    }
}
