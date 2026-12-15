package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.EquipSlotState
import com.starport.defense.mr.domain.model.PlayerSaveState

/** Spare gear is separate from equipped items. All inventory changes are atomic. */
object GearForging {
    const val MAX_TIER = 17
    const val MAX_RARITY = EquipSlotState.MAX_RARITY

    fun addGear(save: PlayerSaveState, slot: EquipSlot, tier: Int): PlayerSaveState {
        if (tier !in 1..MAX_TIER) return save
        val stock = save.spareGear[slot].orEmpty()
        val count = stock[tier] ?: 0
        if (count !in 0 until Int.MAX_VALUE) return save
        return save.copy(spareGear = save.spareGear + (slot to (stock + (tier to count + 1))))
    }

    // Indexed by current grade. Six upgrades cost 500 stones per slot.
    private val stonePrice = intArrayOf(0, 4, 12, 32, 72, 140, 240)
    fun upgradeCost(slot: EquipSlotState): Int = stonePrice.getOrNull(slot.grade) ?: 0

    fun upgradeBlockReason(save: PlayerSaveState, slot: EquipSlot): String? {
        val item = save.equipSlots[slot] ?: return "尚未装备${slot.displayName}"
        val cost = upgradeCost(item)
        return when {
            cost == 0 -> "装备已达最高品级"
            save.forgeStones < cost -> "还需 ${cost - save.forgeStones} 枚锻造石"
            else -> null
        }
    }

    fun upgrade(save: PlayerSaveState, slot: EquipSlot): PlayerSaveState {
        if (upgradeBlockReason(save, slot) != null) return save
        val item = save.equipSlots.getValue(slot)
        return save.copy(
            equipSlots = save.equipSlots + (slot to item.copy(rarity = item.grade + 1)),
            forgeStones = save.forgeStones - upgradeCost(item),
        )
    }

    fun equipBlockReason(save: PlayerSaveState, slot: EquipSlot, tier: Int): String? {
        val current = save.equipSlots[slot]?.tier ?: return "尚未装备${slot.displayName}"
        val stock = save.spareGear[slot].orEmpty()
        return when {
            current !in 1..MAX_TIER || tier !in 1..MAX_TIER -> "装备等阶无效"
            tier <= current -> "请选择更高阶的${slot.displayName}"
            (stock[tier] ?: 0) <= 0 -> "未持有 ${tier} 阶${slot.displayName}"
            (stock[current] ?: 0) !in 0 until Int.MAX_VALUE -> "备件库存已满"
            else -> null
        }
    }

    /** Level and grade belong to the slot. Swap the tier directly, returning the old piece to stock. */
    fun equip(save: PlayerSaveState, slot: EquipSlot, tier: Int): PlayerSaveState {
        if (equipBlockReason(save, slot, tier) != null) return save
        val item = save.equipSlots.getValue(slot)
        val swapped = save.copy(
            equipSlots = save.equipSlots + (slot to item.copy(tier = tier)),
            spareGear = removeSpares(save, slot, tier, 1),
        )
        return addGear(swapped, slot, item.tier)
    }

    fun salvageValue(tier: Int): Int = if (tier in 1..MAX_TIER) tier else 0

    fun salvage(save: PlayerSaveState, slot: EquipSlot, tier: Int, count: Int = 1): PlayerSaveState {
        if (tier !in 1..MAX_TIER || count !in 1..(save.spareGear[slot]?.get(tier) ?: 0)) return save
        val balance = save.forgeStones + count.toLong() * salvageValue(tier)
        if (balance !in 0L..Int.MAX_VALUE.toLong()) return save
        return save.copy(spareGear = removeSpares(save, slot, tier, count), forgeStones = balance.toInt())
    }

    private fun removeSpares(
        save: PlayerSaveState, slot: EquipSlot, tier: Int, count: Int,
    ): Map<EquipSlot, Map<Int, Int>> {
        val stock = save.spareGear.getValue(slot)
        val remaining = stock.getValue(tier) - count
        val next = if (remaining == 0) stock - tier else stock + (tier to remaining)
        return if (next.isEmpty()) save.spareGear - slot else save.spareGear + (slot to next)
    }
}
