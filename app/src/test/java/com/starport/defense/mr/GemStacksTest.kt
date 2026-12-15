package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.GemFilter
import com.starport.defense.mr.domain.catalog.GemInventory
import com.starport.defense.mr.domain.catalog.GemStacks
import com.starport.defense.mr.domain.catalog.GemSynthesis
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.GemItem
import com.starport.defense.mr.domain.model.GemRollTier
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.junit.Assert.*
import org.junit.Test

class GemStacksTest {
    private val helmet = EquipSlot.HELMET
    private val item = GemItem("active", helmet, 0, 5, "plain", "增伤", "增伤 +10%", .1f)

    private fun sharedSave() = PlayerSaveState(
        activePreset = 0,
        gemPresets = listOf(
            mapOf(helmet to listOf(item)),
            mapOf(helmet to listOf(item)),
            mapOf(helmet to listOf(item)),
        ),
        gemBag = listOf(
            item.copy(uid = "spare", colIndex = -1),
            item.copy(uid = "other", colIndex = -1, locked = true),
        ),
    )

    @Test fun groupFilteredPhysicalCopiesWithoutCountingSharedReferences() {
        val all = GemInventory.collect(sharedSave())
        val stack = GemStacks(all).groups.single()
        assertEquals(3, stack.count)
        assertEquals(1, stack.used)
        assertEquals(1, stack.locks)
        assertTrue(stack.active)
        assertEquals("spare", stack.members.first().gem.uid)
        assertEquals(3, stack.members.single { it.gem.uid == "active" }.positions.size)

        val breakdown = GemInventory.Breakdown(all, helmet)
        assertEquals(2, breakdown.duplicateSpares)
        assertTrue(breakdown.exchangeable.isEmpty())
        assertEquals(setOf("spare", "other"), stack.members.filter { it.inBag }.map { it.gem.uid }.toSet())
        for (filter in GemFilter.entries) {
            val matches = all.filter(filter::matches)
            val stacks = GemStacks(matches).groups
            assertEquals(matches.size, stacks.sumOf { it.count })
            if (filter == GemFilter.LOOSE) assertTrue(stacks.isEmpty())
            if (filter == GemFilter.LOCKED) assertEquals("other", stacks.single().members.single().gem.uid)
        }
    }

    @Test fun inspectingAnEquippedGemCanOnlyRefineAnUnlockedSpareFromItsOwnStack() {
        val save = sharedSave()
        val stack = GemStacks(GemInventory.collect(save)).groups.single()
        val equipped = checkNotNull(stack.worn)
        val spare = stack.washable.single()
        assertEquals(spare, stack.refineTarget(equipped))
        assertEquals(spare, stack.refineTarget(spare))
        assertNull(stack.refineTarget(stack.members.single { it.gem.locked }))
        val locked = GemStacks(GemInventory.collect(GemSynthesis.toggleLock(save, spare.gem.uid))).groups.single()
        assertNull(locked.refineTarget(checkNotNull(locked.worn)))
        val remaining = checkNotNull(GemInventory.unequip(save, helmet, 0)).save
        val after = GemStacks(GemInventory.collect(remaining)).groups.single()
        assertEquals(setOf(1, 2), after.worn?.positions?.map { it.preset }?.toSet())
        assertEquals("spare", after.refineTarget(checkNotNull(after.worn))?.gem?.uid)
    }

    @Test fun effectGradeAndSlotMatterButHistoricTextAndLockDoNot() {
        val bag = listOf(
            item, item.copy(uid = "legacy", colIndex = 3, locked = true, fullName = "旧名", shortLabel = "旧"),
            item.copy(uid = "value", value = .2f),
            item.copy(uid = "second", secondaryValue = .1f),
            item.copy(uid = "rarity", rarity = 6),
            item.copy(uid = "slot", slot = EquipSlot.BOOTS),
            item.copy(uid = "affix", affixKey = "other"),
            item.copy(uid = "tier", rollTier = GemRollTier.ADVANCED),
            item.copy(uid = "core", isCore = true),
        )
        val groups = GemStacks(GemInventory.collect(PlayerSaveState(gemBag = bag))).groups
        assertEquals(bag.size - 1, groups.size)
        assertEquals(listOf("active", "legacy"), groups.single { it.count == 2 }.members.map { it.gem.uid })
    }

    @Test fun cycleAndLockOnePhysicalCopyAndKeepTheOtherCopiesIntact() {
        val save = sharedSave()
        val group = GemStacks(GemInventory.collect(save)).groups.single()
        val last = group.adjacent(0, -1)
        assertEquals(item.uid, last.gem.uid)
        assertEquals(group.members.first(), group.adjacent(group.indexOf(last.key), 1))
        val updated = GemSynthesis.toggleLock(save, last.gem.uid)
        val after = GemStacks(GemInventory.collect(updated)).Page(0, 28, last.key)
        val selected = requireNotNull(after.selected)
        assertEquals(group.members.map { it.key }, selected.members.map { it.key })
        assertTrue(selected.members[after.memberIndex].gem.locked)
        assertFalse(selected.members.first().gem.locked)
        assertEquals(2, selected.locks)
    }

    @Test fun followSelectedMemberWhenItMovesToAnotherPageAndMergesWithAnExistingStack() {
        val changed = item.copy(uid = "target")
        val bag = List(30) { item.copy(uid = "u$it", affixKey = "a$it") } + changed
        fun page(affix: String, request: Int) = GemStacks(GemInventory.collect(PlayerSaveState(
            gemBag = bag.dropLast(1) + changed.copy(affixKey = affix),
        ))).Page(request, 28, "id:target")
        val before = page("a0", 0)
        assertEquals(0, before.index)
        assertEquals(1, before.memberIndex)
        val after = page("a29", before.index)
        assertEquals(1, after.index)
        assertEquals(2, after.visible.size)
        assertEquals("target", requireNotNull(after.selected).members[after.memberIndex].gem.uid)
        assertEquals(2, after.selected?.count)

        val filtered = GemStacks(emptyList()).Page(after.index, 28, "id:target")
        assertEquals(0, filtered.last)
        assertTrue(filtered.visible.isEmpty())
        assertNull(filtered.selected)
    }
}
