package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.LivePool
import com.starport.defense.mr.domain.engine.BattleSimulation.PoolKind
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.junit.Assert.assertEquals
import org.junit.Test

class GemEffectConfigTest {
    private fun gem(key: String) = StarportCatalog.createGemFromTemplate(
        StarportCatalog.affixByKey.getValue(key), 7, key, 0,
    )

    private fun target() = LiveEnemy(110, StarportCatalog.enemyMap.getValue("sw_grub"),
        0f, 1f, 0f, 100_000f, 100_000f, 0f, 0f, 0)

    private fun battle(stats: CombatBonuses) = BattleSimulation(113L).apply {
        start(StarportCatalog.stages.first(), stats, mapOf("gun" to 1), false)
        enemies.clear()
        cooldowns["gun"] = 999f
    }

    @Test fun zeroSwitchesStayEquippedWithoutGrantingTheirPassives() {
        for (value in listOf(0f, 1f)) {
            val gems = listOf("opening_draft", "thermo_rebound_ag", "full_hp_crit").map {
                gem(it).copy(value = value)
            }
            val stats = StarportCatalog.computeBonuses(PlayerSaveState(gemPresets = listOf(gems.groupBy { it.slot })))
            assertEquals(3, stats.equippedGems.size)
            assertEquals(value > 0f, stats.openingDraft)
            assertEquals(value > 0f, stats.thermoReboundEnabled)
            assertEquals(value > 0f, stats.fullHpGuaranteedCrit)
        }
    }

    @Test fun genericHpDamageReadsItsOwnCapWithoutChangingCritCap() {
        val key = "hp_pct_dmg"
        for (cap in listOf(null, 0f, 1.75f, 6f)) {
            val equipped = if (cap == null) emptyMap() else mapOf(key to gem(key).copy(secondaryValue = cap))
            val stats = CombatBonuses(atkFlat = 100, critRate = 0f, pctHpGeneric = .04f, equippedGems = equipped)
            val sim = battle(stats)
            val base = sim.applyDamage(target(), 10f, ElementType.ICE, "cryo", allowProc = false)
            val hit = sim.applyDamage(target(), 10f, ElementType.ICE, "cryo")
            assertEquals(100f * (cap ?: 3f), hit - base, .001f)
            assertEquals(450f, BattleSimulation.calcL1PercentDamage(100_000f, .08f, 100f,
                isCritPercent = true, critCapMul = 4.5f, genericCapMul = stats.pctHpGenericAtkCapMul), .001f)
        }
    }

    @Test fun controlGemsUseTheirOwnDurationsBeforeApplyingExtension() {
        val overrides = mapOf("gun_stun" to .4f, "gun_freeze" to 2f, "gun_grievous" to 5f, "beam_stun_a" to 1.5f)
        for (durations in listOf(emptyMap(), overrides, overrides.mapValues { 0f })) {
            val stats = CombatBonuses(critRate = 0f, gunStunChance = 1f, gunFreezeChance = 1f,
                gunGrievousChance = 1f, beamStunChance = 1f, ccDurationBonus = .5f,
                equippedGems = durations.mapValues { (key, seconds) -> gem(key).copy(secondaryValue = seconds) })
            val sim = battle(stats)
            val gun = target()
            val beam = target()
            sim.applyDamage(gun, 10f, ElementType.PHYSICAL, "gun")
            sim.applyDamage(beam, 10f, ElementType.ENERGY, "antimatter")
            assertEquals(sim.negativeDuration(gun, durations["gun_stun"] ?: 1f), gun.stunTimer, .001f)
            assertEquals(sim.negativeDuration(gun, durations["gun_freeze"] ?: 1f), gun.freezeTimer, .001f)
            assertEquals(sim.negativeDuration(gun, durations["gun_grievous"] ?: 3f), gun.grievousTimer, .001f)
            assertEquals(sim.negativeDuration(beam, durations["beam_stun_a"] ?: 1f), beam.stunTimer, .001f)
        }
    }

    @Test fun windBladeCountControlsFanAndMissingGemKeepsOriginalPair() {
        val key = "wind_spawn_blade_g"
        for (count in listOf(null, 0, 1, 3, 4, 100)) {
            val equipped = if (count == null) emptyMap() else mapOf(key to gem(key).copy(secondaryValue = count.toFloat()))
            val sim = battle(CombatBonuses(windSpawnBladeChance = 1f, equippedGems = equipped))
            sim.enemies.add(target())
            sim.pools.add(LivePool(170, 0f, 1f, .55f, PoolKind.VORTEX, 6f, 6f, 10f))
            sim.step(.01f)
            val blades = sim.bullets.filter { it.sourceSkill == "vibro_blade" && it.isSplitChild }
            assertEquals((count ?: 2).coerceAtMost(32), blades.size)
            assertEquals(0f, blades.sumOf { it.vx.toDouble() }.toFloat(), .001f)
        }
    }
}
