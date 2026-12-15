package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.SortieRoute
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class ForgeIntegrationTest {
    private val t10 = PlayerSaveState(
        selectedStageId = 100, commanderLevel = 100, stageStars = mapOf(90 to 3),
        skillLevels = StarportCatalog.skills.associate { it.id to 30 },
    )

    @Test fun practiceHasItsOwnDropsAndCannotReplaceASelectedMainStage() {
        for (mode in SortieMode.entries.filter { it.supportsPractice }) {
            assertEquals(SortieRoute(81, 9, true), SortieRoute.select(t10, mode, true))
            assertEquals(SortieRoute(100, 10, false), SortieRoute.select(t10, mode, false))
            assertEquals(SortieRoute(1, 1, true), SortieRoute.select(PlayerSaveState(), mode, true))
        }
        assertEquals(SortieRoute(100, 10, false), SortieRoute.select(t10, SortieMode.CAMPAIGN, true))
        assertEquals(SortieRoute(1, 1, false), SortieRoute.select(t10, SortieMode.RESCUE, true))
        val low = t10.copy(selectedStageId = 3)
        assertEquals(1, SortieRoute.select(low, SortieMode.CAMPAIGN, false).tier)
        assertEquals(1, SortieRoute.select(low, SortieMode.ENDLESS, false).tier)
        assertEquals(SortieRoute(3, 1, false), SortieRoute.select(low, SortieMode.ELITE, true))
    }

    @Test fun globalClaimRetainsPartialTargetExcessAndPaysEachCurrencyOnce() {
        val initial = t10.copy(skillFragments = mapOf("gun" to 998))
        val s = DailyForge.refresh(initial)
        val d = s.dailyForge
        val earned = s.copy(dailyForge = d.copy(
            today = d.today.copy(bestWave = 8),
            pending = listOf(DailyForge.reward(10, 30).copy(dayKey = d.dayKey)),
            targets = listOf("gun"),
        ))
        val batch = StarportCatalog.claimAllReadyTasks(earned)
        assertEquals(1, batch.forgePointsGain)
        assertEquals(1000, batch.updatedSave.skillFragments["gun"])
        assertEquals(134, batch.updatedSave.dailyForge.pending.single().fragments)
        val repeated = StarportCatalog.claimAllReadyTasks(batch.updatedSave)
        assertEquals(0, repeated.claimedCount)
        assertEquals(batch.updatedSave, repeated.updatedSave)
        val changed = DailyForge.toggleTarget(batch.updatedSave, "cryo").first
        val full = StarportCatalog.claimAllAvailableRewards(changed)
        assertTrue(full.updatedSave.dailyForge.pending.isEmpty())
        assertEquals(0, full.forgePointsGain)
        assertEquals(1, full.updatedSave.dailyForge.forgeBalance)
        assertTrue((full.updatedSave.skillFragments["cryo"] ?: 0) >= 134)
        assertEquals(0, StarportCatalog.claimAllAvailableRewards(full.updatedSave).claimedCount)
    }

    @Test fun slotPreviewDoesNotChangeStyleOrRemoveAnActiveEffect() {
        val original = StarportCatalog.freshStarterSaveState()
        val next = requireNotNull(SortieRoute.trySlot(original, "cmd_dawn")).first
        assertEquals(original.commanderSkinId, next.commanderSkinId)
        assertEquals(original.coreSkinId, next.coreSkinId)
        assertTrue(next.equippedSkinGroups.any { "cmd_dawn" in it.regularIds })
        assertNull(SortieRoute.trySlot(next, "cmd_dawn"))
        assertNull(SortieRoute.trySlot(next, "cmd_crimson"))
    }
}
