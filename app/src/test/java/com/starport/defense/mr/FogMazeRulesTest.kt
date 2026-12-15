package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.engine.FogMazeRules
import com.starport.defense.mr.domain.engine.RewardRules
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class FogMazeRulesTest {
    private val base = PlayerSaveState(mazeCoins = 120)
    private val won = base.copy(mazeClearedNodes = setOf("start", "n2a"))

    @Test fun starterFundsRelicAndStaleClearsCannotSkipElite() {
        assertNull(FogMazeRules.blockReason(base, "n2a"))
        assertNull(FogMazeRules.blockReason(base, "n2b"))
        for (nodes in listOf(setOf("start"), setOf("start", "n2b"), setOf("start", "n3a"))) {
            val sample = base.copy(mazeClearedNodes = nodes)
            assertNotNull(FogMazeRules.blockReason(sample, "n3b"))
            assertNull(FogMazeRules.buy(sample, "n3b", false))
            assertNotNull(FogMazeRules.battleBlockReason(sample, "boss"))
        }
        assertNotNull(FogMazeRules.blockReason(base, "n3a"))
        assertNotNull(FogMazeRules.blockReason(base, "unknown"))
    }

    @Test fun bothConnectedThirdLayerNodesCanLeadToBossAndRetriesCannotFarmClearedNodes() {
        assertNull(FogMazeRules.battleBlockReason(base, "n2a"))
        assertNotNull(FogMazeRules.battleBlockReason(base, "n2b"))
        assertNotNull(FogMazeRules.battleBlockReason(won, "n2a"))
        assertNotNull(FogMazeRules.battleBlockReason(won, "boss"))
        for (id in listOf("n3a", "n3b")) {
            assertNull(FogMazeRules.blockReason(won, id))
            assertNotNull(FogMazeRules.battleBlockReason(won, id))
            val connected = won.copy(mazeClearedNodes = won.mazeClearedNodes + id)
            assertNull(FogMazeRules.battleBlockReason(connected, "boss"))
            assertNotNull(FogMazeRules.battleBlockReason(
                connected.copy(mazeClearedNodes = connected.mazeClearedNodes + "boss"), "boss"))
        }
    }

    @Test fun shopDeductsOnceAndAlwaysGivesPurpleOnFirstTier() {
        assertNull(FogMazeRules.buy(won, "n3a", false))
        val poor = won.copy(mazeCoins = RewardRules.MAZE_SHOP_PRICE - 1)
        assertNotNull(FogMazeRules.blockReason(poor, "n3b"))
        assertNull(FogMazeRules.buy(poor, "n3b", false))
        val enough = won.copy(mazeCoins = RewardRules.MAZE_SHOP_PRICE)
        val purchase = requireNotNull(FogMazeRules.buy(enough, "n3b", false, Random(13)))
        assertEquals(0, purchase.save.mazeCoins)
        assertEquals(4, purchase.gem.rarity)
        assertEquals(enough.gemBag + purchase.gem, purchase.save.gemBag)
        assertTrue("n3b" in purchase.save.mazeClearedNodes)
        assertNull(FogMazeRules.buy(purchase.save.copy(mazeCoins = 999), "n3b", false))
    }

    @Test fun allShopTiersMatchThePreviewExactly() {
        for (tier in 1..15) {
            val expected = if (tier <= 5) 0 else if (tier <= 8) 5 else 10
            val rolls = (0..99).map { FogMazeRules.shopRarity(tier, it) }
            assertEquals(expected, FogMazeRules.yellowPercent(tier))
            assertEquals(expected, rolls.count { it == 5 })
            assertEquals(100 - expected, rolls.count { it == 4 })
        }
    }

    @Test fun earnedTierSurvivesSaveAndCapsShopAfterSwitchingOutOfPractice() {
        val late = won.copy(stageStars = mapOf(80 to 3))
        assertEquals(9, FogMazeRules.shopTier(late, false))
        assertEquals(8, FogMazeRules.shopTier(late, true))
        val practiceClear = late.copy(mazeEliteTier = 8)
        val json = PlayerSaveCodec.toJson(practiceClear)
        val restored = PlayerSaveCodec.fromJson(JSONObject(json.toString()))
        assertEquals(8, restored.mazeEliteTier)
        assertEquals(8, FogMazeRules.shopTier(restored, false))
        assertEquals(8, FogMazeRules.shopTier(restored, true))
        json.remove("mazeEliteTier")
        val legacy = PlayerSaveCodec.fromJson(json)
        assertEquals(0, legacy.mazeEliteTier)
        assertNull(FogMazeRules.blockReason(legacy, "n3b"))
        assertEquals(9, FogMazeRules.shopTier(legacy, false))
    }
}
