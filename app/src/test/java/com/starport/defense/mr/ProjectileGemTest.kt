package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveBullet
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import org.junit.Assert.*
import org.junit.Test

class ProjectileGemTest {
    private val catalog = StarportCatalog
    private fun equipped(vararg keys: String, rarity: Int = 7): CombatBonuses {
        val preset = keys.map { key ->
            val row = catalog.affixByKey.getValue(key)
            catalog.createGemFromTemplate(row, rarity.coerceIn(row.minRarity, row.maxRarity), key)
        }.groupBy { it.slot }
        val save = catalog.defaultSaveState().copy(gemPresets = listOf(preset), activePreset = 0)
        return catalog.computeBonuses(save).copy(
            critRate = 0f, atkFlat = 400, atkPct = 0f,
            equippedCoreStars = emptyMap(), equippedSkinStars = emptyMap(),
            initialLearnedSkillsFromCores = emptyList(), coreSkinId = "", startCoreSkill = "",
            perSkillCoreDmgBonus = emptyMap(), perSkillSkinDmgBonus = emptyMap(),
        )
    }

    private fun target(id: Int, x: Float = 0f, z: Float = 1f) = LiveEnemy(
        id, catalog.enemyMap.getValue("sw_grub"), x, z, 0f,
        50000f, 50000f, 0f, 0f, 0, stunTimer = 8f,
    )

    private fun sim(stats: CombatBonuses, skill: String = "thermo"): BattleSimulation {
        val s = BattleSimulation(seed = 123L)
        s.start(catalog.stages.first(), stats, mapOf("gun" to 1, skill to 1), coop = false)
        s.enemies.clear()
        s.activeSkills.clear()
        s.cooldowns["gun"] = 999f
        s.enemies.add(target(900))
        return s
    }

    private fun cast(skill: String, stats: CombatBonuses): BattleSimulation {
        val s = sim(stats, skill)
        s.activeSkills.add(skill)
        s.cooldowns[skill] = 0f
        s.step(.01f)
        return s
    }

    private fun shot(skill: String, split: Boolean = false) = LiveBullet(
        id = 991, x = 0f, z = 1f, y = .1f, vx = 0f, vz = .1f, damage = 100f,
        element = catalog.skillMap.getValue(skill).element, colorHex = 0L, pierceLeft = 1,
        canSplit = false, sourceSkill = skill, life = .9f, isSplitChild = split,
    )

    @Test fun allSlotAndRarityRollsKeepMainAndSecondaryAmounts() {
        // Include legacy armguard gems already owned before the retirement.
        val rows = catalog.affixByKey.values.filter {
            it.key.startsWith("thermo_") || it.key.startsWith("cryo_") ||
                it.key.startsWith("blade_") || it.key.startsWith("barrage_") || it.key == "airstrike_pct"
        }
        assertEquals(46, rows.size)
        assertEquals(45, rows.count { it in catalog.affixPool })
        assertEquals("barrage_frag_ag", rows.single { it !in catalog.affixPool }.key)
        for (row in rows) for ((rarity, main) in row.valuesByRarity) {
            val key = row.key
            val bonus = equipped(key, rarity = rarity)
            val secondary = row.secondaryByRarity[rarity] ?: 0f
            assertEquals(key, main, bonus.gemValue(key), .00001f)
            assertEquals(key, secondary, bonus.gemSecondary(key), .00001f)
            val skill = when {
                key.startsWith("thermo_coeff") -> "thermo"
                key.startsWith("cryo_coeff") || key == "cryo_freeze_ag" -> "cryo"
                key.startsWith("blade_dmg") -> "vibro_blade"
                key.startsWith("barrage_dmg") -> "star_barrage"
                else -> null
            }
            if (skill != null) assertEquals(key, main, bonus.perSkillGemDmgBonus.getValue(skill), .00001f)
            when {
                key.startsWith("thermo_blast") -> assertEquals(key, secondary, bonus.perSkillGemRadiusBonus.getValue("thermo"), .00001f)
                key.startsWith("thermo_impact") -> assertEquals(key, secondary, bonus.perSkillGemKbBonus.getValue("thermo"), .00001f)
                key.startsWith("blade_dmg") -> assertEquals(key, secondary, bonus.perSkillGemKbBonus.getValue("vibro_blade"), .00001f)
                key.startsWith("barrage_dmg") -> assertEquals(key, secondary, bonus.perSkillGemRadiusBonus.getValue("star_barrage"), .00001f)
                key.startsWith("blade_pierce") -> assertEquals(key, main.toInt(), bonus.perSkillGemPierceBonus.getValue("vibro_blade"))
                key == "thermo_spark_p" -> assertEquals(main, bonus.thermoKillSparkChance, .00001f)
                key == "cryo_freeze_ag" -> assertEquals(secondary, bonus.cryoExtraFreezeSec, .00001f)
                key == "barrage_crit_h" -> assertEquals(main, bonus.barrageDropCritBonus, .00001f)
                key == "airstrike_pct" -> assertEquals(main, bonus.pctHpAirstrike, .00001f)
            }
        }
    }

