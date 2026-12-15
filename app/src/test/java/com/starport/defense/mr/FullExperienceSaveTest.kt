package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.GemInventory
import com.starport.defense.mr.domain.catalog.GemSynthesis
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.GearForging
import com.starport.defense.mr.domain.engine.GlobalRescue
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class FullExperienceSaveTest {
    private val catalog = StarportCatalog
    private val now = 1_796_700_000L
    private val save = catalog.fullExperienceSaveState(now)

    private fun roundTrip(s: PlayerSaveState) =
        PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(s).toString()))

    @Test fun distinctAccountSurvivesRealJsonAndHasAllPlayableStages() {
        val restored = roundTrip(save)
        assertEquals(save, restored)
        assertNotEquals(catalog.freshStarterSaveState(now).userId, restored.userId)
        assertNotEquals(catalog.demoVeteranSaveState(now).userId, restored.userId)
        assertEquals(20_000_000, restored.diamonds)
        assertEquals(10_000, restored.potions)
        assertEquals(150, restored.selectedStageId)
        assertEquals((1..150).associateWith { 3 }, restored.stageStars)
        assertEquals(restored.stageStars.keys, restored.claimedFirstClearStages)
        assertEquals(catalog.enemyMap.keys, restored.encounteredEnemyIds)
        assertEquals((1..141 step 10).toSet(), restored.eliteClearedStages)
        assertEquals((1..15).toSet(), restored.rescueCleared)
        for (difficulty in GlobalRescue.difficulties) {
            assertTrue(GlobalRescue.unlocked(restored, difficulty))
        }
        assertTrue(restored.freePackDays.isEmpty())
        assertNull(restored.dailyForge.battle)
        assertEquals(0, restored.dailyForge.activity)
    }

    @Test fun maxGearSkillsAndCombatLoadoutUseActualLimits() {
        assertEquals(100, save.commanderLevel)
        assertEquals(150, save.gunResearchLevel)
        assertEquals(108, save.wallLevel)
        assertEquals(catalog.wallMechanisms.associate { it.id to it.maxLevel }, save.wallMechLevels)
        assertEquals(catalog.skills.associate { it.id to 31 }, save.skillLevels)
        assertEquals(catalog.activeCosmetics.associate { it.id to 5 }, save.cosmeticStars)
        assertEquals(catalog.activeCosmetics.filter { it.category == CosmeticCategory.MERC }.associate { it.id to 11 },
            save.mercAdvanceLevels)
        assertEquals(250, catalog.gunSkinStars(save))
        assertEquals(150, DailyForge.gearLimit(save))
        assertEquals(EquipSlot.entries.toSet(), save.equipSlots.keys)
        for ((slot, piece) in save.equipSlots) {
            assertEquals(slot, piece.slot)
            assertEquals(150, piece.level)
            assertEquals(7, piece.grade)
            assertEquals(17, piece.tier)
            assertEquals(GlobalRescue.tierForDifficulty(save, 15), piece.tier)
            assertEquals(0, GearForging.upgradeCost(piece))
        }
        val stats = catalog.computeBonuses(save)
        assertEquals(listOf("cryo", "thermo", "orbital_laser"), stats.initialLearnedSkillsFromCores)
        assertEquals(15, stats.equippedCoreStars.size)
        assertEquals(15, stats.equippedSkinStars.size)
        assertEquals(setOf("wall_12", "wall_10", "wall_18", "wall_festival"), stats.activeWallStars.orEmpty().keys)
        assertTrue(stats.instantKillChance > 0f && stats.teleportChance > 0f && stats.gunGrievousChance > 0f)
        assertEquals(stats, catalog.computeBonuses(roundTrip(save)))
    }

    @Test fun allNinetySocketsRejectRollsAndEveryPhysicalSupremeStoneCanBeRolledOnceInTheBag() {
        val rng = Random(1214)
        var current = roundTrip(save)
        val inventory = GemInventory.collect(current)
        val supreme = inventory.filter { it.gem.rarity == 7 }
        val blue = save.gemBag.filter { it.rarity == 3 }
        assertEquals(54, blue.size)
        assertEquals(90, supreme.size)
        assertEquals(71, supreme.count { it.positions.isNotEmpty() })
        assertEquals(19, supreme.count { it.inBag })
        assertEquals(90, supreme.sumOf { it.positions.size })
        assertEquals(144, inventory.size)
        assertTrue(inventory.all { it.inBag == it.positions.isEmpty() })
        assertEquals(3, current.gemPresets.size)
        for ((page, preset) in current.gemPresets.withIndex()) {
            assertEquals(EquipSlot.entries.toSet(), preset.keys)
            current = current.copy(activePreset = page)
            assertEquals(catalog.computeBonuses(save.copy(activePreset = page)), catalog.computeBonuses(current))
            for ((slot, row) in preset) {
                assertEquals(5, row.size)
                assertEquals(5, row.map { it.affixKey }.distinct().size)
                for ((index, gem) in row.withIndex()) {
                    assertFalse(gem.locked)
                    assertEquals(slot, gem.slot)
                    assertEquals(index, gem.colIndex)
                    assertEquals(7, gem.rarity)
                    val template = catalog.affixByKey.getValue(gem.affixKey)
                    assertTrue(gem.rarity in template.minRarity..template.maxRarity)
                    assertTrue(template.valuesByRarity.isEmpty() || 7 in template.valuesByRarity)
                    val denied = catalog.applyPermanentGemRefine(current, page, slot, index, rng, confirmed = true)
                    assertFalse(denied.success)
                    assertSame(current, denied.updatedSave)
                }
            }
        }
        // Test the pre-existing spare stones while all three pages are still occupied.
        for (item in supreme.sortedBy { it.positions.size }) {
            val gem = GemInventory.collect(current).single { it.key == item.key }.gem
            val loose = if (item.inBag) current else checkNotNull(GemInventory.unequipAll(current, gem)).save
            val source = loose.gemBag.single { it.uid == gem.uid }
            val result = catalog.refineOwnedGem(loose, source, confirmed = !item.inBag, rng = rng)
            assertTrue(result.errorMessage, result.success)
            assertEquals(loose.gemPresets, result.updatedSave.gemPresets)
            current = result.updatedSave
            val rolled = current.gemBag.single { it.uid == gem.uid }
            assertEquals(-1, rolled.colIndex)
            assertNotEquals(gem.affixKey, rolled.affixKey)
            assertEquals(7, rolled.rarity)
        }
        assertEquals(10_000 - 90 * catalog.refineStoneCost(7), current.potions)
        assertTrue(current.gemPresets.all { preset -> preset.values.all { it.isEmpty() } })
        assertEquals(144, current.gemBag.size)
        assertEquals(inventory.map { it.gem.uid }.toSet(), current.gemBag.map { it.uid }.toSet())
        assertTrue(current.gemBag.containsAll(blue))
        assertEquals(current, roundTrip(current))
        assertEquals(save, catalog.fullExperienceSaveState(now))
    }

    @Test fun spareBagSupportsTwoConsecutiveMergesWithoutTakingEquippedGems() {
        var current = save
        for (count in listOf(18, 6)) {
            val plan = GemSynthesis.preview(current)
            assertEquals(count, plan.count)
            current = checkNotNull(GemSynthesis.merge(current, plan, confirmRare = true)).save
            assertEquals(save.gemPresets, current.gemPresets)
        }
        assertEquals(0, GemSynthesis.preview(current).count)
        assertEquals(6, current.gemBag.count { it.rarity == 5 })
        assertEquals(25, current.gemBag.size)
        assertEquals(save.gemBag.filter { it.rarity == 7 }, current.gemBag.filter { it.rarity == 7 })
    }
}
