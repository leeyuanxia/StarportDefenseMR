package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class AppearanceSaveTest {
    private fun roundTrip(save: PlayerSaveState): PlayerSaveState =
        PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(save).toString()))

    @Test
    fun oldWallAndActiveCoreSurviveMigrationAndSubsequentIndependentChanges() {
        val old = StarportCatalog.demoVeteranSaveState(123L)
        val payload = PlayerSaveCodec.toJson(old)
        payload.remove("activeWallId")
        val migrated = PlayerSaveCodec.fromJson(payload)
        assertEquals("wall_frost", migrated.activeWallId)
        assertEquals(migrated.wallSkinId, migrated.activeWallId)
        assertEquals(old.coreSkinId, migrated.coreSkinId)
        val expected = StarportCatalog.computeBonuses(migrated)
        val worn = listOf("wall_magma", "core_arc", "cmd_volt").fold(migrated, StarportCatalog::equipAppearance)
        val restored = roundTrip(worn)
        assertEquals("wall_magma", restored.wallSkinId)
        assertEquals("wall_frost", restored.activeWallId)
        assertEquals("core_arc", restored.coreSkinId)
        assertEquals("cmd_volt", restored.commanderSkinId)
        assertEquals(expected, StarportCatalog.computeBonuses(restored))
        val hidden = roundTrip(restored.copy(coreSkinId = ""))
        assertEquals("", hidden.coreSkinId)
        assertEquals(expected, StarportCatalog.computeBonuses(hidden))
    }

    @Test
    fun weaponOutfitsPersistIndependentlyAndNoLockedOrInvalidSkinIsLoaded() {
        val starter = StarportCatalog.freshStarterSaveState(123L)
        val both = starter.copy(
            cosmeticStars = starter.cosmeticStars + mapOf("gun_sunwyrm" to 4, "cmd_crimson" to 2),
            cosmeticShards = mapOf("gun_sunwyrm" to 51, "gun_nova" to 28),
        )
        val worn = listOf("gun_sunwyrm", "cmd_crimson").fold(both, StarportCatalog::equipAppearance)
        val saved = roundTrip(worn)
        assertEquals("gun_sunwyrm", saved.gunSkinId)
        assertEquals("cmd_crimson", saved.commanderSkinId)
        assertEquals(4, saved.cosmeticStars["gun_sunwyrm"])
        assertEquals(51, saved.cosmeticShards["gun_sunwyrm"])
        assertEquals(28, saved.cosmeticShards["gun_nova"])
        assertEquals(both.equippedSkinGroups, saved.equippedSkinGroups)
        assertEquals(StarportCatalog.computeBonuses(worn), StarportCatalog.computeBonuses(saved))
        for (locked in listOf("gone", "gun_nova", "cmd_crimson")) {
            assertEquals("gun_amber", roundTrip(worn.copy(gunSkinId = locked)).gunSkinId)
        }
        val legacy = PlayerSaveCodec.toJson(worn).apply { remove("gunSkinId") }
        assertEquals("gun_amber", PlayerSaveCodec.fromJson(legacy).gunSkinId)
    }

    @Test
    fun emptySlotArraysStayEmptyEvenWhenTheStarterCoreIsDisplayed() {
        val starter = StarportCatalog.freshStarterSaveState(123L)
        val saved = roundTrip(StarportCatalog.equipAppearance(starter, "core_thermo"))
        assertEquals("core_thermo", saved.coreSkinId)
        assertEquals(starter.equippedCoreGroups, saved.equippedCoreGroups)
        assertEquals(StarportCatalog.computeBonuses(starter), StarportCatalog.computeBonuses(saved))
    }
}
