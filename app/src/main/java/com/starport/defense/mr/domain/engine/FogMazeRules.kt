package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.catalog.SortieRoute
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.GemItem
import com.starport.defense.mr.domain.model.PlayerSaveState
import com.starport.defense.mr.domain.model.SortieMode
import kotlin.random.Random

/** Map preview, lobby actions, shop settlement and battle retries use the same route check. */
internal object FogMazeRules {
    fun blockReason(save: PlayerSaveState, nodeId: String): String? {
        val nodes = StarportCatalog.fogMazeNodes
        val target = nodes.firstOrNull { it.id == nodeId } ?: return "未找到迷宫节点"
        if (target.kind == "start") return "请选择前方节点"
        if (target.id in save.mazeClearedNodes) return "该节点已完成，请选择其他节点或重置星图"

        // Only a cleared path originating at the entrance counts, even for older skipped-node saves.
        val reached = mutableSetOf<String>()
        for (node in nodes.sortedBy { it.layer }) {
            if (node.kind == "start" || node.id in reached && node.id in save.mazeClearedNodes) {
                reached += node.nextIds
            }
        }
        val eliteWon = nodes.any { it.kind == "elite" && it.id in reached && it.id in save.mazeClearedNodes }
        if (!eliteWon && target.kind in listOf("shop", "heal", "boss")) return "请先通关本轮精英节点"
        if (nodeId !in reached) return if (target.kind == "boss") "请先完成补给或商店节点" else "请先完成相连的前置节点"
        if (target.kind == "shop" && save.mazeCoins < RewardRules.MAZE_SHOP_PRICE) {
            return "迷宫币不足，还需 ${RewardRules.MAZE_SHOP_PRICE - save.mazeCoins} 币"
        }
        return null
    }

    fun battleBlockReason(save: PlayerSaveState, nodeId: String): String? {
        val node = StarportCatalog.fogMazeNodes.firstOrNull { it.id == nodeId }
        if (node?.kind != "elite" && node?.kind != "boss") return "请选择精英或首领战斗节点"
        return blockReason(save, nodeId)
    }

    fun shopTier(save: PlayerSaveState, practice: Boolean): Int {
        val route = SortieRoute.select(save, SortieMode.FOG_MAZE, practice).tier
        // Clearing a practice elite does not unlock a higher shop by toggling back to normal.
        return if (save.mazeEliteTier > 0) minOf(route, save.mazeEliteTier) else route
    }

    fun yellowPercent(tier: Int): Int = when {
        tier >= 9 -> 10
        tier >= 6 -> 5
        else -> 0
    }

    fun shopRarity(tier: Int, roll: Int): Int {
        require(roll in 0..99)
        return if (roll < yellowPercent(tier)) 5 else 4
    }

    data class Purchase(val save: PlayerSaveState, val gem: GemItem)

    fun buy(
        save: PlayerSaveState,
        nodeId: String,
        practice: Boolean,
        rng: Random = Random.Default,
    ): Purchase? {
        if (StarportCatalog.fogMazeNodes.none { it.id == nodeId && it.kind == "shop" }) return null
        if (blockReason(save, nodeId) != null) return null
        val rarity = shopRarity(shopTier(save, practice), rng.nextInt(100))
        val gem = StarportCatalog.rollGem(rarity, rng = rng)
        return Purchase(save.copy(
            mazeCoins = save.mazeCoins - RewardRules.MAZE_SHOP_PRICE,
            gemBag = save.gemBag + gem,
            mazeClearedNodes = save.mazeClearedNodes + nodeId,
        ), gem)
    }
}
