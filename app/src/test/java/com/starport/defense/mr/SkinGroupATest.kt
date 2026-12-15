package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.EffectKind
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.FrostTrail
import com.starport.defense.mr.domain.engine.checkFrostContact
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import org.junit.Assert.*
import org.junit.Test

class SkinGroupATest {
    private val stage = StarportCatalog.stageMap.getValue(1)
    private fun unit(id: Int = 101, x: Float = 0f) = LiveEnemy(id, StarportCatalog.enemyMap.getValue("sw_grub"),
        x, 1.5f, 0f, 1_000_000f, 1_000_000f, 0f, 0f, 0)
    private fun equipped(vararg names: String, level: Int = 5) = BattleSimulation(1001).apply {
        start(stage, CombatBonuses(atkFlat = 100, critRate = 0f, commanderSkinId = "",
            equippedRegularSkinIds = names.toSet(), equippedSkinStars = names.associateWith { level }),
            mapOf("gun" to 1), coop = false, customSeed = 1001)
        enemies.clear()
        enemies.add(unit())
        cooldowns["gun"] = 999f
    }

    @Test fun marksArePerTargetAndDoNotSurviveRestart() {
        for (star in 1..5) {
            val sim = equipped("skin_gun_g1", "skin_thermo_g3", level = star)
            val marked = sim.enemies.single()
            val other = unit(102, .8f)
            sim.enemies.add(other)
            sim.skinGroupA.aim(0f, marked)
            val a = sim.applyDamage(marked, 100f, ElementType.PHYSICAL, "gun")
            val b = sim.applyDamage(other, 100f, ElementType.PHYSICAL, "gun")
            assertEquals(1.05f + .05f * star, a / b, .0001f)
            sim.skinGroupA.blastMark(marked)
            sim.skinGroupA.blastMark(other)
            assertEquals(0f, marked.stunTimer, 0f)
            sim.skinGroupA.blastMark(marked)
            assertEquals(.30f * star - .1f, marked.stunTimer, .001f)
            assertEquals(0f, other.stunTimer, 0f)
            sim.start(stage, CombatBonuses(), emptyMap(), false)
            assertEquals(-1, sim.skinGroupA.markedTarget)
        }
    }

    @Test fun prismClocksWaitForTheirSkillAndAdvanceIndependently() {
        val sim = equipped("skin_prism_starlord", "skin_prism_valkyrie", "skin_prism_phoenix")
        val e = sim.enemies.single()
        repeat(400) { sim.skinGroupA.step(.05f) }
        assertEquals(e.maxHp, e.hp, 0f)
        sim.activeSkills.addAll(listOf("arc", "cryo", "thermo"))
        repeat(279) { sim.skinGroupA.step(.05f) }
        assertEquals(e.maxHp, e.hp, 0f)
        sim.skinGroupA.step(.05f)
        assertTrue(e.deepFreezeTimer > 3.99f)
        assertEquals(0f, e.burnTimer, 0f)
        repeat(29) { sim.skinGroupA.step(.05f) }
        val afterFirstTick = e.hp
        repeat(33) { sim.skinGroupA.step(.05f) }
        assertTrue(e.hp < afterFirstTick)
        assertEquals(0f, e.burnTimer, 0f)
        repeat(40) { sim.skinGroupA.step(.05f) }
        assertTrue(e.burnTimer >= 4f)
    }

    @Test fun cryoCrystalsAreBoundedAndRespondToRealHits() {
        val sim = equipped("skin_cryo_g2", "cmd_glacier")
        val e = sim.enemies.single()
        repeat(31) { sim.applyDamage(e, 1f, ElementType.ICE, "cryo") }
        assertTrue(sim.pools.isEmpty())
        sim.skinGroupA.step(.2f)
        assertEquals(6, e.frostbiteStacks)
        sim.applyDamage(e, 1f, ElementType.ICE, "cryo")
        assertEquals(1, sim.pools.size)
        assertTrue(e.freezeTimer > 0f)
        repeat(11) { sim.skinGroupA.step(.2f) }
        assertEquals(60, e.frostbiteStacks)
    }

    @Test fun cryoFourthGenerationScalesPercentageBeforeTheNonGemLimit() {
        for (star in 1..5) {
            val sim = equipped("skin_cryo_g4", level = star)
            val e = sim.enemies.single()
            sim.skinGroupA.cast("cryo", 1, 0f, e, 35f, 1f)
            assertEquals(0, e.frostbiteStacks)
            assertTrue(sim.frostTrails.isEmpty())
            assertEquals((.0025f + star * .0075f) * e.maxHp, e.maxHp - e.hp, .1f)
            e.hp = 1_000_000_000f
            e.maxHp = e.hp
            sim.skinGroupA.cast("cryo", 2, 0f, e, 35f, 1f)
            assertEquals(100f * BattleSimulation.NON_GEM_PERCENT_CAP, e.maxHp - e.hp, 64f)
        }
    }

