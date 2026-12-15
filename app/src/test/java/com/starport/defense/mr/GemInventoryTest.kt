package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.GemFilter
import com.starport.defense.mr.domain.catalog.GemInventory
import com.starport.defense.mr.domain.catalog.GemPosition
import com.starport.defense.mr.domain.catalog.GemSynthesis
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.GemItem
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.junit.Assert.*
import org.junit.Test

class GemInventoryTest {
    private val helmet = EquipSlot.HELMET
    private fun gem(uid: String, slot: EquipSlot = helmet) =
        GemItem(uid, slot, 4, 2, "test_normal", "增伤", "伤害 +1%", 1f)

    @Test fun sameUidCountsOnceWithItsActivePositionAndAnyLock() {
        val shared = gem("shared")
        val save = PlayerSaveState(
            activePreset = 1,
            gemPresets = listOf(
                mapOf(helmet to listOf(shared.copy(locked = true), gem("reserved").copy(affixKey = "reserved"))),
                mapOf(helmet to listOf(gem("current").copy(affixKey = "current"), shared.copy(rarity = 5))),
            ),
            gemBag = listOf(shared, gem("spare"), gem("spare")),
        )
        val all = GemInventory.collect(save)
        assertEquals(4, all.size)
        val sharedEntry = all.first()
        assertEquals(5, sharedEntry.gem.rarity)
        assertEquals(GemPosition(1, helmet, 1), sharedEntry.equippedAt)
        assertEquals(2, sharedEntry.positions.size)
        fun ids(filter: GemFilter) = all.filter(filter::matches).map { it.gem.uid }.toSet()
        assertEquals(setOf("shared", "current"), ids(GemFilter.ACTIVE))
        assertEquals(setOf("reserved"), ids(GemFilter.RESERVED))
        assertEquals(setOf("reserved", "spare"), ids(GemFilter.LOOSE))
        assertEquals(setOf("shared"), ids(GemFilter.LOCKED))
        val unlocked = GemSynthesis.toggleLock(save, "shared")
        assertFalse(GemInventory.collect(unlocked).any(GemFilter.LOCKED::matches))
        assertEquals(1, unlocked.activePreset)
    }

    @Test fun slotsAndRareFilterComposeWithoutMergingIdenticalAffixes() {
        val bag = EquipSlot.entries.flatMap {
            listOf(gem(it.id, it), gem("copy-${it.id}", it))
        } + gem("rare", EquipSlot.BOOTS).copy(affixKey = "teleport")
        val all = GemInventory.collect(PlayerSaveState(gemBag = bag))
        assertEquals(bag.size, GemInventory.bySlot(all, null).size)
        for (slot in EquipSlot.entries) {
            val items = GemInventory.bySlot(all, slot)
            assertEquals(bag.count { it.slot == slot }, items.size)
            assertTrue(items.all { it.gem.slot == slot })
        }
        val rare = all.filter(GemFilter.RARE::matches)
        assertEquals("rare", GemInventory.bySlot(rare, EquipSlot.BOOTS).single().gem.uid)
        assertTrue(GemInventory.bySlot(rare, helmet).isEmpty())
    }

    @Test fun pagingClampsAfterUnlockAndHandlesEmptySavesAndUnknownUids() {
        val all = GemInventory.collect(PlayerSaveState(gemBag = List(57) { gem("").copy(locked = true) }))
        assertEquals(57, all.distinctBy { it.key }.size)
        assertEquals(all, (0..2).flatMap { GemInventory.Page(all, it, 28).visible })
        val reduced = GemInventory.Page(all.dropLast(1), 2, 28)
        assertEquals(1, reduced.index)
        assertEquals(28, reduced.visible.size)
        val empty = GemInventory.Page(GemInventory.collect(PlayerSaveState()), 2, 28)
        assertEquals(0, empty.index)
        assertTrue(empty.visible.isEmpty())
    }

    @Test fun matrixAndFilteredGridUseSameTotalsAndUniqueExchangeableItems() {
        val active = gem("active")
        val reserved = gem("reserved").copy(affixKey = "reserved")
        val sharedSpare = gem("spare").copy(affixKey = "spare", locked = true)
        val loose = gem("loose").copy(rarity = 7)
        val save = PlayerSaveState(
            gemPresets = listOf(
                mapOf(helmet to listOf(active)),
                mapOf(helmet to listOf(active, reserved, sharedSpare)),
            ),
            gemBag = listOf(active, loose, loose, sharedSpare.copy(locked = false), gem("boots", EquipSlot.BOOTS),
                active.copy(uid = "duplicate", colIndex = -1)),
        )
        val items = GemInventory.collect(save)
        val breakdown = GemInventory.Breakdown(items, helmet)
        assertEquals(5, breakdown.items.size)
        assertEquals(1, breakdown.duplicateSpares)
        val duplicate = items.single { it.gem.uid == "duplicate" }
        assertTrue(duplicate.inBag)
        assertFalse(GemFilter.LOOSE.matches(duplicate))
        assertEquals(GemInventory.bySlot(items.filter(GemFilter.ALL::matches), helmet), breakdown.items)
        assertEquals(1, breakdown.equipped)
        assertEquals(2, breakdown.reservedOnly)
        assertEquals(listOf("loose", "reserved", "spare"), breakdown.exchangeable.map { it.gem.uid })
        assertTrue(breakdown.exchangeable.last().gem.locked)
        assertEquals(0, breakdown.unnumbered)
        assertEquals(6, GemInventory.Breakdown(items, null).items.size)
        for (slot in EquipSlot.entries) {
            val totals = GemInventory.Breakdown(items, slot)
            assertEquals(totals.items.size, totals.equipped + totals.exchangeable.size + totals.duplicateSpares + totals.unnumbered)
            assertTrue(totals.exchangeable.containsAll(totals.items.filter(GemFilter.RESERVED::matches)))
            assertEquals(totals.exchangeable, GemInventory.bySlot(items.filter(GemFilter.LOOSE::matches), slot))
            assertEquals(totals.equipped, GemInventory.bySlot(items.filter(GemFilter.ACTIVE::matches), slot).size)
            assertEquals(totals.reservedOnly, GemInventory.bySlot(items.filter(GemFilter.RESERVED::matches), slot).size)
            for (filter in GemFilter.entries) {
                assertEquals(GemInventory.bySlot(items.filter(filter::matches), slot), totals.items.filter(filter::matches))
            }
        }
    }

    @Test fun selectionFollowsRerolledGemAcrossPagesWhileKeepingTheSlotAndFilter() {
        val bag = List(58) { gem("gem-$it").copy(affixKey = "teleport") } + gem("boot", EquipSlot.BOOTS)
        val initial = PlayerSaveState(gemBag = bag)
        val items = GemInventory.bySlot(GemInventory.collect(initial), helmet)
        val selected = items.first()
        assertEquals(0, GemInventory.Page(items, 0, 28, selected.key).index)
        val changed = initial.copy(gemBag = listOf(gem(selected.gem.uid)) + bag.drop(1))
        val after = GemInventory.bySlot(GemInventory.collect(changed), helmet)
        val restored = GemInventory.Page(after, 0, 28, selected.key)
        assertEquals(2, restored.index)
        assertEquals(selected.key, restored.visible.last().key)
        val filtered = GemInventory.Page(after.filter(GemFilter.RARE::matches), 1, 28, selected.key)
        assertEquals(1, filtered.index)
        assertTrue(filtered.visible.none { it.key == selected.key })
        assertEquals(0, GemInventory.Page(after, 0, 28).index)
    }
}
