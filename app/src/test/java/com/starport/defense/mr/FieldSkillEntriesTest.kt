package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.MoveLayer
import org.junit.Assert.*
import org.junit.Test

/** One-entry core grants bypass the selection prerequisites but execute actual cards.
 * Keep the run tier identical across cases so its generic bonus cannot mask a missing effect. */
class FieldSkillEntriesTest {
    private fun dummy(id: Int, x: Float = 0f, flying: Boolean = false, dodge: Float = 0f): LiveEnemy {
        val base = StarportCatalog.enemyMap.getValue("sw_grub")
        val spec = base.copy(evasionChance = dodge, layer = if (flying) MoveLayer.FLYING else base.layer)
        return LiveEnemy(id, spec, x, 1f, 0f, 100_000f, 100_000f, 0f, 0f, 0)
    }

    private fun cast(id: String, level: Int, vararg cards: String, targets: List<LiveEnemy> = listOf(dummy(701))) =
        BattleSimulation(1204L).apply {
            val stats = CombatBonuses(atkFlat = 100, critRate = 0f, initialLearnedSkillsFromCores = listOf(id),
                coreGrantedEntriesBySkill = mapOf(id to cards.map { listOf(it) }))
            start(StarportCatalog.stageMap.getValue(7), stats, mapOf("gun" to 1, id to level), coop = false)
            assertTrue(takenEntryIds.containsAll(cards.toList()))
            this.enemies.clear()
            this.enemies.addAll(targets)
            cooldowns["gun"] = 999f
            cooldowns[id] = 0f
            step(0f)
        }

    @Test fun giantAimsAtTwoAvailableRearTargetsAndOnlyTheThreeFragmentsGetTheShardBonus() {
        val sim = cast("cryo", 14, "cryo_scatter", "cryo_mega", "cryo_mini_dmg", "cryo_slow_heavy")
        val cone = sim.bullets.single()
        assertEquals(2.90f * BattleSimulation.SKILL_PROJECTILE_SPEED_SCALE * .70f, cone.vz, .0001f)
        val normal = cast("cryo", 14, "cryo_scatter", "cryo_mega", "cryo_slow_heavy")
        assertEquals(normal.bullets.single().damage, cone.damage, .001f)
        sim.enemies.removeAll { it.id != 701 }
        sim.enemies.add(dummy(702, -.4f).copy(z = 1.9f))
        sim.enemies.add(dummy(703, .4f, flying = true).copy(z = 1.9f))
        sim.enemies.add(dummy(704, .2f).copy(z = .6f))
        sim.enemies.add(dummy(705, -.5f).copy(z = 1f))
        sim.enemies.add(dummy(706, -.6f).copy(z = 2f, burrowed = true))
        sim.enemies.add(dummy(707, .6f).copy(z = 2f, hp = 0f))
        cone.z = 1f
        sim.step(0f)
        val pieces = sim.bullets.filter { it.fragment }
        assertEquals(3, pieces.size)
        assertTrue(pieces.all { it.cryoConeFragment })
        assertEquals(100f * .1f * 1.8f, pieces.first().damage, .001f)
        val children = sim.bullets.filter { it.isSplitChild && !it.fragment }
        assertEquals(2, children.size)
        assertTrue(children.all { !it.isSuper && it.damage == cone.damage && it.hitIds.contains(701) })
        assertTrue(children.all { it.vz > 0f && it.pierceLeft == cone.pierceLeft + 1 })
        assertEquals(-.4f / .9f, children.minOf { it.vx / it.vz }, .001f)
        assertEquals(.4f / .9f, children.maxOf { it.vx / it.vz }, .001f)
        assertNotSame(children.first().hitIds, children.last().hitIds)
        sim.bullets.retainAll(children)
        sim.enemies.add(dummy(708))
        sim.step(.001f)
        assertEquals(2, sim.bullets.count { !it.fragment })
        assertEquals(6, sim.bullets.count { it.fragment })
    }

    @Test fun noRearTargetOnFirstContactStillAllowsSplittingOnLaterHits() {
        val sim = cast("cryo", 14, "cryo_mega", "cryo_scatter")
        sim.enemies.removeAll { it.id != 701 }
        val giant = sim.bullets.single()
        giant.z = 1f
        sim.step(0f)
        assertTrue(sim.bullets.none { it.isSplitChild && !it.fragment })
        val second = dummy(702).copy(z = 1.5f)
        sim.enemies.add(second)
        sim.enemies.add(dummy(703, .4f).copy(z = 2.1f))
        giant.z = second.z
        sim.step(0f)
        val child = sim.bullets.single { it.isSplitChild && !it.fragment }
        assertTrue(second.id in child.hitIds && child.vz > 0f && child.vx > 0f)
        assertEquals(3, sim.bullets.count { it.cryoConeFragment })
    }

    @Test fun evasionDoesNotTriggerIceControlOrChildCasts() {
        val e = dummy(707, dodge = 1f)
        val sim = cast("cryo", 26, "cryo_mega", "cryo_scatter", targets = listOf(e))
        sim.bullets.single().z = e.z
        sim.step(.001f)
        assertEquals(0, e.frostbiteStacks)
        assertFalse(e.isFrozenAny)
        assertTrue(sim.pools.isEmpty())
        assertTrue(sim.bullets.none { it.isSplitChild })
    }

