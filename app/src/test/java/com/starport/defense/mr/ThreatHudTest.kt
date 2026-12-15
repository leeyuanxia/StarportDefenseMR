package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.debuffMask
import com.starport.defense.mr.domain.engine.threatHud
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ControlType
import com.starport.defense.mr.domain.model.EnemyDebuff
import com.starport.defense.mr.domain.model.EnemyDebuff.*
import com.starport.defense.mr.domain.model.EnemyDebuffHud
import com.starport.defense.mr.domain.model.StageMutator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreatHudTest {
    private fun enemy(id: Int, specId: String = "sw_boss_queen") = LiveEnemy(
        id, StarportCatalog.enemyMap.getValue(specId), x = 0f, z = 2f, y = 0f,
        hp = 750f, maxHp = 1000f, shield = 0f, maxShield = 0f, blocksLeft = 0,
    )

    private fun simulation() = BattleSimulation(9L).apply {
        val stage = StarportCatalog.stageMap.getValue(1).copy(mutators = listOf(StageMutator.FROST_RESIST))
        start(stage, CombatBonuses(), mapOf("gun" to 1), coop = false)
        enemies.clear()
        cooldowns["gun"] = 999f
    }

    @Test
    fun actionHintsAreTimedAndIndependentOfDamageStatuses() {
        val sim = simulation()
        val target = enemy(52).apply { revivingSec = 2.1f; channel = .3f; burnTimer = 2f }
        sim.enemies.add(target)
        assertEquals("重组 3s", sim.snapshot().threats.single().phaseText)
        target.revivingSec = 0f
        assertEquals("蓄力 1s", sim.snapshot().threats.single().phaseText)
        target.channel = 0f
        assertTrue(sim.snapshot().threats.single().phaseText == null)
        assertEquals(BURN, sim.snapshot().threats.single().debuffs.single().kind)
    }

    @Test
    fun sameSpeciesBossesAndEliteHaveIndependentLifeAndDurations() {
        val sim = simulation()
        val mob = enemy(51, "sw_grub").apply { stunTimer = 1f }
        val elite = enemy(52, "sw_brood").apply { slowTimer = 2.3f }
        val first = enemy(53).apply { burnTimer = 1f }
        val second = enemy(54).apply { hp = 300f; bleedTimer = 0.02f }
        sim.enemies.addAll(listOf(mob, elite, first, second))

        val hud = sim.snapshot()
        val records = hud.threats.associateBy { it.id }
        assertEquals(setOf(52, 53, 54), records.keys)
        assertEquals(0, mob.debuffMask())
        assertEquals(0.75f, hud.activeBossHpRatio, 0f)
        assertEquals(0.3f, records.getValue(54).hpRatio, 0f)
        assertEquals(EnemyDebuffHud(SLOW, 3), records.getValue(52).debuffs.single())
        assertEquals(EnemyDebuffHud(BURN, 1), records.getValue(53).debuffs.single())
        assertEquals(EnemyDebuffHud(BLEED, 1), records.getValue(54).debuffs.single())

        first.hp = 0f
        assertEquals(0, first.debuffMask())
        assertEquals(0.3f, sim.snapshot().activeBossHpRatio, 0f)
        sim.enemies.remove(first)
        sim.step(0.05f)
        assertTrue(sim.snapshot().threats.single { it.id == second.id }.debuffs.isEmpty())
        assertEquals(0, second.debuffMask())
        assertEquals(BLEED, records.getValue(54).debuffs.single().kind)
    }

    @Test
    fun frostResistanceAndDeepFreezeUseRealRemainingDurations() {
        val sim = simulation()
        val elite = enemy(81, "sw_brood")
        sim.enemies.add(elite)
        assertTrue(sim.applyControl(elite, ControlType.FREEZE, 3f))
        assertEquals(EnemyDebuffHud(FREEZE, 2), sim.snapshot().threats.single().debuffs.single())
        assertTrue(sim.applyControl(elite, ControlType.DEEP_FREEZE, 1.5f))
        assertEquals(EnemyDebuffHud(DEEP_FREEZE, 2), sim.snapshot().threats.single().debuffs.single())
        assertEquals(DEEP_FREEZE.bit, elite.debuffMask())
        elite.deepFreezeTimer = 0f
        assertEquals(FREEZE.bit, elite.debuffMask())
    }

    @Test
    fun fearShowsItsOwnCountdownOnImmuneEliteAndEnragedBoss() {
        val sim = simulation()
        val elite = enemy(90, "vd_ravager").apply { fearTimer = 2.2f; stunTimer = 4f }
        val boss = enemy(91).apply { enraged = true; fearTimer = .02f; freezeTimer = 4f }
        assertTrue(elite.spec.isFullCcImmune)
        sim.enemies.addAll(listOf(elite, boss))
        val hud = sim.snapshot().threats.associateBy { it.id }
        assertEquals(EnemyDebuffHud(FEAR, 3), hud.getValue(elite.id).debuffs.single())
        assertEquals(EnemyDebuffHud(FEAR, 1), hud.getValue(boss.id).debuffs.single())
        assertEquals(FEAR.bit, boss.debuffMask())
        sim.step(.05f)
        assertEquals(0, boss.debuffMask())
        assertTrue(sim.snapshot().threats.single { it.id == boss.id }.debuffs.isEmpty())
        assertEquals(FEAR.bit, elite.debuffMask())
    }

    @Test
    fun fullDebuffSetUsesSameKindsForWorldBadgesAndRibbon() {
        val elite = enemy(11, "sw_brood").apply {
            deepFreezeTimer = 3f
            freezeTimer = 3f
            fearTimer = 1.4f
            paralyzeTimer = 0.4f
            stunTimer = 2f
            slowTimer = 1f
            grievousTimer = 5f
            shockTimer = 2.4f
            vulnerableTimer = 3f
            vulnerablePct = 0.35f
            brokenTimer = 3f
            frostbiteTimer = 1.5f
            frostbiteStacks = 99
            permanentBurn = true
            elecBurnTimer = 0.5f
            thermoBurnTimer = 1.2f
            bleedTimer = 2.4f
            noSplit = true
        }
        val states = threatHud(listOf(elite), 0f, false, 1f).single().debuffs
        assertEquals(EnemyDebuff.entries.filterNot { it == FREEZE }, states.map { it.kind })
        assertEquals(elite.debuffMask(), states.fold(0) { bits, state -> bits or state.kind.bit })
        assertTrue(EnemyDebuffHud(FEAR, 2) in states)
        assertTrue(EnemyDebuffHud(FROSTBITE, 2, 99) in states)
        assertTrue(EnemyDebuffHud(BURN, null) in states)
        assertTrue(EnemyDebuffHud(NO_SPLIT, null) in states)
    }

    @Test
    fun enrageKeepsDeepFreezeAndLingeringMarks() {
        val sim = simulation()
        val boss = enemy(31).apply {
            slowTimer = 2f
            stunTimer = 2f
            freezeTimer = 2f
            deepFreezeTimer = 1f
            paralyzeTimer = 2f
            shockTimer = 4f
            grievousTimer = 1f
            enraged = true
            vulnerableTimer = 1f
            frostbiteTimer = 2f
        }
        sim.enemies.add(boss)
        assertFalse(sim.applyControl(boss, ControlType.STUN, 3f))
        val hud = sim.snapshot().threats.single()
        assertEquals(0, hud.enrageSeconds)
        assertEquals(listOf(DEEP_FREEZE, GRIEVOUS, SHOCK), hud.debuffs.map { it.kind })
        assertEquals(DEEP_FREEZE.bit or GRIEVOUS.bit or SHOCK.bit, boss.debuffMask())
    }

    @Test
    fun crowdedEndlessRibbonKeepsBossesAndUsesIndividualSpawnTimes() {
        val elites = (1..4).map { enemy(it, "sw_brood").apply { slowTimer = 1f } }
        val bosses = listOf(enemy(5).apply { spawnAge = 60f }, enemy(6).apply { spawnAge = 80.4f })
        val hud = threatHud(elites + bosses, 721f, true, 1f)
        assertEquals(listOf(1, 5, 6), hud.map { it.id })
        assertEquals(240, hud.single { it.id == 5 }.enrageSeconds)
        assertEquals(220, hud.single { it.id == 6 }.enrageSeconds)
        assertTrue(elites.all { it.debuffMask() == SLOW.bit })
    }
}
