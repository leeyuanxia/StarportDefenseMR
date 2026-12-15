package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.GemRollTier
import com.starport.defense.mr.domain.model.GemItem

/** A view of physical gems AFTER the slot and status filters. Never pass an entire stack to an action. */
internal class GemStack(val members: List<OwnedGem>) {
    val key = members.first().key
    val count = members.size
    val locks = members.count { it.gem.locked }
    val active = members.any { it.equippedAt != null }
    val used = members.count { it.positions.isNotEmpty() }
    val washable = members.filter { it.washable }
    val worn = members.firstOrNull { it.positions.isNotEmpty() }
    val inspectFirst = washable.firstOrNull() ?: members.firstOrNull { it.positions.isEmpty() && !it.gem.locked }
        ?: members.first()

    /** A worn stone may route to an unlocked spare via the explicit 洗练备用 action.
     * Selecting a locked bag stone must never silently consume a different one. */
    fun refineTarget(selected: OwnedGem): OwnedGem? = when {
        selected !in members -> null
        selected.washable -> selected
        selected.positions.isNotEmpty() -> washable.firstOrNull()
        else -> null
    }

    fun indexOf(key: String?): Int =
        if (key == null) 0 else members.indexOfFirst { it.key == key }.coerceAtLeast(0)

    fun adjacent(index: Int, delta: Int): OwnedGem = members[(index + delta + count) % count]
}

// A spare may bypass the warning only when it would stack with a different equipped gem.
internal data class GemStackKey(
    val slot: EquipSlot,
    val rarity: Int,
    val affix: String,
    val value: Float,
    val secondary: Float,
    val tier: GemRollTier,
    val core: Boolean,
)

internal fun GemItem.stackKey() = GemStackKey(slot, rarity, affixKey, value, secondaryValue, rollTier, isCore)

internal class GemStacks(items: List<OwnedGem>) {
    val groups = items.groupBy { it.gem.stackKey() }.values.map { group ->
        // Select a spare first. Locking a member must not reorder a stack.
        GemStack(group.sortedBy { item ->
            when {
                item.gem.uid.isBlank() -> 3
                item.positions.isEmpty() -> 0
                item.equippedAt == null -> 1
                else -> 2
            }
        })
    }
    private val representatives = groups.map { it.members.first() }

    /** Keep the selected physical gem in focus even when rerolling moves it to a different stack. */
    inner class Page(requested: Int, size: Int, followKey: String?) {
        private val anchor = if (followKey == null) null else groups.firstOrNull { stack ->
            stack.members.any { it.key == followKey }
        }
        private val page = GemInventory.Page(representatives, requested, size, anchor?.key)
        val index = page.index
        val last = page.last
        val visible = groups.subList(index * size, index * size + page.visible.size)
        val selected = anchor ?: visible.firstOrNull()
        val memberIndex = selected?.indexOf(followKey) ?: 0
    }
}
