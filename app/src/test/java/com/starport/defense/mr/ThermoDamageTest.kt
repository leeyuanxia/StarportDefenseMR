package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveBullet
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import org.junit.Assert.*
import org.junit.Test

class ThermoDamageTest {
    private val stats = CombatBonuses(
        atkFlat = 200, critRate = 0f, mercLeftId = "", mercRightId = "",
        commanderSkinId = "", coreSkinId = "", startCoreSkill = "",
    )

    private fun target(id: Int, x: Float, hp: Float = 5000f) = LiveEnemy(
        id, StarportCatalog.enemyMap.getValue("sw_grub").copy(speedFactor = 0f, weakElements = emptySet()),
        x, 1f, 0f, hp, hp, 0f, 0f, 0, stunTimer = 10f,
    )

    private fun sim(vararg units: LiveEnemy, bonuses: CombatBonuses = stats) = BattleSimulation(812L).apply {
        start(StarportCatalog.stages.first(), bonuses, mapOf("thermo" to 26), coop = false)
        activeSkills.clear()
        cooldowns["gun"] = 999f
        enemies.clear()
        enemies.addAll(units)
    }

    private fun BattleSimulation.fire(body: Float = 100f) {
        bullets += LiveBullet(
            id = 999, x = 0f, z = 1f, y = .1f, vx = 0f, vz = .1f, damage = body,
            element = ElementType.FIRE, colorHex = 0L, pierceLeft = 1, canSplit = false,
            sourceSkill = "thermo", life = 1f,
        )
        step(0f)
    }

    @Test fun bodyImpactAndAreaDamageHaveSeparateScaling() {
        val direct = target(900, 0f)
        val near = target(901, .2f)
        val far = target(902, .8f)
        val s = sim(direct, near, far, bonuses = stats.copy(fireDmgBonus = .5f, allExplosionDmgBonus = 1f))
        s.takenEntryIds.add("thermo_impact")
        s.takenEntryIds.add("thermo_dmg")
        s.fire()
        // 100 * 1.8 impact and 10 * 1.8 * 2 blast. Both get the fire multiplier once.
        assertEquals(324f, direct.maxHp - direct.hp, .001f)
        assertEquals(54f, near.maxHp - near.hp, .001f)
        assertEquals(far.maxHp, far.hp, 0f)
    }

    @Test fun threeSparksScaleFromTheProjectileAndDoNotCreateMoreExplosions() {
        val direct = target(900, 0f)
        val s = sim(direct, bonuses = stats.copy(allExplosionDmgBonus = 1f))
        s.takenEntryIds.addAll(listOf("thermo_dmg", "thermo_spark"))
        s.fire(160f)
        val sparks = s.bullets.filter { it.sourceSkill == "thermo" && it.fragment }
        assertEquals(3, sparks.size)
        assertTrue(sparks.all { it.damage == 8f })
        val next = target(901, 0f)
        s.enemies.add(next)
        s.step(0f)
        assertEquals(24f, next.maxHp - next.hp, .001f)
        assertTrue(s.bullets.none { it.sourceSkill == "thermo" })
    }

    @Test fun ignitionDeathUsesPanelAttackInsteadOfSkillPower() {
        val victim = target(900, 0f)
        val s = sim(victim, bonuses = stats.copy(
            atkPct = .5f, gunAtkFlat = 500, perSkillGemDmgBonus = mapOf("thermo" to 3f)))
        s.takenEntryIds.addAll(listOf("thermo_burn", "thermo_death_boom", "thermo_dmg"))
        s.fire(400f)
        val near = target(901, .1f)
        s.enemies.add(near)
        victim.hp = 0f
        victim.lastHitSkill = "gun"
        s.step(.01f)
        assertEquals(60f, near.maxHp - near.hp, .001f)
        s.step(.01f)
        assertEquals(60f, near.maxHp - near.hp, .001f)
    }

    @Test fun killSparkGemUsesTheActualBodyAndCannotChainIntoItself() {
        val victim = target(900, 0f, hp = 50f)
        val fragile = target(901, .15f, hp = 12f)
        val near = target(902, .2f)
        val s = sim(victim, fragile, near, bonuses = stats.copy(thermoKillSparkChance = 1f))
        s.fire()
        s.step(.01f)
        assertTrue(fragile.hp <= 0f)
        // One 10-point blast and a single 5-point kill spark, even though it kills another enemy.
        assertEquals(15f, near.maxHp - near.hp, .001f)
    }
}