    @Test fun damageAndRangeBonusesStackAcrossSlotsWithoutReplacingProcs() {
        val fire = equipped("thermo_impact_h", "thermo_impact_a", "thermo_impact_p")
        assertEquals(1.50f, fire.perSkillGemKbBonus.getValue("thermo"), .00001f)
        val bombs = equipped("barrage_dmg_a", "barrage_dmg_ag", "barrage_dmg_g", "barrage_dmg_p", "barrage_dmg_b")
        assertEquals(1.4f, bombs.perSkillGemRadiusBonus.getValue("star_barrage"), .00001f)
        val blade = cast("vibro_blade", equipped("blade_dmg_ag", "blade_fire_boom_a"))
        val normal = cast("vibro_blade", equipped())
        assertEquals(1.28f, blade.bullets.single().damage / normal.bullets.single().damage, .0001f)
        val cryo = cast("cryo", equipped("cryo_pierce_h", "all_pierce_g", "pierce", "cryo_init_extra"))
        assertEquals(2, cryo.bullets.size)
        assertTrue(cryo.bullets.all { it.pierceLeft == 2 + 3 + 3 })
        val thermal = cast("thermo", equipped("thermo_bounce_h"))
        assertEquals(3, thermal.bullets.single().wallBounceLeft)
    }

    @Test fun thermoAppliesImpactOnlyToDirectTargetAndLeavesOwnFirePool() {
        fun hits(vararg keys: String): Pair<Float, Float> {
            val s = sim(equipped(*keys))
            val main = s.enemies.first()
            val neighbor = target(901, .20f)
            s.enemies.add(neighbor)
            s.bullets.add(shot("thermo"))
            s.step(.01f)
            return main.maxHp - main.hp to neighbor.maxHp - neighbor.hp
        }
        val base = hits()
        val boosted = hits("thermo_blast_h", "thermo_impact_p")
        assertEquals((1.2f + .10f * 1.28f) / 1.10f, boosted.first / base.first, .001f)
        assertEquals(1.28f, boosted.second / base.second, .001f)
        val s = sim(equipped("thermo_pool_b", "thermo_burn_a", "thermo_pct", "thermo_rebound_ag"))
        val e = s.enemies.first()
        s.bullets.add(shot("thermo"))
        s.step(.01f)
        val pool = s.pools.single { it.thermoPool }
        assertEquals(5f, pool.maxLife, .001f)
        assertTrue(e.burnTimer > 8f && e.thermoBurnTimer > 7.9f)
        assertEquals(0f, e.grievousTimer, .001f)
        assertTrue(s.bullets.any { it.sourceSkill == "thermo" && it.isSplitChild && it.damage > 100f })
    }

    @Test fun cryoEndBlastRequiresHitButNotExhaustedPierce() {
        val s = sim(equipped("cryo_end_boom_p"))
        val next = target(991, .22f)
        s.enemies.add(next)
        val cone = shot("cryo").apply { life = .06f; pierceLeft = 3 }
        s.bullets.add(cone)
        s.step(.04f)
        assertEquals(2, cone.pierceLeft)
        assertEquals(0f, next.freezeTimer, .001f)
        s.step(.04f)
        assertTrue(next.freezeTimer > .8f)
        assertTrue(next.hp < next.maxHp)
        assertTrue(s.bullets.none { it === cone })
    }

