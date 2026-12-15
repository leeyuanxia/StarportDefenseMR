package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.StarportSkillData
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveDrone
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveOrb
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.DraftOption
import com.starport.defense.mr.domain.model.ElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CombatSkillRegressionTest {
    private val drone = "swarm_drone"
    private val orb = "quantum_orb"
    private val base = CombatBonuses(atkFlat = 100, critRate = 0f, coreStarDmgBonus = 0f)

    private fun sim(modifiers: CombatBonuses = base, skillLevel: Int = 1): BattleSimulation =
        BattleSimulation(20261212L).apply {
            start(StarportCatalog.stageMap.getValue(1), modifiers, mapOf("gun" to 1, drone to skillLevel, orb to skillLevel), coop = false)
            enemies.clear()
            enemies.add(target(101))
            cooldowns["gun"] = 999f
        }

    private fun target(id: Int, dodge: Float = 0f) = LiveEnemy(
        id, StarportCatalog.enemyMap.getValue("sw_grub").copy(evasionChance = dodge),
        0f, 1f, 0f, 100_000f, 100_000f, 0f, 0f, 0,
    )

    private fun BattleSimulation.choose(id: String): DraftOption {
        repeat(500) {
            openDraft()
            val index = draftOptions.indexOfFirst { it.id == id }
            if (index >= 0) {
                val option = draftOptions[index]
                pickDraft(index)
                return option
            }
        }
        error("Missing draft option $id")
    }

    @Test
    fun allDamageCardAddsOneZoneBonusToBothProjectiles() {
        val battle = sim(base.copy(initialLearnedSkillsFromCores = listOf(drone)))
        battle.choose("gun_dmg")
        battle.choose("gun_split")
        assertEquals(38.4f, battle.computeGunShotBaseDamage(), .001f)
        assertEquals(15.36f, battle.computeGunShotBaseDamage(true), .001f)
        battle.choose("gun_all_dmg")
        assertTrue(battle.gunAllDmgBoost)
        assertEquals(62.4f, battle.computeGunShotBaseDamage(), .001f)
        assertEquals(24.96f, battle.computeGunShotBaseDamage(true), .001f)
    }

    @Test
    fun iceBulletDraftCreatesFourAttackBasedChipsEvenWithLargeGunBonuses() {
        val battle = sim(base.copy(gunAtkFlat = 8000, iceDmgBonus = 2f,
            initialLearnedSkillsFromCores = listOf("cryo")))
        battle.choose("evo_ice_gun")
        battle.choose("evo_ice_shards")
        battle.cooldowns["cryo"] = 999f
        val frozen = battle.enemies.single()
        frozen.freezeTimer = 2f
        battle.bullets.add(BattleSimulation.LiveBullet(201, frozen.x, frozen.z, .08f, 0f, 2f,
            damage = battle.computeGunShotBaseDamage(), element = ElementType.ICE, colorHex = 0xFF7DD3FC,
            pierceLeft = 1, canSplit = false, sourceSkill = "gun", life = .5f))
        battle.step(.001f)
        val chips = battle.bullets.filter { it.gunIceShard }
        assertEquals(4, chips.size)
        assertTrue(chips.all { it.damage == 10f && it.element == ElementType.ICE && it.isSplitChild })
    }

    @Test
    fun elementalShotsUseOnlyTheirOwnSchoolThroughImpact() {
        val stats = base.copy(
            gunAtkFlat = 20, physicalSkillAtkFlat = 30, gunDmgBonus = .40f, physDmgBonus = .20f,
            fireDmgBonus = .10f, iceDmgBonus = .15f, electricDmgBonus = .30f,
            initialLearnedSkillsFromCores = listOf("thermo", "cryo", "arc"),
        )
        for ((card, element, bonus) in listOf(
            Triple("evo_fire_gun", ElementType.FIRE, .10f),
            Triple("evo_ice_gun", ElementType.ICE, .15f),
            Triple("evo_elec_gun", ElementType.ELECTRIC, .30f),
        )) {
            val battle = sim(stats)
            assertEquals(150f * .24f * 1.60f, battle.computeGunShotBaseDamage(), .001f)
            battle.choose(card)
            assertEquals(element, battle.gunElement)
            val shot = battle.computeGunShotBaseDamage()
            // Keep the conversion card's own 25%, drop both physical stats and the normal gun bonus.
            assertEquals(card, 120f, battle.effectiveGunAtk(), .001f)
            assertEquals(card, 120f * .24f * (1f + .25f + bonus), shot, .001f)
            assertEquals(card, 120f * .24f * .40f * (1f + .25f + bonus), battle.computeGunShotBaseDamage(true), .001f)
            val control = sim(stats.copy(physicalSkillAtkFlat = 0, physDmgBonus = 0f, gunDmgBonus = 0f))
            control.choose(card)
            assertEquals(card, control.computeGunShotBaseDamage(), shot, .001f)
            assertEquals(card, control.computeGunShotBaseDamage(true), battle.computeGunShotBaseDamage(true), .001f)
            val enemy = battle.enemies.single()
            val neutral = enemy.copy(spec = enemy.spec.copy(weakElements = emptySet()))
            val impact = battle.applyDamage(neutral, shot, element, "gun", isProjectile = true)
            assertEquals(card, shot * BattleSimulation.GUN_BASE_FIREPOWER_MUL *
                BattleSimulation.distanceMultiplierFor(neutral.z), impact, .001f)
        }
    }

    @Test
    fun gunAndPhysicalBonusesLeavePercentAndExecutionGemCapsAtPanelAttack() {
        val stats = base.copy(gunAtkFlat = 20, physicalSkillAtkFlat = 30, physDmgBonus = .20f)
        fun hit(modifiers: CombatBonuses): Float {
            val battle = sim(modifiers)
            val enemy = target(101).copy(hp = 1_000_000f, maxHp = 1_000_000f)
            return battle.applyDamage(enemy, battle.computeGunShotBaseDamage(), ElementType.PHYSICAL, "gun")
        }
        assertEquals(100f * 3f, hit(stats.copy(pctHpGeneric = .04f)) - hit(stats), .001f)
        assertEquals(100f * 2500f, hit(stats.copy(instantKillChance = 1f)), .01f)
    }

    @Test
    fun ordinaryDroneShotsInheritTheCastAndHudCooldownIncludesSkillGems() {
        val bonuses = base.copy(
            physicalSkillAtkFlat = 50,
            initialLearnedSkillsFromCores = listOf(drone),
            coreGrantedEntriesBySkill = mapOf(drone to listOf(listOf("drone_dmg"))),
            perSkillCoreDmgBonus = mapOf(drone to .50f),
            perSkillSkinDmgBonus = mapOf(drone to .20f),
            perSkillGemDmgBonus = mapOf(drone to .35f),
            perSkillGemCdBonus = mapOf(drone to .10f),
        )
        val battle = sim(bonuses, skillLevel = 5)
        assertTrue(battle.choose("swarm_drone_up").description.contains("+17%"))
        battle.cooldowns[drone] = 0f
        battle.step(.02f)
        val cooldown = StarportCatalog.skillMap.getValue(drone).baseCooldown * .90f * .95f
        assertEquals(cooldown, battle.cooldowns.getValue(drone), .001f)
        assertEquals(cooldown, battle.snapshot().skillSlots.single().maxCooldown, .001f)

        // An upgrade after launch must not retroactively affect drones already in flight.
        battle.skillRunTier[drone] = 5
        battle.drones.first().fireCd = 0f
        battle.step(.02f)
        val entry = StarportSkillData.entryById.getValue("drone_dmg").dmgAdd
        val zoneB = 1f + .17f + entry + .50f * .45f + .20f * .40f + .35f
        assertEquals(150f * .34f * 1.15f * 1.18f * zoneB, battle.dpsMap.getValue(drone), .001f)
    }

    private fun BattleSimulation.addShots(n: Int, secondary: Boolean = false) {
        repeat(n) { drones.add(LiveDrone(1000 + drones.size, 0f, 1f, 0f, 5f, fireCd = 0f, isSecondary = secondary)) }
    }

    private fun BattleSimulation.addBounces(n: Int, secondary: Boolean = false, targetId: Int = 101) {
        repeat(n) { orbs.add(LiveOrb(2000 + orbs.size, 0f, 1f, targetId, 1, 10f, 1f, isSecondary = secondary)) }
    }

    @Test
    fun droneSkinSummonStartsNextFrameWithoutRecursiveHitCredits() {
        val battle = sim(base.copy(equippedRegularSkinIds = setOf("skin_drone_g1", "skin_drone_g3")))
        battle.addShots(35)
        battle.addShots(2, secondary = true)
        battle.step(.02f)
        assertEquals(37, battle.drones.size)
        // The orbiting saws use a 0.3 s clock. No bonus hits on the initial volley.
        assertEquals(37 * 34f, battle.dpsMap.getValue(drone), .01f)
        battle.addShots(1)
        battle.step(.02f)
        assertEquals(39, battle.drones.size)
        assertTrue(battle.drones.last().isSecondary)
        assertEquals(.25f, battle.drones.last().fireCd, .001f)
    }

    @Test
    fun droneSkinBurstsRespectTheirSeparateThresholds() {
        val battle = sim(base.copy(equippedRegularSkinIds = setOf("skin_drone_g2", "skin_drone_g4")))
        battle.addShots(19)
        battle.step(.02f)
        assertEquals(19 * 34f, battle.dpsMap.getValue(drone), .01f)
        battle.addShots(1)
        battle.step(.02f)
        assertEquals(20 * 34f + 1000f, battle.dpsMap.getValue(drone), .01f)
        battle.addShots(10)
        battle.step(.02f)
        assertEquals(30 * 34f + 1000f + 100f * BattleSimulation.SKIN_PROC_SCALE * .8f,
            battle.dpsMap.getValue(drone), .01f)
    }

    @Test
    fun orbNetworkCountsActualBouncesOnlyAndKeepsTheIgniteGemActive() {
        val battle = sim(base.copy(equippedRegularSkinIds = setOf("skin_quantum_g1"), orbIgniteSec = 2f))
        val other = target(102)
        battle.enemies.add(other)
        battle.enemies.add(target(103, dodge = 1f))
        battle.addBounces(29)
        battle.addBounces(2, secondary = true)
        battle.addBounces(2, targetId = 103)
        battle.step(.02f)
        assertTrue(battle.enemies.first().burnTimer > 0f)
        assertEquals(0f, other.paralyzeTimer, .001f)
        // The 30th hit still counts if it kills the primary target.
        battle.enemies.first().hp = 1f
        battle.addBounces(1)
        battle.step(.02f)
        assertTrue(other.paralyzeTimer > 0f)
        assertTrue(other.hp < other.maxHp)
    }

    @Test
    fun orbHitSkinsDoNotRecursivelyTriggerEachOther() {
        val battle = sim(base.copy(equippedRegularSkinIds = setOf("skin_quantum_g2", "skin_quantum_g3")))
        val other = target(102)
        battle.enemies.add(other)
        battle.addBounces(64)
        battle.step(.02f)
        // Each one-hop parent contributes exactly one 400% chain hit at one star.
        // Lightning globes only tick after the first full second.
        // The first hit paralyzes the target. Later hits benefit from shock.
        val expected = (1f + 63 * 1.18f) * 100f * BattleSimulation.SKIN_PROC_SCALE * 4f
        assertEquals(expected, other.maxHp - other.hp, .5f)
        assertTrue(battle.effects.any { it.kind == BattleSimulation.EffectKind.BOOM })
    }

    @Test
    fun resultRetainsPositiveDamageBeyondFourSources() {
        val battle = sim()
        battle.dpsMap.putAll(mapOf("gun" to 40f, "arc" to 30f, "cryo" to 15f, orb to 10f, drone to 5f, "crawler" to 0f))
        battle.finish(victory = true)
        val sources = checkNotNull(battle.lastResult).dpsBreakdown
        assertEquals(listOf(40f, 30f, 15f, 10f, 5f), sources.map { it.second })
        assertEquals(.40f, sources.first().second / sources.sumOf { it.second.toDouble() }.toFloat(), .001f)
    }
}
