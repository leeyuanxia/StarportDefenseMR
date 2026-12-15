package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.model.BattleModeConfig
import com.starport.defense.mr.domain.model.BattleOverlay
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.DraftMode
import com.starport.defense.mr.domain.model.SortieMode
import org.junit.Assert.*
import org.junit.Test

/** Replay the stage 6, seed 945 event sequences from the modal focus audit. */
class BattleModalGuardTest {
    private fun start(
        sim: BattleSimulation = BattleSimulation(945L),
        special: Boolean = false,
        coop: Boolean = false,
    ) = sim.apply {
        start(
            StarportCatalog.stageMap.getValue(6), CombatBonuses(), mapOf("gun" to 1),
            coop = coop, customSeed = 945L,
            battleMode = if (special) BattleModeConfig(SortieMode.FOG_MAZE, draftMode = DraftMode.SPECIAL_4_2)
                else BattleModeConfig(),
        )
    }

    @Test fun pauseAndResumeCannotDismissSoloDraftAndSinglePickIsFinal() {
        val sim = start()
        sim.openDraft()
        val shown = sim.snapshot().draftOptions
        assertSame(sim.draftOptions, shown)
        sim.pauseBattle()
        sim.resumeBattle()
        sim.requestRetreatConfirm()
        sim.cancelRetreatConfirm()
        sim.openAirdrop()
        sim.claimAirdrop()
        assertEquals(BattleOverlay.DRAFT, sim.overlay)
        assertTrue(sim.paused)
        assertSame(shown, sim.snapshot().draftOptions)
        assertEquals(1, sim.selectedAffixes.size)
        assertFalse(sim.pickDraft(shown.size, shown))
        assertEquals(1, sim.draftPicksLeft)
        assertTrue(sim.pickDraft(0, shown))
        assertEquals(BattleOverlay.NONE, sim.overlay)
        assertFalse(sim.paused)
        assertEquals(0, sim.draftPicksLeft)
        assertTrue(sim.snapshot().draftOptions.isEmpty())
        assertFalse(sim.pickDraft(0, shown))
        assertFalse(sim.refreshDraft(shown))
        sim.pickDraft(0)
        assertEquals(2, sim.selectedAffixes.size)
        assertEquals(1, sim.cardStacks[shown[0].id])
    }

    @Test fun pendingAirdropCannotBeDismissedOrAwardedAgainByOtherActions() {
        val sim = start()
        sim.openAirdrop(3)
        val rewards = sim.snapshot().airdropRewards
        val earned = sim.selectedAffixes.toList()
        assertEquals(3, rewards.size)
        assertEquals(4, earned.size)
        sim.pauseBattle()
        sim.resumeBattle()
        sim.requestRetreatConfirm()
        sim.cancelRetreatConfirm()
        sim.openDraft()
        sim.openAirdrop(3)
        assertEquals(BattleOverlay.AIRDROP, sim.overlay)
        assertSame(rewards, sim.snapshot().airdropRewards)
        assertTrue(sim.airdropPodActive && sim.paused)
        sim.claimAirdrop()
        sim.claimAirdrop()
        assertEquals(earned, sim.selectedAffixes)
        assertEquals(BattleOverlay.NONE, sim.overlay)
        assertFalse(sim.airdropPodActive || sim.paused)
    }

    @Test fun onlyCurrentDisplayedHandMayRefreshOrPick() {
        val sim = start()
        sim.openDraft()
        val original = sim.snapshot().draftOptions
        val budget = sim.freeRefreshLeft
        val copy = original.toList()
        assertEquals(original, copy)
        assertFalse(sim.refreshDraft(copy))
        assertFalse(sim.pickDraft(0, copy))
        assertTrue(sim.refreshDraft(original))
        val next = sim.snapshot().draftOptions
        assertNotSame(original, next)
        assertFalse(sim.refreshDraft(original))
        assertFalse(sim.pickDraft(0, original))
        assertEquals(budget - 1, sim.freeRefreshLeft)
        assertSame(next, sim.draftOptions)
        assertTrue(sim.pickDraft(0, next))
        sim.openDraft()
        assertFalse(sim.pickDraft(0, next))
        assertEquals(1, sim.draftPicksLeft)
        assertEquals(2, sim.selectedAffixes.size)
    }

    @Test fun specialDraftRequiresAnUpdatedHandForSecondPick() {
        val sim = start(special = true)
        sim.openDraft()
        val first = sim.snapshot().draftOptions
        assertEquals(4, first.size)
        assertTrue(sim.pickDraft(0, first))
        val second = sim.snapshot().draftOptions
        assertNotSame(first, second)
        assertFalse(first[0] in second)
        assertFalse(sim.pickDraft(0, first))
        assertFalse(sim.refreshDraft(first))
        sim.pauseBattle()
        sim.resumeBattle()
        sim.openDraft()
        assertSame(second, sim.draftOptions)
        assertEquals(1, sim.draftPicksLeft)
        assertEquals(BattleOverlay.DRAFT, sim.overlay)
        assertTrue(sim.pickDraft(0, second))
        assertFalse(sim.pickDraft(0, second))
        assertEquals(3, sim.selectedAffixes.size)
        assertEquals(BattleOverlay.NONE, sim.overlay)
        assertFalse(sim.paused)
    }

    @Test fun coopAutoPickKeepsRunningAndRejectsLateClick() {
        val sim = start(coop = true)
        sim.openDraft()
        val shown = sim.snapshot().draftOptions
        val expected = shown[sim.hoverDraftIndex].title
        sim.pauseBattle()
        sim.resumeBattle()
        assertFalse(sim.paused)
        assertEquals(BattleOverlay.DRAFT, sim.overlay)
        repeat(210) { sim.step(.05f) }
        assertTrue(expected in sim.selectedAffixes)
        assertFalse(sim.pickDraft(0, shown))
        assertEquals(1, sim.selectedAffixes.count { it == expected })
    }

    @Test fun retreatConfirmationOnlyReturnsToPauseAndCannotOverrideResults() {
        val sim = start()
        sim.cancelRetreatConfirm()
        assertEquals(BattleOverlay.NONE, sim.overlay)
        sim.pauseBattle()
        sim.openDraft()
        sim.openAirdrop()
        assertEquals(BattleOverlay.PAUSED, sim.overlay)
        sim.requestRetreatConfirm()
        sim.resumeBattle()
        sim.pauseBattle()
        assertEquals(BattleOverlay.RETREAT_CONFIRM, sim.overlay)
        sim.cancelRetreatConfirm()
        assertEquals(BattleOverlay.PAUSED, sim.overlay)
        assertTrue(sim.paused)
        sim.resumeBattle()
        assertEquals(BattleOverlay.NONE, sim.overlay)
        sim.openDraft()
        val old = sim.snapshot().draftOptions
        sim.finish(false)
        sim.resumeBattle()
        sim.requestRetreatConfirm()
        sim.cancelRetreatConfirm()
        assertFalse(sim.pickDraft(0, old))
        assertEquals(BattleOverlay.RESULT, sim.overlay)
        assertEquals(0, sim.draftPicksLeft)
        sim.stopToLobby()
        sim.pauseBattle()
        assertFalse(sim.refreshDraft(old))
        assertEquals(BattleOverlay.NONE, sim.overlay)
        start(sim).openDraft()
        assertFalse(sim.pickDraft(0, old))
        assertTrue(sim.pickDraft(0, sim.snapshot().draftOptions))
    }
}