    @Test fun zeroExpiryDamagesGroundAndEmitsFourPiercingShards() {
        val ground = dummy(704)
        val air = dummy(705, flying = true)
        val sim = cast("zero_field", 10, "zero_eye", "zero_end_boom", "zero_shards", "zero_shard_pierce",
            targets = listOf(ground, air))
        val p = sim.pools.single()
        p.life = .005f
        sim.step(.01f)
        assertTrue(ground.slowTimer > 1.5f)
        assertTrue(ground.hp < ground.maxHp - p.dps * .09f)
        assertTrue(ground.hp > ground.maxHp - p.dps * .20f)
        assertEquals(4, sim.bullets.size)
        assertTrue(sim.bullets.all { it.sourceSkill == "zero_field" && it.pierceLeft == 5 })
        assertTrue(sim.bullets.all { it.damage == 10f })
        sim.step(.01f)
        assertTrue(sim.bullets.all { it.pierceLeft == 4 })
        assertTrue(ground.isFrozenAny)
        assertEquals(air.maxHp, air.hp, 0f)
        assertFalse(air.isFrozenAny)
    }

    @Test fun windLifetimeAndFinalEyeNeverRecurse() {
        val sim = cast("singularity", 14, "wind_end_big", "wind_double")
        assertEquals(2, sim.pools.size)
        val p = sim.pools.first()
        assertEquals(cast("singularity", 14).pools.single().maxLife * .5f, p.maxLife, .001f)
        sim.pools.forEach { it.life = .005f }
        sim.step(.01f)
        assertEquals(2, sim.pools.size)
        assertTrue(sim.pools.all { it.finalEye && it.radius > p.radius })
        sim.pools.forEach { it.life = .005f }
        sim.step(.01f)
        assertTrue(sim.pools.isEmpty())
    }

    @Test fun extraCrawlerWavesAndFireTrailRequireTheirOwnCards() {
        val sim = cast("crawler", 14, "crawler_combo", "crawler_combo_plus")
        assertEquals(4, sim.crawlers.size)
        assertTrue(sim.crawlers.none { it.leavesFire })
        val wave = cast("crawler", 14, "crawler_tank_wave", "crawler_tar_fire")
        wave.step(.05f)
        assertTrue(wave.crawlers[0].z > wave.crawlers[1].z)
        assertEquals(1, wave.pools.count { it.crawlerTar })
        assertTrue(wave.pools.single().z > wave.crawlers.first().z)
    }

    @Test fun flightSharesTargetsOnlyAfterExhaustingThemAndHoversBeforeReleasingSaws() {
        val flyer = dummy(705, .4f, true)
        val sim = cast("swarm_drone", 22, "drone_hover", "drone_saw", "drone_blade",
            targets = listOf(dummy(701), dummy(702, .2f), flyer, dummy(703, -.3f), dummy(704, .5f)))
        val d = sim.drones.first()
        assertSame(flyer, d.target)
        assertEquals(5, sim.drones.map { it.target?.id }.toSet().size)
        sim.drones.retainAll { it === d }
        flyer.hp = 0f
        d.bladeIn = .005f
        sim.step(.01f)
        assertNotSame(flyer, d.target)
        assertTrue(sim.bullets.any { it.sourceSkill == "vibro_blade" && it.isSplitChild })
        val x = d.x
        val z = d.z
        d.life = .01f
        sim.step(.01f)
        assertTrue(d.hovering)
        assertEquals(4f, d.life, .001f)
        sim.step(.05f)
        assertEquals(x, d.x, .00001f)
        assertEquals(z, d.z, .00001f)
        assertTrue(sim.bullets.none { it.sawSpin != 0f })
        d.life = .005f
        sim.step(.01f)
        assertTrue(sim.drones.isEmpty())
        assertEquals(2, sim.bullets.count { it.sawSpin != 0f && it.visualScale == 2f })
    }

    @Test fun bladeStormAddsBothDimensionsWhileChaosChangesOrigins() {
        val sim = cast("vibro_blade", 14, "blade_storm", "blade_chaos")
        assertEquals(3, sim.bullets.size)
        assertEquals(3, sim.bullets.map { it.x to it.z }.distinct().size)
        sim.bullets.clear()
        repeat(3) { sim.step(.05f) }
        assertTrue(sim.bullets.isEmpty())
        sim.step(.05f)
        assertEquals(3, sim.bullets.size)
    }

    @Test fun frostShockwaveTriggersOnThirdContactButLeavesDirectHitsUnchanged() {
        val sim = cast("vibro_blade", 14, "blade_wave", "blade_frost_wave",
            targets = listOf(dummy(701), dummy(702), dummy(703)))
        val shot = sim.bullets.single()
        assertEquals(cast("vibro_blade", 14).bullets.single().damage, shot.damage, .001f)
        shot.z = 1f
        sim.step(.001f)
        assertTrue(sim.enemies.all { it.isFrozenAny })
    }
}
