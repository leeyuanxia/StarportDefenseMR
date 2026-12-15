package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.PoolKind
import com.starport.defense.mr.domain.model.CombatBonuses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialSkillBalanceTest {
    private fun cast(skill: String, level: Int, entry: String? = null): Pair<BattleSimulation, LiveEnemy> {
        val sim = BattleSimulation(seed = 1203L)
        sim.start(
            StarportCatalog.stages.first(), CombatBonuses(atkFlat = 400, critRate = 0f),
            mapOf("gun" to 1, "singularity" to 1, skill to level), coop = false,
        )
        val enemy = LiveEnemy(
            999, StarportCatalog.enemyMap.getValue("sw_grub"), 0f, 1f, 0f,
            10_000f, 10_000f, 0f, 0f, 0,
            // Stop normal marching without blocking pulls.
            stunTimer = 1f,
        )
        sim.enemies.clear()
        sim.enemies.add(enemy)
        sim.cooldowns["gun"] = 999f
        sim.activeSkills.add(skill)
        sim.cooldowns[skill] = 0f
        if (entry != null) sim.takenEntryIds.add(entry)
        sim.step(.02f)
        return sim to enemy
    }

    private fun assertPull(
        sim: BattleSimulation, enemy: LiveEnemy,
        lateral: Float, rear: Float,
    ) {
        // Isolate one eye and position it on the same depth plane for an exact lateral component.
        val eye = sim.pools.first { it.kind == PoolKind.VORTEX }
        sim.pools.clear()
        sim.pools.add(eye)
        eye.vx = 0f
        eye.vz = 0f
        eye.x = enemy.x + .2f
        eye.z = enemy.z
        val oldX = enemy.x
        val oldZ = enemy.z
        sim.step(.05f)
        assertEquals(lateral, (enemy.x - oldX) / .05f, .00001f)
        assertEquals(rear, (enemy.z - oldZ) / .05f, .00001f)
        assertTrue(enemy.slowTimer > 0f)
    }

    @Test fun everyWindLevelUsesReducedPullAndSeventyPercentTravelWithoutDamagePenalty() {
        for (level in 1..31) {
            val (sim, enemy) = cast("singularity", level)
            val eye = sim.pools.first()
            assertEquals(400f * 1.15f * (1f + (level - 1) * .045f) * .30f, eye.dps, .001f)
            assertEquals(-.434f, eye.vx, .0001f)
            assertEquals(.322f, eye.vz, .0001f)
            val multiplier = if (level == 31) 2f else 1f
            assertPull(sim, enemy, (if (level < 6) .09f else .126f) * multiplier, (if (level < 6) .168f else .216f) * multiplier)
        }
    }

    @Test fun upgradedWindAndComboEyesUseTheSameBaseFactor() {
        val (upgraded, target) = cast("singularity", 6)
        assertPull(upgraded, target, .126f, .216f)
        val (maxed, slowed) = cast("singularity", 31)
        assertEquals(2, maxed.pools.size)
        assertTrue(slowed.slowTimer > 0f)
        assertPull(maxed, slowed, .252f, .432f)
        val (frost, other) = cast("zero_field", 14, "zero_vortex")
        assertPull(frost, other, .09f, .168f)
    }

    @Test fun crawlerHalvesBaseContactDamageAndKeepsSpeedAndEvolution() {
        val (sim, target) = cast("crawler", 1)
        val car = sim.crawlers.single()
        val base = 400f * 1.15f * .625f
        assertEquals("62.5%/s碾压", StarportCatalog.skillMap.getValue("crawler").coeffLabel)
        assertEquals(base, car.damagePerSec, .001f)
        assertEquals(.306f, car.speed, .0001f)
        car.z = target.z
        val hp = target.hp
        sim.step(.05f)
        assertEquals(base * .05f, hp - target.hp, .001f)

        val (wave, _) = cast("crawler", 2, "crawler_tank_wave")
        assertEquals(3, wave.crawlers.size)
        wave.crawlers.forEach { assertEquals(400f * 1.15f * 1.045f * 1.55f, it.damagePerSec, .001f) }
    }
}
