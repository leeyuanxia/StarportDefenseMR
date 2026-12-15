package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.StarportSkillData
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.EffectKind
import com.starport.defense.mr.domain.engine.SkillTargeting
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.MoveLayer
import org.junit.Assert.*
import org.junit.Test

class SkillTargetingTest {
    private fun enemy(id: Int, x: Float, z: Float, air: Boolean = false) = LiveEnemy(
        id, StarportCatalog.enemyMap.getValue("sw_grub").copy(evasionChance = 0f,
            layer = if (air) MoveLayer.FLYING else MoveLayer.GROUND),
        x, z, 0f, 1_000_000f, 1_000_000f, 0f, 0f, 0, stunTimer = 10f,
    )
    private fun setup(skill: String, vararg keys: String, again: Boolean = false, level: Int = 1) =
        BattleSimulation(487L).apply {
            val stats = CombatBonuses(atkFlat = 100, critRate = 0f, mercLeftId = "", mercRightId = "",
                extraCastChance = if (again) 1f else 0f, initialLearnedSkillsFromCores = listOf(skill),
                coreGrantedEntriesBySkill = mapOf(skill to keys.map { listOf(StarportSkillData.entryById.getValue(it).name) }))
            start(StarportCatalog.stages.first(), stats, mapOf(skill to level, "gun" to 1), false)
            enemies.clear()
            enemies.addAll(listOf(enemy(701, -.57f, .39f), enemy(702, .56f, .92f), enemy(703, 0f, .73f)))
            cooldowns["gun"] = 999f
            cooldowns[skill] = 0f
        }

    @Test fun manualAimWinsAndAutomaticAimLeavesTheWallToHitAPack() {
        val sim = setup("zero_field")
        val wall = sim.enemies.first()
        sim.enemies.clear()
        sim.enemies.add(wall)
        repeat(5) { sim.enemies.add(enemy(760 + it, .32f + .01f * it, 1.26f)) }
        sim.enemies.add(enemy(778, .3f, 2.04f))
        val aim = SkillTargeting(sim)
        assertEquals(1.26f, aim.begin("zero_field", 0f)!!.z, .001f)
        sim.setPriorityAim(wall.x, wall.z)
        assertSame(wall, aim.begin("zero_field", 0f))
        assertNotSame(wall, aim.next())
        sim.enemies.drop(1).forEach { it.burrowed = true }
        assertSame(wall, aim.next())
        wall.hp = 0f
        assertNull(aim.next())
    }

    @Test fun aCrowdedWallDoesNotSwallowEveryCast() {
        val sim = setup("zero_field")
        sim.enemies.clear()
        repeat(40) { sim.enemies.add(enemy(1000 + it, .01f, BattleSimulation.WALL_Z)) }
        val approaching = enemy(1100, .1f, 1.1f)
        sim.enemies.add(approaching)
        val chooser = SkillTargeting(sim)
        assertSame(approaching, chooser.begin("zero_field", 0f))
        approaching.hp = 0f
        assertNotNull(chooser.begin("zero_field", 0f))
    }

    @Test fun rangeAirAndRevivalAreCheckedOnEveryLock() {
        val sim = setup("zero_field")
        sim.enemies.clear()
        val air = enemy(812, .3f, .9f, true)
        val land = enemy(813, .06f, .8f)
        sim.enemies.addAll(listOf(air, land, enemy(814, .84f, 1.88f),
            enemy(815, 0f, 1f).apply { revivingSec = 2f }))
        val aim = SkillTargeting(sim)
        assertSame(land, aim.begin("zero_field", 0f))
        assertSame(land, aim.next())
        assertSame(air, aim.begin("swarm_drone", 0f))
    }

