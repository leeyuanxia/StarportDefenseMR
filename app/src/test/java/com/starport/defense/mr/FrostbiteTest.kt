package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import org.junit.Assert.*
import org.junit.Test

class FrostbiteTest {
    private fun simulation(bonuses: CombatBonuses = CombatBonuses(atkFlat = 100, critRate = 0f)): BattleSimulation {
        val sim = BattleSimulation(135L)
        sim.start(StarportCatalog.stageMap.getValue(1), bonuses, mapOf("gun" to 1, "cryo" to 1),
            coop = false, customSeed = 135L)
        sim.enemies.clear()
        sim.cooldowns["gun"] = 999f
        return sim
    }

    private fun BattleSimulation.target(name: String = "sw_grub", health: Float = 10_000f, shield: Float = 0f) =
        LiveEnemy(700 + enemies.size, StarportCatalog.enemyMap.getValue(name), 0f, 1.6f,
            0f, health, health, shield, shield, 0).also { enemies.add(it) }

    private fun BattleSimulation.frames(n: Int, dt: Float = 0.05f) = repeat(n) { step(dt) }

    @Test fun layersKeepIndependentOneSecondClocksAtAnySkillLevel() {
        val sim = simulation()
        val enemy = sim.target().apply { z = BattleSimulation.SPAWN_Z } // outside mercenary range
        sim.applyFrostbite(enemy, 2)
        sim.frames(10)
        sim.applyFrostbite(enemy, 3)
        sim.frames(9)
        assertEquals(10_000f, enemy.hp, 0.001f)
        sim.frames(1)
        assertEquals(9_992f, enemy.hp, 0.001f)
        sim.frames(10)
        assertEquals(9_980f, enemy.hp, 0.001f)
        sim.applyFrostbite(enemy, 200)
        assertEquals(99, enemy.frostbiteStacks)
        sim.frames(10)
        assertEquals(9_972f, enemy.hp, 0.001f)
        sim.applyFrostbite(enemy, 1)
        sim.frames(10)
        assertEquals(9_584f, enemy.hp, 0.001f)
        assertEquals(99, enemy.frostbiteStacks)
    }

    @Test fun twoTenSecondLayersExpireAtTenAndTwentySecondsAndBothHitOnTheirLastSecond() {
        for (fps in listOf(20, 30, 72, 90, 120)) {
            val sim = simulation()
            val enemy = sim.target()
            fun ticks(count: Int) = repeat(count) { sim.tickNegativeDamage(enemy, 1f / fps) }
            sim.applyFrostbite(enemy, 2, duration = 10f, fromTrail = true)
            ticks(10 * fps - 1)
            assertEquals(2, enemy.frostbiteStacks)
            assertEquals(9_928f, enemy.hp, .01f)
            ticks(1)
            assertEquals("fps=$fps", 9_920f, enemy.hp, 0.01f)
            assertEquals(1, enemy.frostbiteStacks)
            assertEquals(10f, enemy.frostbiteTimer, .0001f)
            ticks(10 * fps - 1)
            assertEquals(1, enemy.frostbiteStacks)
            ticks(1)
            assertEquals("fps=$fps", 9_880f, enemy.hp, .01f)
            assertEquals(0, enemy.frostbiteStacks)
            assertEquals(0f, enemy.frostbiteTimer, 0f)
            sim.applyFrostbite(enemy, 1, duration = 0.8f)
            ticks(fps)
            assertEquals("expiry pays only the last 0.8 seconds", 9_876.8f, enemy.hp, 0.01f)
            assertEquals(0, enemy.frostbiteStacks)
        }
    }

    @Test fun eachLayerKeepsItsModifiedDurationAndOnlyOrdinaryLayersEnableTheStrongerSlow() {
        val sim = simulation(CombatBonuses(atkFlat = 100, critRate = 0f, ccDurationBonus = .5f))
        val enemy = sim.target().let { it.copy(spec = it.spec.copy(negativeDurReduce = .5f)) }
        sim.applyFrostbite(enemy, 1, 1f)
        sim.tickNegativeDamage(enemy, .25f)
        sim.applyFrostbite(enemy, 2, 2f, fromTrail = true)
        assertTrue(enemy.hasNonTrailFrostbite)
        assertEquals(.5f, enemy.frostbiteTimer, .0001f)
        sim.tickNegativeDamage(enemy, .5f)
        assertEquals(2, enemy.frostbiteStacks)
        assertFalse(enemy.hasNonTrailFrostbite)
        assertEquals(1.5f, enemy.frostbiteTimer, .0001f)
        sim.tickNegativeDamage(enemy, 2.5f)
        assertEquals(1, enemy.frostbiteStacks)
        assertEquals(.5f, enemy.frostbiteTimer, .0001f)
        sim.tickNegativeDamage(enemy, .5f)
        assertEquals(0, enemy.frostbiteStacks)
        assertEquals(0f, enemy.frostbiteTimer, 0f)
    }