    @Test fun moonBladeCanIgniteAndShatterOnlyOnTheRightTargets() {
        val stats = equipped("blade_fire_boom_a", "blade_ice_shard_p")
        for (condition in 0..2) {
            val s = sim(stats)
            val main = s.enemies.first()
            val adjacent = target(901, .2f)
            s.enemies.add(adjacent)
            if (condition != 0) {
                main.burnTimer = 5f
                main.freezeTimer = 5f
            }
            s.bullets.add(shot("vibro_blade", split = condition == 2))
            s.step(.01f)
            if (condition == 1) {
                assertEquals(4, s.bullets.count { it.fragment && it.element == ElementType.ICE })
                assertTrue(adjacent.hp < adjacent.maxHp)
                repeat(3) { s.step(.04f) }
                assertTrue(adjacent.freezeTimer > .25f && adjacent.freezeTimer <= .5f)
            } else {
                assertTrue(s.bullets.none { it.fragment })
                assertEquals(adjacent.maxHp, adjacent.hp, .001f)
            }
        }
    }

    @Test fun moonBladeHasFiveSeparateWoundStacksAndPreservesOtherVulnerability() {
        for (rarity in 6..7) {
            val s = sim(equipped("blade_grievous_p", rarity = rarity))
            val e = s.enemies.first()
            e.vulnerableTimer = 4f
            e.vulnerablePct = .15f
            val first = s.applyDamage(e, 100f, ElementType.WIND, "vibro_blade")
            repeat(6) { s.applyDamage(e, 100f, ElementType.WIND, "vibro_blade") }
            assertEquals(5, e.bladeWoundStacks)
            assertEquals(.15f, e.vulnerablePct, .0001f)
            assertEquals(.5f, e.healingMultiplier(), .0001f)
            val last = s.applyDamage(e, 100f, ElementType.WIND, "vibro_blade")
            assertEquals(if (rarity == 6) 1.20f else 1.40f, last / first, .001f)
            e.purgeOneDebuff()
            assertEquals(0, e.bladeWoundStacks)
        }
    }

    @Test fun shockedBarrageUsesCappedMaximumHealthAndHeatSparkRequiresAKill() {
        fun hit(stats: CombatBonuses, shocked: Boolean): Float {
            val s = sim(stats, "star_barrage")
            val e = s.enemies.first().apply { hp = 24000f; shockTimer = if (shocked) 4f else 0f }
            s.activeSkills.add("star_barrage")
            s.cooldowns["star_barrage"] = 0f
            s.takenEntryIds.add("barrage_nuke")
            s.step(.01f)
            return 24000f - e.hp
        }
        val base = equipped()
        val air = equipped("airstrike_pct")
        assertEquals(hit(base, false), hit(air, false), .01f)
        assertEquals(4000f, hit(air, true) - hit(base, true), .01f)
        fun killedBy(skill: String): Float {
            val s = sim(equipped("thermo_spark_p"))
            val adjacent = target(901, .2f)
            s.enemies.add(adjacent)
            s.applyDamage(s.enemies.first(), 100000f, ElementType.FIRE, skill)
            s.step(.01f)
            return adjacent.maxHp - adjacent.hp
        }
        assertTrue(killedBy("thermo") > 0f)
        assertEquals(0f, killedBy("napalm"), .001f)
    }

    @Test fun barrageFragmentsAreSeparateCollisionsAndDoNotReproduce() {
        val s = sim(equipped("barrage_frag_ag", "barrage_frag_p"), "star_barrage")
        s.activeSkills.add("star_barrage")
        s.cooldowns["star_barrage"] = 0f
        s.takenEntryIds.add("barrage_nuke")
        s.enemies.first().hp = 1f
        s.step(.01f)
        assertEquals(4, s.bullets.count { it.fragment })
        assertEquals(2, s.bullets.count { it.neutralFragment })
        assertTrue(s.bullets.all { it.sourceSkill == "star_barrage" && it.fragment && it.pierceLeft == 1 })
        val neighbor = target(902, s.bullets.first().x, s.bullets.first().z)
        s.enemies.add(neighbor)
        s.step(.01f)
        assertTrue(neighbor.hp < neighbor.maxHp)
        assertTrue(s.bullets.none { it.fragment })
    }
}
