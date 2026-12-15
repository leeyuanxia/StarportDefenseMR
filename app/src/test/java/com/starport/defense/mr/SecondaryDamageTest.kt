package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveBullet
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import org.junit.Assert.*
import org.junit.Test

class SecondaryDamageTest {
    private val stats = CombatBonuses(atkFlat = 1000, critRate = 0f, mercLeftId = "", mercRightId = "")
    private val dummy = StarportCatalog.enemyMap.getValue("sw_grub").copy(
        speedFactor = 0f, weakElements = emptySet(), negativeDurReduce = 0f,
    )

    private fun target(id: Int, x: Float = 0f) =
        LiveEnemy(id, dummy, x, 1.5f, 0f, 10_000f, 10_000f, 0f, 0f, 0)

    private fun battle(bonus: CombatBonuses = stats) = BattleSimulation(217L).apply {
        start(StarportCatalog.stages.first(), bonus, mapOf("gun" to 1), coop = false)
        enemies.clear()
        cooldowns["gun"] = 999f
    }

    private fun bullet() = LiveBullet(
        401, 0f, 1.5f, .08f, 0f, 2f, damage = 200f, element = ElementType.PHYSICAL,
        colorHex = 0xFFFF6B35, pierceLeft = 1, canSplit = false, sourceSkill = "gun", life = .5f,
    )

    @Test fun directTargetAndBystandersEachReceiveFourSeparateBlastHits() {
        val sim = battle()
        val center = target(601)
        val near = target(602, .11f)
        val far = target(603, .21f)
        sim.enemies.addAll(listOf(center, near, far))
        val counts = mutableMapOf<Int, Int>()
        sim.skillContactSink = BattleSimulation.SkillContactSink { e, _, _ -> counts[e.id] = (counts[e.id] ?: 0) + 1 }
        sim.bullets.add(bullet().copy(explosive = true))
        sim.step(.001f)
        assertEquals(mapOf(601 to 5, 602 to 4), counts)
        val main = 200f * BattleSimulation.GUN_BASE_FIREPOWER_MUL
        assertEquals(main * 1.20f, center.maxHp - center.hp, .01f)
        assertEquals(main * .20f, near.maxHp - near.hp, .01f)
        assertEquals(far.maxHp, far.hp, 0f)
    }

    @Test fun fragmentsAndTheirBlastsUseTheShotThatActuallySplit() {
        val sim = battle(stats.copy(gunAtkFlat = 3000))
        sim.enemies.add(target(610))
        sim.bullets.add(bullet().copy(canSplit = true, splitExplosive = true))
        sim.step(.001f)
        val children = sim.bullets.filter { it.isSplitChild }
        assertEquals(2, children.size)
        assertTrue(children.all { it.damage == 80f && it.primaryGunDamage == 200f && it.explosive })
        sim.bullets.clear()
        sim.bullets.add(children.first())
        val hit = target(611)
        sim.enemies.add(hit)
        sim.step(.001f)
        assertEquals((80f + 4 * 10f) * BattleSimulation.GUN_BASE_FIREPOWER_MUL, hit.maxHp - hit.hp, .01f)
    }

    @Test fun magneticPulseUsesCharacterAttackAndElectricBonusOnlyOnce() {
        val sim = battle(stats.copy(gunAtkFlat = 9000, electricDmgBonus = .5f))
        val near = target(621, .20f)
        sim.enemies.addAll(listOf(target(620), near))
        sim.bullets.add(bullet().copy(isMagStorm = true))
        sim.step(.001f)
        assertEquals(30f, near.maxHp - near.hp, .01f)
        assertTrue(near.shockTimer > 0f)
        assertTrue(sim.enemies.first().shockTimer > 0f)
    }

    @Test fun iceChipsScaleWithIceButNeverWithGunAttackOrDistance() {
        val sim = battle(stats.copy(gunAtkFlat = 9000, iceDmgBonus = 1.5f, gunDmgBonus = 3f))
        val t = target(630).apply { z = .65f }
        sim.enemies.add(t)
        sim.bullets.add(bullet().copy(z = .65f, element = ElementType.ICE, isSplitChild = true,
            gunIceShard = true, damage = 100f))
        sim.step(.001f)
        assertEquals(250f, t.maxHp - t.hp, .02f)
    }
}