    @Test fun cappedApplicationsNeverRefreshTheFrontLayerAndFreedSlotsCanBeRefilled() {
        val sim = simulation()
        val enemy = sim.target(health = 100_000f)
        sim.applyFrostbite(enemy, 99, 1f, fromTrail = true)
        sim.tickNegativeDamage(enemy, .5f)
        sim.applyFrostbite(enemy, 2, 10f)
        assertFalse(enemy.hasNonTrailFrostbite)
        assertEquals(.5f, enemy.frostbiteTimer, .0001f)
        sim.tickNegativeDamage(enemy, .5f)
        assertEquals(98, enemy.frostbiteStacks)
        assertEquals(100_000f - 99 * 4, enemy.hp, .01f)
        sim.applyFrostbite(enemy, 2, 10f)
        assertEquals(99, enemy.frostbiteStacks)
        assertTrue(enemy.hasNonTrailFrostbite)
        sim.tickNegativeDamage(enemy, 98f)
        assertEquals(1, enemy.frostbiteStacks)
        assertEquals(10f, enemy.frostbiteTimer, .0001f)
        sim.tickNegativeDamage(enemy, 10f)
        assertEquals(0, enemy.frostbiteStacks)
        assertFalse(enemy.hasNonTrailFrostbite)
    }

    @Test fun iceAndCriticalMultipliersApplyPerLayerWithoutTriggeringExtraPercentageHits() {
        val sim = simulation(CombatBonuses(atkFlat = 100, iceDmgBonus = 0.5f, critRate = 0f,
            fullHpGuaranteedCrit = true, critDmg = 2f, pctHpGeneric = 0.04f, pctHpCrit = 0.08f))
        val enemy = sim.target(health = 1000f)
        sim.applyFrostbite(enemy, 2)
        sim.frames(20)
        // First layer crits at full HP for 12. The next sees 988 HP and deals 6.
        assertEquals(982f, enemy.hp, 0.01f)
        sim.frames(20)
        assertEquals(970f, enemy.hp, 0.01f)
    }

    @Test fun frostGemGrantsAllLayersWithoutRecursiveSelfApplication() {
        for ((layers, multiplier) in listOf(2 to 2f, 4 to 3f, 6 to 5f)) {
            val sim = simulation(CombatBonuses(atkFlat = 100, critRate = 0f,
                iceGemFrostbiteStacks = layers, iceGemFrostbiteDmgMul = multiplier))
            val enemy = sim.target()
            repeat(2) { sim.applyDamage(enemy, 1f, ElementType.ICE, "cryo") }
            val hp = enemy.hp
            assertEquals(layers * 2, enemy.frostbiteStacks)
            sim.frames(20)
            assertEquals(layers * 2, enemy.frostbiteStacks)
            assertEquals(9f, enemy.frostbiteTimer, 0.001f)
            assertEquals(4f * multiplier * layers * 2, hp - enemy.hp, 0.01f)
            repeat(60) { sim.applyDamage(enemy, 1f, ElementType.ICE, "cryo") }
            assertEquals(99, enemy.frostbiteStacks)
        }
    }

    @Test fun onlyTheAdditionalLethalDamageGetsAnExecutionLabel() {
        val setup = CombatBonuses(atkFlat = 1, critRate = 0f, instantKillChance = 1f, instantKillAtkCapMul = 2500f)
        val sim = simulation(setup)
        fun hit(enemy: LiveEnemy, damage: Float) {
            sim.applyDamage(enemy, damage, ElementType.PHYSICAL, "gun")
        }
        val big = sim.target(health = 1_200_000_000_000f)
        val hp = big.preciseHp
        hit(big, 10f)
        assertEquals(2500.0, hp - big.preciseHp, .01)
        hit(sim.target(health = 10f), 1000f) // ordinary hit already lethal
        assertEquals(2, sim.instakillProcs)
        assertEquals(0, sim.instakillFinishes)
        assertFalse(sim.pendingVfx.any { it.kind == BattleSimulation.VfxKind.GEM_EXECUTE })
        assertEquals(1, sim.pendingVfx.count { it.kind == BattleSimulation.VfxKind.GEM_CAPPED })
        val shielded = sim.target(health = 2000f, shield = 500f)
        hit(shielded, 20f)
        assertTrue(shielded.hp <= 0f)
        assertEquals(3, sim.instakillProcs)
        assertEquals(1, sim.instakillFinishes)
        assertEquals(1, sim.pendingVfx.count { it.kind == BattleSimulation.VfxKind.GEM_EXECUTE })
        sim.start(StarportCatalog.stageMap.getValue(1), setup, mapOf("gun" to 1), false)
        assertEquals(0, sim.instakillProcs)
        assertEquals(0, sim.instakillFinishes)
    }