    private fun BattleSimulation.updateFrostTrails(dt: Float) {
        for (circle in frostTrails) circle.advance(dt)
        for (enemy in enemies) checkFrostContact(enemy)
        frostTrails.removeAll { it.life <= 0f }
    }

    @Test fun movingConesLayFourSecondCirclesEveryHalfSecondAtTheirOwnPosition() {
        for (fps in listOf(20, 60, 90, 120)) {
            val sim = equipped("skin_cryo_g4")
            sim.activeSkills.add("cryo")
            sim.cooldowns["cryo"] = 0f
            sim.step(0f)
            val shot = sim.bullets.single { it.sourceSkill == "cryo" }
            val x = shot.x
            val z = shot.z
            sim.enemies.single().x = .95f
            val dt = 1f / fps
            repeat(fps / 2 - 1) { sim.step(dt) }
            assertTrue(sim.frostTrails.isEmpty())
            sim.step(dt)
            val first = sim.frostTrails.single()
            assertEquals(x + shot.vx * .5f, first.x, .0001f)
            assertEquals(z + shot.vz * .5f, first.z, .0001f)
            assertEquals(4f, first.life, .0001f)
            repeat(fps / 2) { sim.step(dt) }
            assertEquals(2, sim.frostTrails.size)
            val second = sim.frostTrails.last()
            assertEquals(z + shot.vz, second.z, .0001f)
            assertEquals(3.5f, first.life, .0001f)
            repeat(7 * fps / 2) { sim.updateFrostTrails(dt) }
            assertEquals(second, sim.frostTrails.single())
            assertEquals(.5f, second.life, .0001f)
            repeat(fps / 2) { sim.updateFrostTrails(dt) }
            assertTrue(sim.frostTrails.isEmpty())
        }
    }

    @Test fun overlappingCirclesGiveTwoLayersPerPointTwoSecondsAndRespectTheCap() {
        for (fps in listOf(20, 60, 90, 120)) {
            val sim = equipped("skin_cryo_g4")
            val e = sim.enemies.single()
            val dt = 1f / fps
            repeat(2) { sim.frostTrails.add(FrostTrail(e.x, e.z)) }
            repeat(fps / 5 - 1) { sim.updateFrostTrails(dt) }
            assertEquals(0, e.frostbiteStacks)
            sim.updateFrostTrails(dt)
            assertEquals(2, e.frostbiteStacks)
            assertEquals(10f, e.frostbiteTimer, .001f)
            assertTrue(e.frostTrailSlow)
            assertFalse(e.hasNonTrailFrostbite)
            repeat(fps * 4 - fps / 5) { sim.updateFrostTrails(dt) }
            assertEquals(40, e.frostbiteStacks)
            assertTrue(sim.frostTrails.isEmpty())
            sim.updateFrostTrails(dt)
            assertFalse(e.frostTrailSlow)
            assertEquals(e.maxHp, e.hp, 0f)
            repeat(2) {
                sim.frostTrails.add(FrostTrail(e.x, e.z))
                repeat(fps * 4) { sim.updateFrostTrails(dt) }
            }
            assertEquals(99, e.frostbiteStacks)
        }
    }

    @Test fun pathAloneSlowsMovementTenPercentAndLeavingRestoresMovement() {
        val sim = equipped("skin_cryo_g4")
        val e = sim.enemies.single()
        val outside = unit(102, .9f)
        sim.enemies.add(outside)
        sim.frostTrails.add(FrostTrail(e.x, e.z))
        repeat(10) { sim.step(.05f) }
        assertEquals(4, e.frostbiteStacks)
        assertEquals(0, outside.frostbiteStacks)
        assertEquals(.90f, (1.5f - e.z) / (1.5f - outside.z), .001f)
        e.x = -.9f
        val start = e.z
        val startOther = outside.z
        repeat(8) { sim.step(.05f) }
        assertEquals(startOther - outside.z, start - e.z, .00001f)
        assertEquals(4, e.frostbiteStacks)
        assertFalse(e.frostTrailSlow)
        sim.start(stage, CombatBonuses(commanderSkinId = ""), mapOf("gun" to 1), false)
        assertTrue(sim.frostTrails.isEmpty())
        sim.activeSkills.add("cryo")
        sim.cooldowns["cryo"] = 0f
        repeat(12) { sim.step(.05f) }
        assertTrue(sim.frostTrails.isEmpty())
    }

