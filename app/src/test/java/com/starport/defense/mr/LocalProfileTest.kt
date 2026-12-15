package com.starport.defense.mr

import com.starport.defense.mr.data.LocalProfile
import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.GemInventory
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.AppMode
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.state.StarportViewModel.ModalKind
import com.starport.defense.mr.state.StarportViewModel.UiState
import java.io.File
import kotlin.random.Random
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalProfileTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun primaryAndRecoveryPathsAreDisjointAndOriginalAccountNeedsNoMigration() {
        val dir = folder.root
        val names = LocalProfile.entries.flatMap { listOf(it.primary(dir), it.temp(dir), it.backup(dir)) }
        assertEquals(names.size, names.distinct().size)
        assertEquals(LocalProfile.entries.size, LocalProfile.entries.map { it.prefsName }.distinct().size)
        assertEquals("starport_defense_save_v2", LocalProfile.MAIN.prefsName)
        assertEquals(File(dir, "starport_save_primary.json"), LocalProfile.MAIN.primary(dir))
        assertEquals(File(dir, "starport_save_backup.json"), LocalProfile.MAIN.backup(dir))
        assertEquals(File(dir, "starport_save_primary.json.tmp"), LocalProfile.MAIN.temp(dir))
        for (slot in LocalProfile.entries) {
            assertEquals(slot, LocalProfile.selected(slot.name, true))
            assertEquals(LocalProfile.MAIN, LocalProfile.selected(slot.name, false))
        }
        assertEquals(LocalProfile.MAIN, LocalProfile.selected(null, true))
        assertEquals(LocalProfile.MAIN, LocalProfile.selected("unknown", true))
    }

    @Test fun rookieKeepsOnlyDawnAsOutfitAndCanEarnEverythingElse() {
        val catalog = StarportCatalog
        val full = LocalProfile.FULL.initial(null).copy(tableScale = .7f, bgmEnabled = false)
        val fresh = LocalProfile.ROOKIE.initial(full)
        assertFalse(fresh.bgmEnabled)
        assertEquals(.7f, fresh.tableScale, 0f)
        fun reload(s: com.starport.defense.mr.domain.model.PlayerSaveState) =
            PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(s).toString()))
        for (s in listOf(fresh, reload(reload(fresh)))) {
            assertFalse(s.starterCollectionGranted)
            assertEquals(mapOf("cmd_dawn" to 1), s.cosmeticStars)
            assertTrue(s.rookieDawnGift && s.cosmeticShards.isEmpty())
            assertEquals(listOf("cmd_dawn"), catalog.activeCosmetics.filter { catalog.isCosmeticUnlocked(s, it.id) }.map { it.id })
            assertEquals(1, s.commanderLevel)
            assertEquals(1, s.selectedStageId)
            assertTrue(s.stageStars.isEmpty())
            assertTrue(s.gemBag.isEmpty() && s.gemPresets.all { p -> p.values.all { it.isEmpty() } })
            assertTrue(s.commanderSkinId == "cmd_dawn" && s.gunSkinId.isBlank() && s.coreSkinId.isBlank())
            assertTrue(s.wallSkinId.isBlank() && s.activeWallId.isBlank())
            assertTrue(s.mercLeftId.isBlank() && s.mercRightId.isBlank())
            assertTrue(s.equippedCoreGroups.isEmpty() && s.equippedSkinGroups.isEmpty())
            assertTrue(s.equippedPrismaticCoreIds.isEmpty() && s.equippedPrismaticSkinIds.isEmpty())
            assertEquals(0, catalog.computePower(s))
            val bonuses = catalog.computeBonuses(s)
            assertEquals(0, bonuses.gunSkinStar)
            assertEquals(0f, bonuses.gunCollectionDmgBonus, 0f)
            assertEquals(0, bonuses.coreStar)
            assertEquals(0, bonuses.commanderSkinStar)
            assertTrue(bonuses.activeWallStars.isNullOrEmpty())
            assertTrue(bonuses.initialLearnedSkillsFromCores.isEmpty())
            assertTrue(bonuses.equippedSkinStars.isEmpty() && bonuses.equippedCoreStars.isEmpty())
            assertEquals(0, bonuses.mercCodexAtk)
        }
        val later = reload(fresh.copy(cosmeticStars = mapOf("gun_amber" to 1, "core_thermo" to 1),
            gunSkinId = "gun_amber", selectedStageId = 2, stageStars = mapOf(1 to 3)))
        assertEquals(2, later.selectedStageId)
        assertEquals("gun_amber", later.gunSkinId)
        assertEquals(1, catalog.cosmeticStar(later, "core_thermo"))
        assertEquals(1, catalog.cosmeticStar(later, "cmd_dawn"))
        assertEquals(.20f, catalog.computeGunSkinCollectionBonus(later), .00001f)
    }

    @Test fun oldRookieOutfitsAndEarnedDawnStatsSurviveTheFreeUnlock() {
        val fresh = LocalProfile.ROOKIE.initial(null)
        val empty = PlayerSaveCodec.toJson(fresh)
        empty.remove("rookieDawnGift")
        empty.put("commanderSkinId", "")
        empty.put("cosmeticStars", JSONObject())
        val upgraded = PlayerSaveCodec.fromJson(empty)
        assertEquals("cmd_dawn", upgraded.commanderSkinId)
        assertTrue(upgraded.rookieDawnGift)
        assertEquals(0, StarportCatalog.computeSkinCollectionAtk(upgraded))
        val earned = fresh.copy(rookieDawnGift = false, cosmeticStars = mapOf("cmd_dawn" to 3))
        val old = PlayerSaveCodec.toJson(earned)
        old.remove("rookieDawnGift")
        val kept = PlayerSaveCodec.fromJson(old)
        assertFalse(kept.rookieDawnGift)
        assertEquals(3, kept.cosmeticStars["cmd_dawn"])
        assertEquals(StarportCatalog.computeSkinCollectionAtk(earned), StarportCatalog.computeSkinCollectionAtk(kept))
    }

    @Test fun bothFormerStartersCanBeDrawnOrChosenOnRookie() {
        val loot = com.starport.defense.mr.domain.catalog.CollectionLoot
        val fresh = LocalProfile.ROOKIE.initial(null)
        val wanted = setOf("merc_iron","merc_layla")
        val random = kotlin.random.Random(91L)
        val found = mutableSetOf<String>()
        repeat(3000) {
            if (found.size != 2) {
                val draw = loot.draw(fresh, 5, random)
                found.addAll(draw.parts.map { it.item.id }.filter { it in wanted })
            }
        }
        assertEquals(wanted, found)
        for (id in wanted) {
            var save = fresh
            repeat(2) {
                save = loot.draw(save.copy(skinDrawProgress = 19), 5, random).save
                save = loot.redeem(save, id)
            }
            assertEquals(0, save.mercChoiceShards)
            assertTrue(StarportCatalog.isCosmeticUnlocked(StarportCatalog.spendCosmeticShards(save, id), id))
        }
    }

    @Test fun mainBeforeRookieChangeRetainsItsGrantsEvenIfOnlyImplicit() {
        val old = PlayerSaveCodec.toJson(LocalProfile.MAIN.initial(null))
        old.remove("starterCollectionGranted")
        old.remove("cosmeticStars")
        val s = PlayerSaveCodec.fromJson(old)
        assertTrue(s.starterCollectionGranted)
        for (id in StarportCatalog.starterUnlockedCosmetics) assertEquals(1, StarportCatalog.cosmeticStar(s, id))
        assertEquals(10, StarportCatalog.computePower(s))
    }

    @Test fun onlySettingsInLobbyPermitsSwitchingAndNeverReinitializesActiveAccount() {
        val ui = UiState()
        for (mode in AppMode.entries) for (modal in ModalKind.entries) for (slot in LocalProfile.entries) {
            val current = ui.copy(appMode = mode, modal = modal, profile = slot)
            for (target in LocalProfile.entries) {
                assertEquals(mode == AppMode.LOBBY && modal == ModalKind.SETTINGS && slot != target, current.canSwitchTo(target))
            }
        }
    }

    @Test fun independentFullAccountSurvivesRerollsReloadAndReturningToMain() {
        val dir = folder.root
        val main = LocalProfile.MAIN
        val full = LocalProfile.FULL
        val personal = StarportCatalog.demoVeteranSaveState().copy(diamonds = 712, potions = 18,
            userId = "main", authToken = "private", bgmEnabled = false, tableScale = .7f)
        val raw = PlayerSaveCodec.toJson(personal).toString()
        main.primary(dir).writeText(raw)
        main.backup(dir).writeText(raw)
        val start = full.initial(personal)
        assertEquals(20_000_000, start.diamonds)
        assertEquals(10_000, start.potions)
        assertNotEquals(personal.userId, start.userId)
        assertNotEquals(personal.authToken, start.authToken)
        assertFalse(start.bgmEnabled)
        assertEquals(.7f, start.tableScale, .001f)
        val gem = start.gemPresets.first().getValue(EquipSlot.HELMET).first()
        val loose = checkNotNull(GemInventory.unequipAll(start, gem)).save
        val source = loose.gemBag.single { it.uid == gem.uid }
        val rolled = StarportCatalog.refineOwnedGem(loose, source, confirmed = true, rng = Random(91))
        assertTrue(rolled.success)
        full.primary(dir).writeText(PlayerSaveCodec.toJson(rolled.updatedSave).toString())
        val active = LocalProfile.selected("FULL", true)
        val reloaded = PlayerSaveCodec.fromJson(JSONObject(active.primary(dir).readText()))
        assertEquals(loose.gemPresets, reloaded.gemPresets)
        assertEquals(rolled.pendingRefine?.committedGem, reloaded.gemBag.single { it.uid == gem.uid })
        assertEquals(9_980, reloaded.potions)
        assertEquals(20_000_000, reloaded.diamonds)
        assertEquals(raw, main.primary(dir).readText())
        assertEquals(raw, main.backup(dir).readText())
        val original = PlayerSaveCodec.fromJson(JSONObject(main.primary(dir).readText()))
        assertEquals(712, original.diamonds)
        assertEquals(18, original.potions)
    }
}
