package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.CombatBonuses
import org.junit.Assert.*
import org.junit.Test

class SkillGeometryTest {
    private fun enemy(id: Int, x: Float, z: Float) = LiveEnemy(
        id, StarportCatalog.enemyMap.getValue("sw_grub").copy(evasionChance = 0f),
        x, z, 0f, 50_000f, 50_000f, 0f, 0f, 0, stunTimer = 1f,
    )

    private fun ready(skill: String, radiusBonus: Float = 0f) = BattleSimulation(945L).apply {
        start(StarportCatalog.stages.first(), CombatBonuses(
            atkFlat = 300, critRate = 0f, perSkillGemRadiusBonus = mapOf(skill to radiusBonus),
        ), mapOf("gun" to 1, skill to 1), coop = false)
        enemies.clear()
        enemies.add(enemy(900, 0f, if (skill == "crawler") .35f else 1f))
        cooldowns["gun"] = 999f
        activeSkills.add(skill)
        cooldowns[skill] = 0f
    }

    private fun checkEdge(sim: BattleSimulation, halfWidth: Float) {
        val z = sim.enemies.first().z
        val inside = enemy(901, halfWidth - .001f, z)
        val outside = enemy(902, halfWidth + .001f, z)
        // Keep this a width test: auto-aim can otherwise move the lane onto the pair at its edge.
        sim.setPriorityAim(0f, z)
        sim.enemies.addAll(listOf(inside, outside))
        sim.step(.02f)
        assertTrue("No hit within $halfWidth", inside.hp < inside.maxHp)
        assertEquals("Hit outside $halfWidth", outside.maxHp, outside.hp, 0f)
    }

    @Test fun eachVehicleUsesItsOwnFullWidth() {
        for ((entry, width) in listOf(null to .506f, "crawler_armored" to .610f,
            "crawler_tank" to .714f)) {
            val sim = ready("crawler")
            if (entry != null) sim.takenEntryIds.add(entry)
            checkEdge(sim, width * .5f)
        }
    }

    @Test fun lightningJumpsAndBeamHitsUseTheConfiguredBoundaries() {
        checkEdge(ready("arc"), .244f)
        checkEdge(ready("antimatter"), .195f / 2)
        checkEdge(ready("antimatter", 10f), .195f / 2 * 2.5f)
    }

    @Test fun windAddsItsContactMarginExactlyOnceAfterScaling() {
        for (bonus in listOf(0f, 10f)) {
            val sim = ready("singularity", bonus)
            sim.step(0f)
            val eye = sim.pools.single()
            eye.vx = 0f
            eye.vz = 0f
            val base = .241f * (if (bonus == 0f) 1f else 1.8f)
            assertEquals(base, eye.radius, .00001f)
            checkEdge(sim, base + .10f + sim.enemies.first().hitRadius)
        }
    }

    @Test fun bladeWidthCapsAtDoubleAndEachMeteorHasItsOwnRadius() {
        val blade = ready("vibro_blade", 10f)
        blade.step(.01f)
        assertEquals(.506f * 2, blade.bullets.single().hitWidth * 2, .00001f)
        val barrage = ready("star_barrage")
        barrage.step(.01f)
        val drops = barrage.effects.filter { it.kind == BattleSimulation.EffectKind.METEOR }
        assertEquals(3, drops.size)
        drops.forEach { assertEquals(.30f, it.radius, .00001f) }
    }
}