    @Test fun independentVehiclesCanBothTriggerOnCastEightAndCountDistinctVictims() {
        val sim = equipped("skin_crawler_g1", "skin_crawler_g2", "skin_crawler_g4")
        sim.skinGroupA.cast("crawler", 4, 0f, sim.enemies.first(), 35f, 1f)
        assertEquals(5, sim.crawlers.size)
        sim.skinGroupA.cast("crawler", 8, 0f, sim.enemies.first(), 35f, 1f)
        assertEquals(15, sim.crawlers.size)
        val c = BattleSimulation.LiveCrawler(9, 0f, .5f, 1f, 1f, false)
        repeat(80) { sim.skinGroupA.crush(c, sim.enemies.first()) }
        sim.skinGroupA.step(.05f)
        assertEquals(15, sim.crawlers.size)
        repeat(47) { sim.skinGroupA.crush(c, unit(it + 500)) }
        sim.skinGroupA.step(.05f)
        assertEquals(1, sim.crawlers.count { it.leavesFire })
    }

    @Test fun energyRaysCountOnlyTheirOwnCastsAndTickFifteenTimes() {
        val sim = equipped("skin_antimatter_g4", "skin_prism_dragon")
        val e = sim.enemies.single()
        sim.skinGroupA.cast("antimatter", 1, 0f, e, 100f, 1f)
        repeat(3) { sim.skinGroupA.cast("cryo", it + 1, 0f, e, 100f, 1f) }
        assertEquals(0f, e.absoluteLockSec, 0f)
        sim.skinGroupA.step(.2f)
        val loss = e.maxHp - e.hp
        assertTrue(loss > 0f)
        repeat(16) { sim.skinGroupA.step(.2f) }
        assertEquals(15f * loss, e.maxHp - e.hp, 1f)
        e.enraged = true
        sim.skinGroupA.cast("antimatter", 3, 0f, e, 100f, 1f)
        assertTrue(e.absoluteLockSec > 0f && e.isHardControlled)
    }

    @Test fun ringNeedsTwoHitsOnTheSameTargetAndDrumUsesTwelveSeconds() {
        val sim = equipped("skin_arc_g2", "skin_arc_g4", level = 3)
        val a = sim.enemies.single()
        val b = unit(102, .8f)
        sim.enemies.add(b)
        sim.skinGroupA.hit("arc", a, 1, 100f)
        sim.skinGroupA.hit("arc", b, 2, 100f)
        assertEquals(a.maxHp, a.hp, 0f)
        sim.skinGroupA.hit("arc", a, 3, 100f)
        assertTrue(a.hp < a.maxHp)
        assertEquals(b.maxHp, b.hp, 0f)
        assertEquals(.28f, a.vulnerablePct, .0001f)
        assertEquals(12f, a.vulnerableTimer, .0001f)
    }

    @Test fun beetlesRestoreShieldAndRabbitChargeIsConsumedOnce() {
        val sim = equipped("skin_blade_g3", "skin_blade_g4")
        val e = sim.enemies.single()
        repeat(6) { sim.skinGroupA.hit("vibro_blade", e, it + 1, 100f) }
        assertFalse(sim.skinGroupA.consumeBladeCharge())
        sim.skinGroupA.hit("vibro_blade", e, 7, 100f)
        assertTrue(sim.skinGroupA.consumeBladeCharge())
        assertFalse(sim.skinGroupA.consumeBladeCharge())
        val shield = sim.shieldHp
        repeat(3) { sim.skinGroupA.hit("vibro_blade", e, it + 8, 100f) }
        assertEquals(shield + .1f * sim.maxHp, sim.shieldHp, .01f)
        assertTrue(e.stunTimer > 0f)
    }

    @Test fun shockGlobesExpireAndResetWithoutPropagatingHits() {
        val sim = equipped("skin_quantum_g2")
        val e = sim.enemies.single()
        repeat(90) { sim.skinGroupA.hit("quantum_orb", e, it + 1, 100f) }
        assertTrue(sim.effects.any { it.kind == EffectKind.BOOM })
        assertEquals(e.maxHp, e.hp, 0f)
        sim.skinGroupA.step(1f)
        // The first sphere applies shock before the next two hit.
        assertEquals((1f + 2f * 1.18f) * 1500f, e.maxHp - e.hp, .5f)
        sim.start(stage, CombatBonuses(), emptyMap(), false)
        sim.enemies.add(unit())
        sim.skinGroupA.step(4f)
        assertEquals(sim.enemies.last().maxHp, sim.enemies.last().hp, 0f)
    }
}
