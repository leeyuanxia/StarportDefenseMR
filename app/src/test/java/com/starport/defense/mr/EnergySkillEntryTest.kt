package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveOrb
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import org.junit.Assert.*
import org.junit.Test

class EnergySkillEntryTest {
    private val enemy = StarportCatalog.enemyMap.getValue("sw_grub").copy(
        speedFactor = 0f, weakElements = emptySet(), negativeDurReduce = 0f,
    )
    private fun target(id: Int, x: Float = 0f, z: Float = 1f) =
        LiveEnemy(id, enemy, x, z, 0f, 100_000f, 100_000f, 0f, 0f, 0)

    // Deterministic grants use the same entry application as a draft, without the extra rank per pick.
    private fun battle(skill: String, vararg cards: String) = BattleSimulation(713L).apply {
        val stats = CombatBonuses(
            atkFlat = 100, critRate = 0f, mercLeftId = "", mercRightId = "",
            initialLearnedSkillsFromCores = listOf(skill),
            coreGrantedEntriesBySkill = mapOf(skill to cards.map { listOf(it) }),
        )
        start(StarportCatalog.stages.first(), stats, mapOf(skill to 1), coop = false)
        assertTrue(takenEntryIds.containsAll(cards.toList()))
        enemies.clear()
        enemies.add(target(501))
        cooldowns["gun"] = 999f
        cooldowns[skill] = if (skill == "quantum_orb") 999f else 0f
    }

    private fun BattleSimulation.contacts(unit: LiveEnemy): MutableList<String> {
        val hits = mutableListOf<String>()
        skillContactSink = BattleSimulation.SkillContactSink { enemy, source, _ ->
            if (enemy === unit) hits.add(source)
        }
        return hits
    }

    @Test fun arcAndTrackingLaserOnlyAddTenPercentPerExplosion() {
        fun loss(skill: String, vararg cards: String): Float {
            val sim = battle(skill, *cards)
            val t = sim.enemies.first()
            sim.step(.001f)
            return t.maxHp - t.hp
        }
        val arc = loss("arc")
        assertEquals(arc * 1.10f, loss("arc", "arc_boom"), .03f)
        assertEquals(arc * 1.18f, loss("arc", "arc_boom", "arc_boom_dmg"), .03f)
        val laser = loss("orbital_laser")
        assertEquals(laser * 1.10f, loss("orbital_laser", "laser_focus_boom"), .03f)
    }

    @Test fun arcGridDamageAndDurationDoNotLeakIntoLightningOrParalysis() {
        fun run(vararg grid: String): Pair<Int, Float> {
            val sim = battle("arc", "arc_boom", "arc_matrix", *grid)
            val unit = sim.enemies.first()
            val hits = sim.contacts(unit)
            sim.step(.02f)
            sim.cooldowns["arc"] = 99f
            assertEquals(2, hits.count { it == "arc" })
            assertEquals(1.13f, unit.paralyzeTimer, .002f)
            val before = unit.hp
            repeat(25) { sim.step(.02f) }
            assertTrue(unit.slowTimer > 0f)
            val pulse = before - unit.hp
            repeat(235) { sim.step(.02f) }
            return (hits.count { it == "arc" } - 2) to pulse
        }
        val base = run()
        val extended = run("arc_matrix_dmg", "arc_matrix_dur")
        assertEquals(6, base.first)
        assertEquals(10, extended.first)
        assertEquals(base.second * 5.5f, extended.second, .1f)
    }

    @Test fun shatterReleasesFourIceShotsAndOnlyTheSixPlasmaShotsGetTheParticleBonus() {
        fun cast(vararg extra: String) = battle("arc", "arc_fission", "arc_shatter_ice", *extra).apply {
            enemies.first().deepFreezeTimer = 2f
            enemies.first().freezeTimer = 1f
            step(.02f)
        }
        val plain = cast()
        val sim = cast("arc_particle")
        assertFalse(sim.enemies.first().isFrozenAny)
        val plasma = sim.bullets.filter { it.element == ElementType.ELECTRIC }
        assertEquals(6, plasma.size)
        assertEquals(4, sim.bullets.count { it.element == ElementType.ICE })
        assertTrue(sim.bullets.filter { it.element == ElementType.ICE }.all { it.damage == 10f })
        assertEquals(plain.bullets.first { it.element == ElementType.ELECTRIC }.damage * 1.4f,
            plasma.first().damage, .001f)
        val shot = plasma.first()
        sim.bullets.retainAll { it === shot }
        val other = target(502, shot.x + shot.vx * .02f, shot.z + shot.vz * .02f)
        sim.enemies.add(other)
        sim.step(.02f)
        assertEquals(.48f, other.paralyzeTimer, .002f)
    }

