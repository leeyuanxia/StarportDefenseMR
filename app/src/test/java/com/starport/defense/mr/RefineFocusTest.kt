package com.starport.defense.mr

import com.starport.defense.mr.domain.model.AppMode
import com.starport.defense.mr.domain.model.BattleOverlay
import com.starport.defense.mr.domain.model.ConsoleTab
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.GemItem
import com.starport.defense.mr.domain.model.PendingRefine
import com.starport.defense.mr.domain.model.PlayerSaveState
import com.starport.defense.mr.state.StarportViewModel.ModalKind
import com.starport.defense.mr.state.StarportViewModel.UiState
import org.junit.Assert.*
import org.junit.Test

class RefineFocusTest {
    private val gem = GemItem("focus", EquipSlot.HELMET, 2, 5, "hp_pct_dmg", "A", "A", .01f)
    private val roll = PendingRefine(0, gem.slot, gem.colIndex, gem, gem, "hp_pct_dmg", "A", "A", .01f, newIsCore = false)
    private val start = UiState(save = PlayerSaveState(), selectedGemSlot = gem.slot, selectedGemCol = gem.colIndex)

    @Test fun everyModalSuppressesItsBackgroundTargets() {
        for (mode in AppMode.entries) for (kind in ModalKind.entries) {
            for (overlay in BattleOverlay.entries) for (brief in listOf(false, true)) {
                val ui = start.copy(
                    appMode = mode, modal = kind, briefOpenInBattle = brief,
                    battle = start.battle.copy(overlay = overlay),
                )
                val lobby = mode == AppMode.LOBBY
                val blocked = if (lobby) kind != ModalKind.NONE else brief || overlay != BattleOverlay.NONE
                val label = "$mode $kind $overlay brief=$brief"
                assertEquals(label, lobby && kind != ModalKind.NONE, ui.lobbyModalOpen)
                assertEquals(label, blocked, ui.backgroundBlocked)
                assertEquals(label, !lobby && !blocked, ui.battleControlsActive)
            }
        }
    }

    @Test fun incomingBattleOverlayPreemptsBriefWithoutReopeningItLater() {
        val open = start.copy(appMode = AppMode.entries.first { it != AppMode.LOBBY }, briefOpenInBattle = true)
        for (overlay in BattleOverlay.entries) {
            val next = open.withBattleSnapshot(open.battle.copy(overlay = overlay))
            assertEquals(overlay == BattleOverlay.NONE, next.briefOpenInBattle)
            assertFalse(next.battleControlsActive)
            if (overlay != BattleOverlay.NONE) {
                val restored = next.withBattleSnapshot(next.battle.copy(overlay = BattleOverlay.NONE))
                assertFalse(restored.briefOpenInBattle)
                assertTrue(restored.battleControlsActive)
            }
        }
    }

    @Test fun switchingToAnotherRollOrConfirmationNeverRestoresTheBackground() {
        val guard = start.copy(modal = ModalKind.REFINE_GUARD_CONFIRM, refineGuardGem = gem)
        val result = guard.copy(modal = ModalKind.REFINE_COMPARE, pendingRefine = roll)
        val next = result.copy(pendingRefine = roll.copy(rollNonce = 2))
        val confirmAgain = next.copy(modal = ModalKind.REFINE_GUARD_CONFIRM)
        for (step in listOf(guard, result, next, confirmAgain)) assertTrue(step.lobbyModalOpen)
        val closed = confirmAgain.copy(modal = ModalKind.NONE, pendingRefine = null, refineGuardGem = null)
        assertFalse(closed.lobbyModalOpen)
        assertEquals(start.selectedGemSlot, closed.selectedGemSlot)
        assertEquals(start.selectedGemCol, closed.selectedGemCol)
    }

    @Test fun onlyTheCurrentlyShownRewardMaySpendAgain() {
        val result = start.copy(modal = ModalKind.GACHA_RESULT, gachaBannerId = "gem", gachaAnimNonce = 8)
        assertTrue(start.canRequestReward("gem", null))
        assertFalse(start.canRequestReward("gem", 8))
        assertTrue(result.canRequestReward("gem", 8))
        assertFalse(result.canRequestReward("gem", null))
        assertFalse(result.canRequestReward("gem", 7))
        assertFalse(result.canRequestReward("other", 8))
        val confirm = result.copy(modal = ModalKind.MERGE_ALL_CONFIRM)
        assertFalse(confirm.canRequestReward("gem", 8))
        assertFalse(confirm.canRequestReward("gem", null))
    }

    @Test fun queuedRepeatCannotSpendAgainAfterResultChangesOrCloses() {
        val current = start.copy(modal = ModalKind.REFINE_COMPARE, pendingRefine = roll)
        assertTrue(current.canRepeatRefine(roll))
        assertFalse(current.copy(pendingRefine = roll.copy(rollNonce = 2)).canRepeatRefine(roll))
        assertFalse(current.copy(modal = ModalKind.REFINE_GUARD_CONFIRM).canRepeatRefine(roll))
        assertFalse(start.canRepeatRefine(roll))
    }

    @Test fun inventoryAndMatrixCannotBypassTheActiveModalOrConfirmAStalePrompt() {
        val armory = start.copy(activeTab = ConsoleTab.ARMORY, selectedGemCol = 0,
            save = PlayerSaveState(gemPresets = listOf(mapOf(gem.slot to listOf(gem)))))
        val inventory = armory.copy(armorySub = 3, save = PlayerSaveState(gemBag = listOf(gem)))
        assertFalse(armory.canStartRefine(gem, false))
        assertFalse(armory.copy(armorySub = 3).canStartRefine(gem, true))
        val legacy = inventory.save.copy(gemPresets = listOf(emptyMap(), mapOf(gem.slot to listOf(gem))))
        assertFalse(inventory.copy(save = legacy).canStartRefine(gem, true))
        assertFalse(armory.canStartRefine(gem.copy(uid = "different"), false))
        assertFalse(armory.canStartRefine(gem, true))
        assertTrue(inventory.canStartRefine(gem, true))
        assertFalse(inventory.canStartRefine(gem, false))
        for (kind in ModalKind.entries.filter { it != ModalKind.NONE }) {
            assertFalse(armory.copy(modal = kind).canStartRefine(gem, false))
            assertFalse(inventory.copy(modal = kind).canStartRefine(gem, true))
        }
        val guard = inventory.copy(modal = ModalKind.REFINE_GUARD_CONFIRM, refineGuardGem = gem)
        assertTrue(guard.canConfirmRefine(gem))
        assertFalse(guard.canConfirmRefine(gem.copy()))
        assertFalse(guard.copy(modal = ModalKind.REFINE_COMPARE).canConfirmRefine(gem))
        assertFalse(inventory.canConfirmRefine(gem))
    }
}
