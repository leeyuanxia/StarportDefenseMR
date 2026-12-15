package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.PlayerSaveState
import com.starport.defense.mr.domain.model.SkillCosmeticSlotGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppearanceTest {
    private val commanders = StarportCatalog.cosmetics.filter { it.category == CosmeticCategory.COMMANDER }
    private val guns = StarportCatalog.cosmetics.filter { it.category == CosmeticCategory.GUN }
    private val cores = StarportCatalog.cosmetics.filter { it.category == CosmeticCategory.CORE }
    private val walls = StarportCatalog.cosmetics.filter { it.category == CosmeticCategory.WALL }

    private fun unlockedWithEmptySlots() = StarportCatalog.freshStarterSaveState(100L).copy(
        cosmeticStars = (commanders + cores + walls).associate { it.id to 5 },
        equippedSkinGroups = emptyList(),
        equippedPrismaticSkinIds = emptyList(),
        equippedCoreGroups = emptyList(),
        equippedPrismaticCoreIds = emptyList(),
    )

    private fun startBattle(save: PlayerSaveState) = BattleSimulation(101L).apply {
        start(StarportCatalog.stageMap.getValue(1), StarportCatalog.computeBonuses(save), save.skillLevels, coop = false)
    }

    @Test
    fun visibleModelsCanBeChangedInEitherOrderWithoutAlteringSlots() {
        val save = StarportCatalog.demoVeteranSaveState(100L)
        for (commander in commanders) {
            for (gun in guns) {
                val expected = save.copy(commanderSkinId = commander.id, gunSkinId = gun.id)
                val characterFirst = StarportCatalog.equipAppearance(save, commander.id)
                val gunFirst = StarportCatalog.equipAppearance(save, gun.id)
                assertEquals(expected, StarportCatalog.equipAppearance(characterFirst, gun.id))
                assertEquals(expected, StarportCatalog.equipAppearance(gunFirst, commander.id))
            }
        }
    }

    @Test
    fun unlockedVisualsNeverChangeCombatBonusesWithEmptyOrOccupiedSlots() {
        for (save in listOf(unlockedWithEmptySlots(), StarportCatalog.demoVeteranSaveState(100L))) {
            val bonuses = StarportCatalog.computeBonuses(save)
            for (item in commanders + cores + walls) {
                val worn = StarportCatalog.equipAppearance(save, item.id)
                val expected = when (item.category) {
                    CosmeticCategory.COMMANDER -> save.copy(commanderSkinId = item.id)
                    CosmeticCategory.CORE -> save.copy(coreSkinId = item.id)
                    CosmeticCategory.WALL -> save.copy(wallSkinId = item.id)
                    else -> error(item.id)
                }
                assertEquals(item.id, expected, worn)
                assertEquals(item.id, bonuses, StarportCatalog.computeBonuses(worn))
            }
        }
    }

    @Test
    fun invalidOrLockedSelectionsCannotOverwriteAnAppearance() {
        val save = StarportCatalog.freshStarterSaveState(100L)
        for (id in listOf("", "removed", "merc_iron", "gun_nova")) {
            assertEquals(save, StarportCatalog.equipAppearance(save, id))
        }
        for (item in commanders + cores + walls) {
            if (item.id in StarportCatalog.starterUnlockedCosmetics) continue
            val locked = save.copy(cosmeticShards = mapOf(item.id to 10))
            assertEquals(item.id, locked, StarportCatalog.equipAppearance(locked, item.id))
            val (after, _) = when (item.category) {
                CosmeticCategory.COMMANDER -> StarportCatalog.toggleCommanderSkinSlot(locked, item)
                CosmeticCategory.CORE -> StarportCatalog.toggleCoreSlot(locked, item)
                CosmeticCategory.WALL -> StarportCatalog.equipWallEffect(locked, item)
                else -> error(item.id)
            }
            assertEquals(item.id, locked, after)
        }
        for (id in listOf("", "removed", "core_thermo", "gun_nova")) {
            assertEquals(save.commanderSkinId, StarportCatalog.commanderSkin(id).id)
        }
        for (id in listOf("", "removed", "core_thermo", "cmd_glacier")) {
            assertEquals(save.gunSkinId, StarportCatalog.gunSkin(id).id)
        }
    }

    @Test
    fun starterCoreCanBeShownWithoutActivatingItsOpeningSkill() {
        val save = StarportCatalog.freshStarterSaveState(100L)
        assertEquals("", save.coreSkinId)
        val worn = StarportCatalog.equipAppearance(save, "core_thermo")
        assertEquals(save.copy(coreSkinId = "core_thermo"), worn)
        assertTrue(startBattle(worn).activeSkills.isEmpty())
        assertEquals(worn, StarportCatalog.restoreCosmeticLoadout(worn, legacy = false))
        assertEquals(save, StarportCatalog.restoreCosmeticLoadout(worn, legacy = true))
    }

    @Test
    fun legacyRestoreKeepsThePreviouslyVisibleCoreAndCopiesTheWallEffectOnce() {
        val legacy = StarportCatalog.demoVeteranSaveState(100L).copy(
            wallSkinId = "wall_magma",
            activeWallId = "wall_titan",
            coreSkinId = "core_prism_frost",
        )
        val migrated = StarportCatalog.restoreCosmeticLoadout(legacy, legacy = true)
        assertEquals(legacy.copy(activeWallId = "wall_magma"), migrated)
        val unslotted = legacy.copy(coreSkinId = "core_arc")
        assertEquals("core_cryo", StarportCatalog.restoreCosmeticLoadout(unslotted, legacy = true).coreSkinId)
        val changed = migrated.copy(wallSkinId = "wall_frost", coreSkinId = "core_arc", commanderSkinId = "cmd_volt")
        assertEquals(changed, StarportCatalog.restoreCosmeticLoadout(changed, legacy = false))
        assertEquals(StarportCatalog.computeBonuses(migrated), StarportCatalog.computeBonuses(changed))
    }

    @Test
    fun restoreRemovesLockedMissingAndWrongCategorySelectionsWithoutCreatingEffects() {
        val save = StarportCatalog.freshStarterSaveState(100L)
        val invalid = save.copy(
            commanderSkinId = "cmd_glacier",
            coreSkinId = "gun_amber",
            wallSkinId = "removed",
            activeWallId = "wall_magma",
            equippedSkinGroups = listOf(SkillCosmeticSlotGroup("cryo", listOf("cmd_glacier", "removed"))),
            equippedCoreGroups = listOf(SkillCosmeticSlotGroup("thermo", listOf("core_thermo", "core_thermo", "core_thermo_g3"))),
            equippedPrismaticSkinIds = listOf("skin_prism_phoenix", "cmd_dawn"),
            equippedPrismaticCoreIds = listOf("core_prism_solar", "core_thermo"),
        )
        val clean = save.copy(equippedCoreGroups = listOf(SkillCosmeticSlotGroup("thermo", listOf("core_thermo"))))
        assertEquals(clean, StarportCatalog.restoreCosmeticLoadout(invalid, legacy = false))
        val old = StarportCatalog.restoreCosmeticLoadout(invalid, legacy = true)
        assertEquals(clean.copy(coreSkinId = "core_thermo"), old)
        assertEquals(old, StarportCatalog.restoreCosmeticLoadout(old, legacy = false))
    }

    @Test
    fun rejectedOrUnrelatedSlotChangesKeepTheVisiblePair() {
        val save = StarportCatalog.demoVeteranSaveState(100L).copy(gunSkinId = "gun_plasma")
        for (id in listOf("cmd_volt", "skin_prism_dragon")) {
            val (rejected, _) = StarportCatalog.toggleCommanderSkinSlot(save, StarportCatalog.commanderSkin(id))
            assertEquals(save, rejected)
        }
        for (id in listOf("core_arc", "core_prism_thunder")) {
            val (rejected, _) = StarportCatalog.toggleCoreSlot(save, cores.single { it.id == id })
            assertEquals(save, rejected)
        }
        for (id in listOf("cmd_glacier", "skin_prism_phoenix")) {
            val item = StarportCatalog.commanderSkin(id)
            val (removed, _) = StarportCatalog.toggleCommanderSkinSlot(save, item)
            assertEquals(save.commanderSkinId, removed.commanderSkinId)
            assertEquals(save.gunSkinId, removed.gunSkinId)
            val (restored, _) = StarportCatalog.toggleCommanderSkinSlot(removed, item)
            assertEquals(save.commanderSkinId, restored.commanderSkinId)
            assertEquals(save.gunSkinId, restored.gunSkinId)
        }
    }

    @Test
    fun fullSkillGroupRejectsAFifthEffectButStillAllowsItsAppearance() {
        val skins = commanders.filter { it.coreSkillId == "thermo" && it.generation in 1..5 }.sortedBy { it.generation }
        val skillCores = cores.filter { it.coreSkillId == "thermo" && it.generation in 1..5 }.sortedBy { it.generation }
        var save = unlockedWithEmptySlots()
        for (index in 0..3) {
            save = StarportCatalog.toggleCommanderSkinSlot(save, skins[index]).first
            save = StarportCatalog.toggleCoreSlot(save, skillCores[index]).first
        }
        assertEquals(4, save.equippedSkinGroups.single().regularIds.size)
        assertEquals(4, save.equippedCoreGroups.single().regularIds.size)
        val shownSkin = StarportCatalog.equipAppearance(save, skins[4].id)
        val worn = StarportCatalog.equipAppearance(shownSkin, skillCores[4].id)
        assertEquals(save.copy(commanderSkinId = skins[4].id, coreSkinId = skillCores[4].id), worn)
        assertEquals(StarportCatalog.computeBonuses(save), StarportCatalog.computeBonuses(worn))
        assertEquals(worn, StarportCatalog.toggleCommanderSkinSlot(worn, skins[4]).first)
        assertEquals(worn, StarportCatalog.toggleCoreSlot(worn, skillCores[4]).first)
    }

    @Test
    fun removingTheVisibleSkinKeepsItsModelAndDropsOnlyItsEffect() {
        for (id in listOf("cmd_glacier", "skin_prism_phoenix", "skin_napalm_g7")) {
            val item = StarportCatalog.commanderSkin(id)
            val worn = StarportCatalog.equipAppearance(unlockedWithEmptySlots(), id)
            val before = StarportCatalog.computeBonuses(worn)
            assertTrue(before.equippedSkinStars.isEmpty())
            val (active, _) = StarportCatalog.toggleCommanderSkinSlot(worn, item)
            val bonus = StarportCatalog.computeBonuses(active)
            assertEquals(id, active.commanderSkinId)
            assertEquals(mapOf(id to 5), bonus.equippedSkinStars)
            assertTrue(bonus.atkFlat > before.atkFlat)
            val (removed, _) = StarportCatalog.toggleCommanderSkinSlot(active, item)
            assertEquals(id, removed.commanderSkinId)
            assertEquals(before, StarportCatalog.computeBonuses(removed))
        }
    }

    @Test
    fun onlySlottedCoresGrantOpeningSkillsCardsAndPrismaticGuarantees() {
        val initial = cores.single { it.id == "core_cryo" }
        val upgrade = cores.single { it.id == "core_cryo_g4" }
        val prism = cores.single { it.id == "core_prism_solar" }
        val worn = StarportCatalog.equipAppearance(unlockedWithEmptySlots(), upgrade.id)
        val before = startBattle(worn)
        assertTrue(before.activeSkills.isEmpty())
        assertTrue(before.grantedCoreEntries.isEmpty())
        val (first, _) = StarportCatalog.toggleCoreSlot(worn, initial)
        assertEquals(upgrade.id, first.coreSkinId)
        assertTrue(startBattle(first).grantedCoreEntries.isEmpty())
        val (both, _) = StarportCatalog.toggleCoreSlot(first, upgrade)
        val (all, _) = StarportCatalog.toggleCoreSlot(both, prism)
        assertEquals(upgrade.id, all.coreSkinId)
        assertEquals(setOf("thermo"), StarportCatalog.computeBonuses(all).prismaticCoreGuarantees)
        val battle = startBattle(all)
        assertEquals(listOf("cryo"), battle.activeSkills)
        assertTrue(battle.grantedCoreEntries.single() in upgrade.grantedEntryPool.map { "cryo:$it" })
        val (withoutCard, _) = StarportCatalog.toggleCoreSlot(all, upgrade)
        assertEquals(upgrade.id, withoutCard.coreSkinId)
        assertTrue(startBattle(withoutCard).grantedCoreEntries.isEmpty())
        val shownPrism = StarportCatalog.equipAppearance(withoutCard, prism.id)
        val (withoutPrism, _) = StarportCatalog.toggleCoreSlot(shownPrism, prism)
        assertEquals(prism.id, withoutPrism.coreSkinId)
        assertEquals(StarportCatalog.computeBonuses(first), StarportCatalog.computeBonuses(withoutPrism))
        val shownInitial = StarportCatalog.equipAppearance(withoutPrism, initial.id)
        val (empty, _) = StarportCatalog.toggleCoreSlot(shownInitial, initial)
        assertEquals(initial.id, empty.coreSkinId)
        assertTrue(startBattle(empty).activeSkills.isEmpty())
        assertEquals(StarportCatalog.computeBonuses(worn), StarportCatalog.computeBonuses(empty))
    }

    @Test
    fun ordinaryWallEffectsStackIndependentlyFromTheChosenWallModel() {
        val save = unlockedWithEmptySlots()
        val worn = StarportCatalog.equipAppearance(save, "wall_festival")
        val titan = StarportCatalog.computeBonuses(worn)
        assertEquals("wall_titan", titan.wallSkinId)
        val (frost, _) = StarportCatalog.equipWallEffect(worn, StarportCatalog.wallSkin("wall_frost"))
        assertEquals(worn.copy(additionalWallIds = listOf("wall_frost")), frost)
        val bonuses = StarportCatalog.computeBonuses(frost)
        assertEquals(mapOf("wall_titan" to 5, "wall_frost" to 5), bonuses.activeWallStars)
        assertEquals(titan.wallMaxHp, bonuses.wallMaxHp)
        val (iceOnly, _) = StarportCatalog.equipWallEffect(frost, StarportCatalog.wallSkin("wall_titan"))
        assertTrue(titan.wallMaxHp > StarportCatalog.computeBonuses(iceOnly).wallMaxHp)
        val changed = StarportCatalog.equipAppearance(frost, "wall_magma")
        assertEquals(bonuses, StarportCatalog.computeBonuses(changed))
        val (restored, _) = StarportCatalog.equipWallEffect(changed, StarportCatalog.wallSkin("wall_frost"))
        assertEquals("wall_magma", restored.wallSkinId)
        assertEquals(titan, StarportCatalog.computeBonuses(restored))
    }

    @Test
    fun modelAndPortraitReferencesAreCategorySpecific() {
        val assets = File("src/main/assets")
        assertEquals(98, commanders.size)
        val rebuilt = commanders.filter { it.modelId.startsWith("skin_cn_") }
        assertEquals(98, rebuilt.size)
        assertEquals(rebuilt.size, rebuilt.map { it.modelId }.distinct().size)
        assertEquals(98, commanders.map { it.assetPath }.toSet().size)
        val cores = StarportCatalog.cosmetics.filter { it.category == CosmeticCategory.CORE }
        val companionModels = cores.filter { it.modelId.startsWith("core_cn_") }
        assertEquals(95, cores.size)
        assertEquals(95, companionModels.size)
        assertEquals(95, cores.map { it.assetPath }.toSet().size)
        assertEquals(companionModels.size, companionModels.map { it.modelId }.toSet().size)
        for (core in companionModels) {
            assertTrue(core.assetPath, File(assets, core.assetPath).isFile)
            assertTrue(core.modelId, File(assets, "models/${core.modelId}.glb").isFile)
        }
        assertEquals(50, guns.map { it.id }.toSet().size)
        assertEquals(guns.size, guns.map { it.modelId }.distinct().size)
        assertTrue(guns.map { it.id }.containsAll(listOf("gun_amber", "gun_nova", "gun_inferno", "gun_plasma")))
        for (gun in guns) {
            assertEquals(gun, StarportCatalog.gunSkin(gun.id))
            assertEquals(gun.id, gun.modelId)
            assertEquals("art/skins/${gun.id}.png", gun.assetPath)
        }
        for (commander in commanders) {
            assertEquals(commander, StarportCatalog.commanderSkin(commander.id))
            assertTrue(commander.modelId.isNotBlank() && guns.none { it.modelId == commander.modelId })
        }
        for (item in commanders + guns) {
            assertTrue(item.assetPath, File(assets, item.assetPath).isFile)
            assertTrue(item.modelId, File(assets, "models/${item.modelId}.glb").isFile)
        }
    }
}
