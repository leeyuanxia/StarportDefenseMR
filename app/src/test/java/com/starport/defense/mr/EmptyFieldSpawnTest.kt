package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.model.BattleModeConfig
import com.starport.defense.mr.domain.model.BattleOverlay
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.SortieMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmptyFieldSpawnTest {
    private val stageOne = StarportCatalog.stageMap.getValue(1)
    private val testBonuses = CombatBonuses(atkFlat = 1, critRate = 0f, wallMaxHp = 5_000_000)

    private fun start(
        sim: BattleSimulation = BattleSimulation(613L),
        mode: SortieMode = SortieMode.CAMPAIGN,
        coop: Boolean = false,
    ): BattleSimulation = sim.apply {
        start(stageOne, testBonuses, mapOf("gun" to 1), coop = coop, battleMode = BattleModeConfig(mode = mode))
        cooldowns["gun"] = 9999f
    }

    private fun BattleSimulation.ticks(count: Int) = repeat(count) { step(0.05f) }

    @Test
    fun finalKillStartsFourSecondBreakAndDraftPausesIt() {
        val sim = start()
        val opening = sim.snapshot()
        assertEquals(1_000, opening.totalRunMonsters)
        assertEquals(3, opening.waveTotalSpawn)
        assertEquals(3, opening.totalSpawnedMonsters)
        assertEquals(24f, opening.xpNeed, 0f)
        sim.enemies.forEach { it.hp = 0f }
        sim.step(.05f)
        assertTrue(sim.enemies.isEmpty())
        assertEquals(BattleOverlay.DRAFT, sim.overlay)
        assertEquals(2, sim.level)
        assertEquals(0f, sim.xp, 0f)
        assertEquals(48f, sim.xpNeed, 0f)
        val clearedAt = sim.elapsedSec
        assertEquals(4, sim.snapshot().nextWaveCountdown)
        sim.ticks(140)
        assertEquals(clearedAt, sim.elapsedSec, .0001f)
        assertEquals(4, sim.snapshot().nextWaveCountdown)
        sim.pickDraft(0)
        sim.ticks(79)
        assertEquals(1, sim.wave)
        assertTrue(sim.enemies.isEmpty())
        assertEquals(1, sim.snapshot().nextWaveCountdown)
        sim.step(.05f)
        assertEquals(0, sim.snapshot().nextWaveCountdown)
        assertEquals(4f, sim.elapsedSec - clearedAt, .001f)
        assertEquals(2, sim.wave)
        assertEquals(6, sim.waveTotalSpawn)
        assertEquals(5, sim.snapshot().queuedMinions)
        assertEquals(1, sim.waveSpawned)
        assertEquals(4, sim.totalSpawnedMonsters)
        assertEquals(1, sim.enemies.size)
    }

    @Test
    fun firstSpawnLandsOnTheFourSecondFrameAtCommonRefreshRates() {
        assertEquals(4f, BattleSimulation.CLEAR_WAVE_DELAY_SEC, 0f)
        for (hz in listOf(60, 72, 90, 120)) {
            for (speed in 1..2) {
                val sim = start()
                sim.enemies.clear()
                if (speed == 2) sim.toggleSpeed()
                val dt = 1f / hz
                repeat(4 * hz / speed - 1) { sim.step(dt) }
                assertTrue("Early spawn at $hz Hz, speed $speed", sim.enemies.isEmpty())
                sim.step(dt)
                assertEquals("Missed spawn at $hz Hz, speed $speed", 1, sim.enemies.size)
                assertEquals(2, sim.wave)
            }
        }
    }

    @Test
    fun coopAndOtherModesKeepTheSixSecondBreak() {
        for (mode in SortieMode.entries) {
            val sim = start(mode = mode, coop = mode == SortieMode.CAMPAIGN)
            sim.ticks(20) // Co-op deploys a fourth opening unit after the first portal burst.
            sim.enemies.clear()
            assertEquals(mode.name, 6, sim.snapshot().nextWaveCountdown)
            sim.ticks(119)
            assertEquals(mode.name, 1, sim.wave)
            assertTrue(mode.name, sim.enemies.isEmpty())
            sim.ticks(1)
            assertEquals(mode.name, 2, sim.wave)
            assertEquals(mode.name, 1, sim.waveSpawned)
        }
    }

    @Test
    fun clearingJustBeforeNormalDeadlineStillGivesFourSeconds() {
        val sim = start()
        sim.enemies.forEach { it.hp = 999_999f }
        sim.ticks(390) // 19.5s, within half a second of the usual second wave.
        assertEquals(1, sim.wave)
        assertTrue(sim.enemies.isNotEmpty())
        sim.enemies.clear()
        sim.ticks(79)
        assertTrue(sim.enemies.isEmpty())
        assertEquals(1, sim.wave)
        sim.ticks(1)
        assertEquals(2, sim.wave)
        assertEquals(1, sim.waveSpawned)
        assertEquals(4, sim.totalSpawnedMonsters)
    }

    @Test
    fun sameWaveQueueKeepsFeedingAndNextIntervalUsesActualWaveStart() {
        val sim = start()
        sim.enemies.clear()
        sim.ticks(80)
        assertEquals(2, sim.wave)
        val secondAt = sim.elapsedSec
        sim.enemies.clear() // Five more spawns are pending for wave 2.
        assertEquals(0, sim.snapshot().nextWaveCountdown)
        assertEquals(5, sim.snapshot().queuedMinions)
        sim.ticks(12)
        assertEquals(2, sim.wave)
        assertEquals(2, sim.waveSpawned)
        val thirdAt = secondAt + 20f
        repeat(400) {
            if (sim.elapsedSec + .05f < thirdAt) {
                sim.enemies.forEach { it.hp = 999_999f }
                sim.step(.05f)
            }
        }
        assertTrue(sim.enemies.isNotEmpty())
        assertEquals(2, sim.wave)
        assertEquals(9, sim.totalSpawnedMonsters)
        sim.ticks(2)
        assertEquals(3, sim.wave)
        assertEquals(thirdAt, sim.elapsedSec, .11f)
    }

    @Test
    fun emptyBreakUsesBattleSpeedAndIsCancelledByANewArrival() {
        val sim = start(mode = SortieMode.ENDLESS)
        val returning = sim.enemies.first()
        sim.enemies.clear()
        sim.toggleSpeed()
        sim.ticks(45)
        returning.hp = 999_999f
        sim.enemies.add(returning)
        sim.ticks(20)
        assertEquals(1, sim.wave)
        sim.enemies.clear()
        sim.ticks(59)
        assertEquals(1, sim.wave)
        sim.ticks(2)
        assertEquals(2, sim.wave)
        assertEquals(1, sim.waveSpawned)
    }

    @Test
    fun restartCannotCarryOverThePreviousEmptyCountdown() {
        val sim = start()
        sim.enemies.clear()
        sim.ticks(70)
        start(sim)
        sim.enemies.forEach { it.hp = 999_999f }
        sim.ticks(390)
        assertEquals(1, sim.wave)
        assertEquals(3, sim.totalSpawnedMonsters)
        sim.ticks(12)
        assertEquals(2, sim.wave)
    }

    @Test
    fun repeatedClearsKeepFixedMilestonesAndNeverEnqueuePastTheFinalWave() {
        val sim = start(mode = SortieMode.FOG_MAZE)
        // Isolate the director from XP, level-up and loot screens by removing each batch.
        for (tick in 1..4000) {
            sim.enemies.clear()
            sim.step(.05f)
            if (sim.elapsedSec < sim.eliteSpawnTimeSec()) assertFalse(sim.eliteSpawnedThisRun)
            if (sim.elapsedSec < sim.bossSpawnTimeSec()) assertFalse(sim.bossSpawnedThisRun)
            if (sim.overlay == BattleOverlay.RESULT) break
        }
        assertTrue(sim.eliteSpawnedThisRun)
        assertTrue(sim.bossSpawnedThisRun)
        assertEquals(BattleOverlay.RESULT, sim.overlay)
        assertTrue(sim.lastResult?.victory == true)
        assertEquals(sim.maxWaves, sim.wave)
        assertEquals(0, sim.snapshot().nextWaveCountdown)
        assertEquals(sim.totalRunMonsters, sim.totalSpawnedMonsters)
    }
}
