package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.EffectKind
import com.starport.defense.mr.domain.engine.BattleSimulation.VfxKind
import com.starport.defense.mr.domain.engine.Reinforcement
import com.starport.defense.mr.domain.model.CombatBonuses
import org.junit.Assert.*
import org.junit.Test

class GateSpawnTest {
    private fun battle(seed: Long, stage: Int = 1) = BattleSimulation(seed).apply {
        start(StarportCatalog.stageMap.getValue(stage),
            CombatBonuses(atkFlat = 1, mercLeftId = "", mercRightId = ""), mapOf("gun" to 1), false)
        activeSkills.clear()
        cooldowns["gun"] = 9999f
    }

    @Test fun allThreeOpeningPositionsAndTheNextWaveCanReachBothGapsAndEdges() {
        fun sample(seed: Long): List<Float> {
            val sim = battle(seed)
            val opening = sim.enemies.map { it.x }
            assertEquals(3, opening.size)
            assertTrue(sim.enemies.all { it.z == BattleSimulation.SPAWN_Z })
            assertEquals(opening, sim.pendingVfx.filter { it.kind == VfxKind.SPAWN }.map { it.x })
            sim.enemies.clear()
            sim.pendingVfx.clear()
            repeat(80) { sim.step(.05f) }
            assertEquals(2, sim.wave)
            val puff = sim.pendingVfx.single { it.kind == VfxKind.SPAWN }
            assertEquals(BattleSimulation.SPAWN_Z, puff.z, 0f)
            assertEquals(sim.enemies.single().x, puff.x, 0f)
            return opening + puff.x
        }

        // Spread the seeds over 64 bits. Small consecutive Kotlin seeds share early RNG bits.
        val seeds = kotlin.random.Random(32179)
        val samples = List(128) { sample(seeds.nextLong()) }
        assertEquals(sample(42L), sample(42L))
        for (index in 0..3) {
            val xs = samples.map { it[index] }
            assertTrue(xs.all { it in -0.88f..0.88f })
            for (sign in listOf(-1, 1)) {
                assertTrue("gap $sign, position $index", xs.any { it * sign in 0.20f..0.38f })
                assertTrue("edge $sign, position $index", xs.any { it * sign > .76f })
            }
        }
        // Allow occasional fallback when all retries happen to overlap a prior arrival.
        assertTrue(samples.count { row ->
            row.take(3).sorted().zipWithNext().all { (a, b) -> b - a >= .14999f }
        } >= 125)
    }

    @Test fun sharedSeedReplaysTheSameGatePositionsOnBothCoopPeers() {
        val host = BattleSimulation(9L)
        val peer = BattleSimulation(4096L)
        fun opening(sim: BattleSimulation, seed: Long): List<Pair<Float, Float>> {
            sim.start(StarportCatalog.stageMap.getValue(5), CombatBonuses(), mapOf("gun" to 1),
                coop = true, customSeed = seed)
            return sim.enemies.map { it.x to it.z }
        }
        for (seed in 1L..32L) {
            val row = opening(host, seed)
            assertEquals(3, row.size)
            assertEquals(row, opening(peer, seed))
            assertEquals(row, opening(host, seed))
        }
    }

    @Test fun eliteAndBossWarningsFollowTheirSpawnPoints() {
        val sim = battle(322L, stage = 5)
        val anchor = sim.enemies.first().apply { stunTimer = 999f }
        val seen = mutableListOf<String>()
        repeat(4250) {
            // Keep the normal wave clock running without accumulating a horde.
            sim.enemies.clear()
            sim.enemies.add(anchor)
            sim.pendingVfx.clear()
            sim.step(.05f)
            val enemy = sim.enemies.singleOrNull { it.isElite || it.isBoss } ?: return@repeat
            seen.add(enemy.spec.id)
            val spawn = sim.pendingVfx.single { it.kind == VfxKind.SPAWN && it.x == enemy.x }
            assertEquals(BattleSimulation.SPAWN_Z, spawn.z, 0f)
            val ring = sim.effects.single { it.warning && it.kind == EffectKind.SHOCKWAVE }
            assertEquals(spawn.x, ring.x, 0f)
            assertEquals(spawn.z, ring.z, 0f)
            if (enemy.isBoss) {
                val alert = sim.pendingVfx.single { it.kind == VfxKind.BOSS_WARN }
                assertEquals(spawn.x, alert.x, 0f)
                assertEquals(spawn.z, alert.z, 0f)
            }
        }
        assertEquals(sim.stage.eliteIds + sim.stage.bossIds, seen)
    }

    @Test fun reinforcementsKeepTheRequestedLocation() {
        val sim = battle(52L)
        sim.pendingVfx.clear()
        sim.queueReinforcement(Reinforcement("sw_grub", -.32f, 1.26f))
        sim.step(.05f)
        val child = sim.enemies.single { it.auxiliary }
        val spawn = sim.pendingVfx.single { it.kind == VfxKind.SPAWN }
        assertEquals(-.32f, child.x, 0f)
        assertEquals(1.26f, child.z, 0f)
        assertEquals(child.x, spawn.x, 0f)
        assertEquals(child.z, spawn.z, 0f)
    }
}
