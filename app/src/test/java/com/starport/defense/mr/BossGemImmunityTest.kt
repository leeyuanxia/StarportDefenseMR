package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.EnemySpec
import com.starport.defense.mr.domain.model.EnemyTier
import org.junit.Assert.*
import org.junit.Test

class BossGemImmunityTest {
    private val base = CombatBonuses(
        atkFlat = 100, critRate = 0f, pctHpThermo = .01f, pctHpElecBurn = .01f,
        pctHpWind = .01f, pctHpBurn = .01f,
    )
    private val protectedTargets = StarportCatalog.enemies.filter { it.tier != EnemyTier.NORMAL }

    private fun battle(stats: CombatBonuses) = BattleSimulation(37L).apply {
        start(StarportCatalog.stages.first(), stats, mapOf("gun" to 1, "cryo" to 1), coop = false)
        enemies.clear()
    }

    private fun target(spec: EnemySpec) =
        LiveEnemy(700, spec, 0f, 1.2f, 0f, 100_000f, 100_000f, 0f, 0f, 0)

    @Test fun everyScheduledMajorIncludingBothBossesIsClassifiedByTier() {
        val stages = StarportCatalog.stages
        assertTrue(stages.any { it.bossIds.size > 1 })
        for (s in stages) {
            for (id in s.bossIds) assertEquals(id, EnemyTier.BOSS, StarportCatalog.enemyMap.getValue(id).tier)
            for (id in s.eliteIds) assertEquals(id, EnemyTier.ELITE, StarportCatalog.enemyMap.getValue(id).tier)
        }
    }

    @Test fun directAndSecondaryHitsIgnoreEachGemEvenAfterImmunityBreak() {
        // Roll separately. An execution roll on an ordinary hit otherwise precludes teleport.
        for (stats in listOf(base.copy(instantKillChance = 1f), base.copy(teleportChance = 1f))) {
            val sim = battle(stats)
            val control = battle(base)
            fun strike(b: BattleSimulation, e: LiveEnemy) {
                b.applyDamage(e, 100f, ElementType.PHYSICAL, "gun", isProjectile = true, absoluteHit = true)
                b.applyDamage(e, 200f, ElementType.ENERGY, "quantum_orb", allowProc = false, gemProcRate = 1f)
            }
            for (spec in protectedTargets) {
                val e = target(spec).apply { brokenTimer = 1f }
                val plain = target(spec).apply { brokenTimer = 1f }
                strike(sim, e)
                strike(control, plain)
                assertTrue(spec.id, plain.hp < plain.maxHp)
                assertEquals(spec.id, plain.hp, e.hp, 0f)
                assertEquals(spec.id, plain.z, e.z, 0f)
                assertEquals(spec.id, 0, sim.instakillProcs)
                assertEquals(spec.id, 0, sim.instakillFinishes)
                assertEquals(spec.id, 0, sim.teleportProcs)
            }
            val normal = target(StarportCatalog.enemyMap.getValue("sw_grub"))
            strike(sim, normal)
            if (stats.instantKillChance > 0f) assertEquals(1, sim.instakillFinishes)
            else assertEquals(1, sim.teleportProcs)
        }
    }

    @Test fun ordinaryAndPercentageStatusTicksAndAllFrostbiteLayersRespectMajorImmunity() {
        val sim = battle(base.copy(instantKillChance = 1f, teleportChance = 1f))
        val control = battle(base)
        fun tick(b: BattleSimulation, e: LiveEnemy) {
            e.bleedTimer = 1f
            e.bleedDps = 10f
            e.burnTimer = 1f
            e.burnDps = 20f
            e.thermoBurnTimer = 1f
            e.windBurnTimer = 1f
            e.elecBurnTimer = 1f
            e.elecBurnSnapshotHp = e.maxHp
            b.applyFrostbite(e, 99, duration = 10f, fromTrail = true)
            b.tickNegativeDamage(e, 1f)
        }
        for (spec in protectedTargets) {
            val e = target(spec)
            val plain = target(spec)
            tick(sim, e)
            tick(control, plain)
            assertTrue(spec.id, plain.hp < plain.maxHp)
            assertEquals(spec.id, plain.hp, e.hp, 0f)
            assertEquals(spec.id, plain.z, e.z, 0f)
            assertEquals(spec.id, 0, sim.instakillProcs)
            assertEquals(spec.id, 0, sim.teleportProcs)
        }
    }
}
