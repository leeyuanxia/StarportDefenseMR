package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.engine.GlobalRescue
import com.starport.defense.mr.domain.model.*

/** One source for the sortie preview, the stage started and its payout tier. */
data class SortieRoute(val stage: Int, val tier: Int, val practice: Boolean) {
    companion object {
        fun select(
            save: PlayerSaveState, mode: SortieMode, training: Boolean,
            rescueDifficulty: Int = 1,
        ): SortieRoute {
            if (mode == SortieMode.RESCUE) {
                return SortieRoute(GlobalRescue.checkpoint(rescueDifficulty), rescueDifficulty, false)
            }
            val unlocked = StarportCatalog.sideModeTier(save)
            val practice = training && mode.supportsPractice
            val selected = save.selectedStageId.coerceIn(1, 150)
            val stage = when {
                practice -> (unlocked - 2).coerceAtLeast(0) * 10 + 1
                mode == SortieMode.CAMPAIGN || mode == SortieMode.ELITE || mode == SortieMode.ENDLESS -> selected
                else -> maxOf(selected, (unlocked - 1) * 10 + 1)
            }
            return SortieRoute(stage, minOf(unlocked, (stage - 1) / 10 + 1), practice)
        }

        fun goal(mode: SortieMode): Int = when (mode) {
            SortieMode.ELITE -> 8
            SortieMode.TRIAL -> 6
            else -> 5
        }

        /** Preview and confirmation both go through the catalog. Never change display cosmetics. */
        fun trySlot(s: PlayerSaveState, id: String): Pair<PlayerSaveState, String>? {
            val c = StarportCatalog.cosmetics.firstOrNull { it.id == id } ?: return null
            if (!StarportCatalog.isCosmeticUnlocked(s, id) || c.isPrismatic) return null
            val groups = when (c.category) {
                CosmeticCategory.COMMANDER -> s.equippedSkinGroups
                CosmeticCategory.CORE -> s.equippedCoreGroups
                else -> return null
            }
            if (groups.any { id in it.regularIds }) return null
            val result = if (c.category == CosmeticCategory.COMMANDER) StarportCatalog.toggleCommanderSkinSlot(s, c)
                else StarportCatalog.toggleCoreSlot(s, c)
            return result.takeIf { it.first != s }
        }
    }
}