    @Test fun smallHitsStillAddToTheBreakdownAfterATrillionDamage() {
        val sim = simulation()
        val big = sim.target(health = 3e12f)
        sim.dpsMap["gun"] = 1.2e12f
        val before = sim.dpsMap.getValue("gun").toDouble()
        var expected = before
        repeat(1000) {
            expected += kotlin.math.abs(sim.applyDamage(big, 6000f, ElementType.PHYSICAL, "gun"))
        }
        assertEquals(expected.toFloat(), sim.dpsMap.getValue("gun"), 0f)
    }

    @Test fun successfulTeleportMarksTheDeparturePointOnlyOnce() {
        val sim = simulation(CombatBonuses(atkFlat = 1, critRate = 0f, teleportChance = 1f))
        val unit = sim.target()
        val departure = unit.z
        repeat(2) { sim.applyDamage(unit, 10f, ElementType.PHYSICAL, "gun") }
        val effect = sim.pendingVfx.single { it.kind == BattleSimulation.VfxKind.GEM_TELEPORT }
        assertEquals(departure, effect.z, 0f)
        assertTrue(unit.z > departure)
        assertEquals(1, sim.teleportProcs)
    }

    @Test fun all99LayersCanProcCappedKillsAndTeleportEvenDuringHitCooldowns() {
        val sim = simulation(CombatBonuses(atkFlat = 1, critRate = 0f, instantKillChance = 1f,
            instantKillAtkCapMul = 2500f, teleportChance = 1f))
        val enemy = sim.target(health = 1_000_000f)
        enemy.instakillIcd = 2f
        enemy.teleportIcd = 2f
        sim.applyFrostbite(enemy, 99)
        sim.frames(20)
        assertEquals(99, sim.instakillProcs)
        assertEquals(1, sim.teleportProcs)
        assertTrue(enemy.z > 2.45f)
        assertEquals(752_500f, enemy.hp, 0.01f)
        sim.frames(20)
        assertEquals(198, sim.instakillProcs)
        assertEquals(505_000f, enemy.hp, 0.01f)
        assertTrue(sim.effects.size < 10)
    }

    @Test fun ordinaryGemOddsHaveIndependentChancesAcrossTheWholeStack() {
        val sim = simulation(CombatBonuses(atkFlat = 1, critRate = 0f, instantKillChance = 0.03f,
            instantKillAtkCapMul = 10_000f, teleportChance = 0.04f))
        val targets = List(60) { sim.target(health = 2_000_000f) }
        targets.forEach { sim.applyFrostbite(it, 99) }
        sim.frames(20)
        // 5,940 independent trials at 3%. Each target can be displaced once with probability 1 - 0.96^99.
        assertTrue("kills=${sim.instakillProcs}", sim.instakillProcs in 110..255)
        assertTrue("teleports=${sim.teleportProcs}", sim.teleportProcs in 50..60)
        assertEquals(sim.teleportProcs, targets.count { it.z > 2.45f })
        assertTrue(targets.all { it.hp > 0f })
        println("99 layers, 60 targets: capped hits=${sim.instakillProcs}, teleported=${sim.teleportProcs}")
    }

    @Test fun lethalLayerStopsFurtherRollsAndOrdinaryHitsStillRespectCooldown() {
        val sim = simulation(CombatBonuses(atkFlat = 1, critRate = 0f, instantKillChance = 1f,
            instantKillAtkCapMul = 2500f))
        val enemy = sim.target(health = 6000f)
        repeat(2) { sim.applyDamage(enemy, 1f, ElementType.ICE, "cryo") }
        assertEquals(1, sim.instakillProcs)
        sim.applyFrostbite(enemy, 99)
        sim.frames(20)
        assertEquals(3, sim.instakillProcs)
        assertTrue(enemy.hp <= 0f)
    }

    @Test fun bossesAndElitesTakeIceDamageButIgnoreBothGems() {
        val sim = simulation(CombatBonuses(atkFlat = 100, critRate = 0f, instantKillChance = 1f, teleportChance = 1f))
        val enemies = listOf(sim.target("si_bastion"), sim.target("si_boss_titan"))
        enemies.forEach { sim.applyFrostbite(it, 99) }
        sim.frames(20)
        for (enemy in enemies) {
            assertEquals(9604f, enemy.hp, 0.01f)
            assertTrue(enemy.z < 2.45f)
        }
        assertEquals(0, sim.instakillProcs)
        assertEquals(0, sim.teleportProcs)
    }

    @Test fun smallHitsAccumulateOnLargeHealthAndShieldPools() {
        val sim = simulation(CombatBonuses(atkFlat = 10_000, critRate = 0f))
        val huge = 500_000_000_000f
        val bare = sim.target("si_boss_titan", huge)
        val armored = sim.target("si_boss_titan", huge, huge)
        for (e in listOf(bare, armored)) sim.applyFrostbite(e, 99)
        sim.frames(60)
        val expected = (huge.toDouble() - 3 * 99 * 400).toFloat()
        assertEquals(expected, bare.hp, 0f)
        assertEquals(expected, armored.shield, 0f)
        assertEquals(huge, armored.hp, 0f)
    }
}