    @Test fun cryoAndBladeKeepTheirDirectionEvenWithExtraCasts() {
        for ((skill, key) in listOf("cryo" to "cryo_volley", "vibro_blade" to "blade_volley")) {
            val sim = setup(skill, key, again = true)
            sim.step(0f)
            val shots = sim.bullets.filter { it.sourceSkill == skill }
            assertEquals(skill, if (skill == "cryo") 4 else 6, shots.size)
            assertEquals(1, shots.map { it.vx to it.vz }.distinct().size)
            assertEquals(shots.size, shots.distinctBy { it.id }.size)
        }
    }

    @Test fun secondaryCastsAndVolleyEntriesShareOneSetOfTargets() {
        for ((skill, key) in listOf("zero_field" to "zero_double", "napalm" to "napalm_double",
            "singularity" to "wind_double")) {
            val sim = setup(skill, key, again = true)
            sim.step(0f)
            assertEquals(skill, 4, sim.pools.size)
            assertEquals(skill, 3, sim.pools.take(3).distinctBy { it.x }.size)
            assertEquals(skill, 3, sim.pools.take(3).distinctBy { it.z }.size)
        }
        val arc = setup("arc", "arc_split")
        arc.step(0f)
        assertEquals(2, arc.effects.filter { it.kind == EffectKind.LIGHTNING }.distinctBy { it.x }.size)
        val orbs = setup("quantum_orb", "orb_double", level = 22)
        orbs.step(0f)
        assertEquals(3, orbs.orbs.map { it.targetId }.distinct().size)
        val vehicles = setup("crawler", "crawler_combo_plus")
        vehicles.step(0f)
        assertEquals(3, vehicles.crawlers.distinctBy { it.x }.size)
        val thermo = setup("thermo", "thermo_burst_plus")
        thermo.step(0f)
        assertEquals(3, thermo.bullets.filter { it.sourceSkill == "thermo" }.distinctBy { it.vx }.size)
        val rain = setup("star_barrage", "barrage_double", "barrage_nuke")
        rain.step(0f)
        assertEquals(2, rain.effects.filter { it.kind == EffectKind.METEOR }.distinctBy { it.x }.size)
    }

    @Test fun fieldDurationsAndPairBonusesAreAppliedAtTheDisplayedValues() {
        fun life(vararg cards: String) = setup("singularity", *cards).run { step(0f); pools.first().life }
        assertEquals(life() / 2, life("wind_double"), .001f)
        fun measure(skill: String, owner: String, key: String?): Pair<Float, Float> {
            val b = CombatBonuses(atkFlat = 100, critRate = 0f,
                initialLearnedSkillsFromCores = listOf(skill,owner).distinct(),
                coreGrantedEntriesBySkill = if (key == null) emptyMap() else mapOf(owner to listOf(listOf(key))))
            return BattleSimulation(45L).run {
                start(StarportCatalog.stages.first(), b, mapOf(skill to 1, owner to 1), false)
                enemies.clear()
                val target = enemy(901, 0f, .87f)
                enemies.add(target)
                for (id in activeSkills) cooldowns[id] = if (id == skill) 0f else 999f
                cooldowns["gun"] = 999f
                step(0f)
                val damage = bullets.firstOrNull { it.sourceSkill == skill }?.damage ?: (target.maxHp - target.hp)
                cooldowns.getValue(skill) to damage
            }
        }
        for ((owner, other, key) in listOf(Triple("zero_field","cryo","zero_cd_pair"),
            Triple("arc","quantum_orb","arc_cd_pair"), Triple("antimatter","orbital_laser","beam_energy_pair"),
            Triple("orbital_laser","arc","laser_elec_pair"), Triple("quantum_orb","arc","orb_elec_pair"),
            Triple("cryo","cryo","cryo_dmg"))) {
            val before = measure(other, owner, null)
            val after = measure(other, owner, key)
            val def = StarportSkillData.entryById.getValue(key)
            if (def.cdMul != 1f) assertEquals(key, before.first * def.cdMul, after.first, .001f)
            if (def.dmgAdd != 0f) {
                assertTrue(key, before.second > 0)
                assertEquals(key, before.second * (1f + def.dmgAdd), after.second, .15f)
            }
        }
    }
}