    @Test fun beamDoublesAllSixHitsAndSchedulesThreeUnenhancedCompanions() {
        val sim = battle("antimatter", "beam_charge", "beam_overload", "beam_flash")
        val hits = sim.contacts(sim.enemies.first())
        sim.step(.02f)
        assertEquals(12, hits.count { it == "antimatter" })
        assertEquals(6.2f * 1.5f, sim.cooldowns.getValue("antimatter"), .001f)
        repeat(35) { sim.step(.02f) }
        assertEquals(15, hits.count { it == "antimatter" })
    }

    @Test fun trackingLaserRefractsMarksAndChannelsArcIndependentlyOfItsBonusHitCount() {
        val sim = battle("orbital_laser", "laser_ticks", "laser_refract", "laser_weakpoint", "laser_arc_link")
        val first = sim.enemies.first()
        val other = target(502, .3f).apply { maxHp = 80_000f; hp = maxHp }
        sim.enemies.add(other)
        val hits = sim.contacts(first)
        sim.step(.02f)
        assertTrue(other.hp < other.maxHp)
        assertEquals(.10f, first.vulnerablePct, .001f)
        assertEquals(0f, other.vulnerablePct, 0f)
        repeat(46) { sim.step(.02f) }
        assertEquals(26, hits.count { it == "orbital_laser" })
        assertEquals(4, hits.count { it == "arc" })
        assertEquals(0f, first.vulnerableTimer, .001f)
        val standalone = battle("orbital_laser", "laser_refract")
        val secondary = target(503, .3f).apply { maxHp = 70_000f; hp = maxHp }
        standalone.enemies.add(secondary)
        standalone.step(.02f)
        assertTrue(secondary.hp < secondary.maxHp)
    }

    private fun BattleSimulation.hitWithOrb(count: Int = 1) {
        repeat(count) { orbs.add(LiveOrb(700 + it, 0f, 1f, 501, 1, 100f, 2f)) }
        step(.02f)
    }

    @Test fun chargedBlastOnlyAppliesItsDamageAndParalysisWithinTheActualRadius() {
        fun run(x: Float, vararg extras: String): LiveEnemy {
            val sim = battle("quantum_orb", "orb_boom", *extras)
            val near = target(502, x)
            sim.enemies.add(near)
            sim.hitWithOrb()
            return near
        }
        val normal = run(.2f)
        val charged = run(.2f, "orb_boom_para")
        assertEquals(10f, normal.maxHp - normal.hp, .02f)
        assertEquals((normal.maxHp - normal.hp) * 1.4f, charged.maxHp - charged.hp, .02f)
        assertEquals(.98f, charged.paralyzeTimer, .002f)
        assertEquals(100_000f, run(.47f).hp, .001f)
        assertTrue(run(.47f, "orb_boom_area").hp < 100_000f)
    }

    @Test fun onlyOrbParalysisConductsAndEachDamageEventCanSparkJustOnce() {
        val sim = battle("quantum_orb", "orb_spark", "orb_para")
        val first = sim.enemies.first()
        val second = target(502, .6f)
        val far = target(503, .9f, 2.6f)
        sim.enemies.addAll(listOf(second, far))
        sim.hitWithOrb()
        assertEquals(1.53f, first.paralyzeTimer, .002f)
        val hits = sim.contacts(second)
        fun damage() = sim.applyDamage(first, 5f, ElementType.PHYSICAL, "crawler", allowProc = false)
        damage()
        damage()
        assertEquals(listOf("quantum_orb", "quantum_orb"), hits)
        assertEquals(far.maxHp, far.hp, 0f)
        first.paralyzeTimer = 0f
        damage()
        assertEquals(2, hits.size)
    }

    @Test fun splitRollsOnEachParentBounceAndChildrenDoNotRecursivelyMultiply() {
        val sim = battle("quantum_orb", "orb_perpetual")
        sim.hitWithOrb(128)
        assertTrue(sim.orbs.size in 35..93)
        assertTrue(sim.orbs.all { it.isSecondary && it.jumpsDone == 0 })
        sim.step(.02f)
        assertTrue(sim.orbs.isEmpty())
    }
}
