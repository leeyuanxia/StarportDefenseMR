package com.starport.defense.mr

import com.starport.defense.mr.data.LocalProfile
import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.CollectionLoot
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ChronoMercenaryRosterTest {
    private val catalog = StarportCatalog
    private val id = "merc_chrono"

    private fun reload(save: PlayerSaveState, profile: LocalProfile): PlayerSaveState =
        profile.restoreSaved(PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(save).toString())))

    @Test fun separateFromMk4AndEarnedNormallyByBothNonShowcaseProfiles() {
        val chrono = CollectionLoot.mercenaries.single { it.id == id }
        assertEquals(id, chrono.modelId)
        assertEquals("art/heroes/merc_chrono.png", chrono.assetPath)
        assertEquals("merc_mk4", CollectionLoot.mercenaries.single { it.id == "merc_mk4" }.modelId)
        for (profile in listOf(LocalProfile.MAIN, LocalProfile.ROOKIE)) {
            val fresh = reload(profile.initial(null), profile)
            assertFalse(catalog.isCosmeticUnlocked(fresh, id))
            assertEquals(fresh, catalog.equipMercenary(fresh, id, rightSlot = true))
            val first = CollectionLoot.redeem(fresh.copy(mercChoiceShards = 10), id)
            assertEquals(first, catalog.spendCosmeticShards(first, id))
            val earned = catalog.spendCosmeticShards(CollectionLoot.redeem(first, id), id)
            assertEquals(1, catalog.cosmeticStar(earned, id))
            assertEquals(0, earned.mercChoiceShards)
            assertEquals(0, earned.cosmeticShards.getValue(id))
            assertEquals(70, catalog.computeMercCodexAtk(earned) - catalog.computeMercCodexAtk(fresh))
            val right = reload(catalog.equipMercenary(earned, id, rightSlot = true), profile)
            assertEquals(id, right.mercRightId)
            assertEquals(1, catalog.cosmeticStar(right, id))
            val left = catalog.equipMercenary(right, id, rightSlot = false)
            assertEquals(id, left.mercLeftId)
            assertEquals(right.mercLeftId, left.mercRightId)
            assertEquals(right, catalog.equipMercenary(left, id, rightSlot = true))
        }
    }

    @Test fun oldFullSaveGetsOnlyTheNewEntryAndKeepsBothDeployedMercenaries() {
        val full = LocalProfile.FULL.initial(null)
        assertEquals(5, full.cosmeticStars.getValue(id))
        assertEquals(11, full.mercAdvanceLevels.getValue(id))
        val old = full.copy(
            mercLeftId = "merc_mk4", mercRightId = "merc_vivi", diamonds = 87, potions = 22,
            cosmeticStars = full.cosmeticStars - id, mercAdvanceLevels = full.mercAdvanceLevels - id,
        )
        // A name or player ID alone cannot grant the showcase bonus.
        val decoded = reload(old, LocalProfile.MAIN)
        assertFalse(catalog.isCosmeticUnlocked(decoded, id))
        val upgraded = reload(old, LocalProfile.FULL)
        assertEquals(decoded.copy(
            cosmeticStars = decoded.cosmeticStars + (id to 5),
            mercAdvanceLevels = decoded.mercAdvanceLevels + (id to 11),
        ), upgraded)
        assertSame(upgraded, LocalProfile.FULL.restoreSaved(upgraded))
        val equipped = catalog.equipMercenary(upgraded, id, rightSlot = true)
        assertEquals("merc_mk4", equipped.mercLeftId)
        assertEquals(id, catalog.computeBonuses(equipped).mercRightId)
    }

    @Test fun duplicateOrUnavailableSlotsDoNotSurviveLoadingOrReachCombat() {
        val both = LocalProfile.FULL.initial(null).copy(mercLeftId = id, mercRightId = id)
        val restored = reload(both, LocalProfile.FULL)
        assertEquals(id, restored.mercLeftId)
        assertEquals("", restored.mercRightId)
        assertEquals("", catalog.computeBonuses(both).mercRightId)
        val locked = LocalProfile.ROOKIE.initial(null).copy(mercLeftId = id, mercRightId = "gun_amber")
        val bonuses = catalog.computeBonuses(locked)
        assertTrue(bonuses.mercLeftId.isBlank() && bonuses.mercRightId.isBlank())
    }
}
