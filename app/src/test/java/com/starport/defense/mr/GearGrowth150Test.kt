package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.EquipSlotState
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.junit.Assert.assertEquals
import org.junit.Test

class GearGrowth150Test {
    @Test fun originalAttackThrough140AndAtEveryTier() {
        for (rarity in 0..7) for (tier in 1..17) for (level in 0..140) {
            val item = EquipSlotState(EquipSlot.ARMOR, level, rarity, tier)
            val expected = level * (6 + 2 * maxOf(1, rarity)) + rarity * 28 + (tier - 1) * 12
            assertEquals(expected, item.atkBonus)
        }
    }

    @Test fun attackGrowthChangesForExactlyTenLevelsAndPersistsAfter150() {
        for (rarity in 0..7) {
            val item = EquipSlotState(EquipSlot.ARMOR, 140, rarity, tier = 16)
            fun attack(level: Int) = item.copy(level = level).atkBonus
            val base = 6 + 2 * maxOf(1, rarity)
            val boosted = base * 5 / 2
            assertEquals(base, attack(140) - attack(139))
            for (level in 141..150) {
                assertEquals(boosted, attack(level) - attack(level - 1))
            }
            assertEquals(base, attack(151) - attack(150))
            assertEquals(10 * boosted + 50 * base, attack(200) - attack(140))
            val max = item.copy(level = 150)
            assertEquals(12, max.copy(tier = 17).atkBonus - max.atkBonus)
            assertEquals(10 * (32 + 12 * maxOf(1, rarity)), max.hpBonus - item.hpBonus)
        }
    }

    @Test fun sixSlotsStillContributeOneThirdOfTheirSummedAttack() {
        fun set(level: Int) = PlayerSaveState(equipSlots = EquipSlot.entries.associateWith {
            EquipSlotState(it, level, rarity = 7, tier = 16)
        })
        val start = StarportCatalog.gearAttack(set(140))
        val end = StarportCatalog.gearAttack(set(150))
        assertEquals(1_000, end - start)
        assertEquals(40, StarportCatalog.gearAttack(set(151)) - end)
        val original = set(140)
        val one = original.copy(equipSlots = original.equipSlots + (EquipSlot.ARMOR to set(141).equipSlots.getValue(EquipSlot.ARMOR)))
        assertEquals(16, StarportCatalog.gearAttack(one) - start)
    }
}
