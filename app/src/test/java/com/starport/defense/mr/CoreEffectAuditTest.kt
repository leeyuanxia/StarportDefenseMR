package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.StarportSkillData
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.elementDamageBonus
import com.starport.defense.mr.domain.engine.panelAttack
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.SkillCosmeticSlotGroup
import org.junit.Assert.*
import org.junit.Test

class CoreEffectAuditTest {
    private val cat = StarportCatalog
    private val fresh = cat.freshStarterSaveState(1L)
    private val cores = cat.activeCosmetics.filter { it.category == CosmeticCategory.CORE }
    private val levels = cat.skills.associate { it.id to 31 }
    private val specimen = cat.enemyMap.getValue("sw_grub").copy(negativeDurReduce = 0f, weakElements = emptySet())
    private val plain = CombatBonuses(atkFlat = 100, critRate = 0f, wallMaxHp = 1000)

    private fun start(b: CombatBonuses, skills: Map<String, Int> = levels) = BattleSimulation(521L).apply {
        start(cat.stages.first(), b, skills, coop = false, commanderLv = 100)
        enemies.clear()
        cooldowns["gun"] = 999f
    }

    private fun target(id: Int = 501, x: Float = 0f) =
        LiveEnemy(id, specimen, x, 1f, 0f, 100_000f, 100_000f, 0f, 0f, 0)

    @Test fun fiveStarsOfEveryCoreHaveEffectOnlyInSlots() {
        assertEquals(95, cores.size)
        val collection = fresh.copy(
            commanderLevel = 100, skillLevels = levels,
            cosmeticStars = fresh.cosmeticStars + cores.associate { it.id to 5 },
        )
        val dormant = cat.computeBonuses(collection)
        assertTrue(dormant.equippedCoreStars.isEmpty())
        for (core in cores) for (star in 1..5) {
            val id = core.id
            val skill = requireNotNull(core.coreSkillId)
            val save = collection.copy(coreSkinId = id, cosmeticStars = collection.cosmeticStars + (id to star))
            assertEquals(id, dormant, cat.computeBonuses(save))
            val slot = cat.toggleCoreSlot(save, core).first
            val b = cat.computeBonuses(slot)
            assertEquals(id, mapOf(id to star), b.equippedCoreStars)
            assertEquals(id, dormant.panelAttack(), b.panelAttack(), .001f)
            assertEquals(id, core.critDmgBonusPerStar * star, b.coreBonusCritDmg, .0001f)
            val school = cat.skillMap.getValue(skill).element
            for (element in ElementType.entries) {
                val expected = if (element == school) core.elemDmgBonusPerStar * star else 0f
                assertEquals("$id ${star}★ $element", expected,
                    b.elementDamageBonus(element) - dormant.elementDamageBonus(element), .0001f)
            }
            val sim = start(b)
            if (skill != "gun") {
                assertEquals(id, core.grantsInitialSkill, skill in sim.activeSkills)
                // A non-gun core may benefit bullets only via the shared physical stat.
                val shared = if (school == ElementType.PHYSICAL) core.elemDmgBonusPerStar * star else 0f
                assertEquals(id, start(dormant.copy(physDmgBonus = dormant.physDmgBonus + shared))
                    .computeGunShotBaseDamage(), sim.computeGunShotBaseDamage(), .001f)
            }
            if (core.isPrismatic) {
                assertEquals(id, star * .1f, b.prismaticCoreWeights.getValue(skill), .0001f)
                assertEquals(id, .025f + .005f * star, b.prismaticFinalDamageBySkill.getValue(skill), .0001f)
                assertEquals(id, star == 5, skill in b.prismaticCoreGuarantees)
                assertEquals(id, 0f, b.finalDmgBonus, 0f)
            } else {
                assertEquals(id, cat.coreStarDmgBonus(core.coreTier, star), b.perSkillCoreDmgBonus.getValue(skill), .0001f)
                if (core.grantedEntryPool.isNotEmpty()) {
                    assertEquals(id, core.grantedEntryPool, b.coreGrantedEntriesBySkill.getValue(skill).single())
                }
            }
            assertEquals(id, dormant, cat.computeBonuses(cat.toggleCoreSlot(slot, core).first))
        }
    }

    @Test fun regularAndPrismaticCoresStackAcrossSkillsWithoutAnElementCap() {
        val cryo = SkillCosmeticSlotGroup("cryo", listOf("core_cryo", "core_cryo_g2", "core_cryo_g3", "core_cryo_g4"))
        val field = SkillCosmeticSlotGroup("zero_field", listOf("core_zero_g1", "core_zero_g2", "core_zero_g3", "core_zero_g4"))
        val prisms = listOf("core_prism_frost", "core_zero_p")
        val owned = fresh.copy(
            commanderLevel = 100, skillLevels = levels,
            cosmeticStars = fresh.cosmeticStars + (cryo.regularIds + field.regularIds + prisms).associateWith { 5 },
        )
        val baseline = cat.computeBonuses(owned).iceDmgBonus
        val pair = owned.copy(
            equippedCoreGroups = listOf(SkillCosmeticSlotGroup("cryo", listOf("core_cryo_g4"))),
            equippedPrismaticCoreIds = listOf("core_prism_frost"),
        )
        assertEquals(2.25f, cat.computeBonuses(pair).iceDmgBonus - baseline, .0001f)
        val both = owned.copy(equippedCoreGroups = listOf(cryo, field), equippedPrismaticCoreIds = prisms)
        // Each set gives 50% from generation one, 3 × 100% from regular cores and 125% from its prism.
        assertEquals(9.5f, cat.computeBonuses(both).iceDmgBonus - baseline, .0001f)
        val one = both.copy(equippedCoreGroups = listOf(cryo), equippedPrismaticCoreIds = listOf("core_prism_frost"))
        assertEquals(4.75f, cat.computeBonuses(one).iceDmgBonus - baseline, .0001f)
    }

    @Test fun everyCoreGiftMapsToAnExecutableUpgrade() {
        val seen = mutableSetOf<String>()
        for (c in cores) for (name in c.grantedEntryPool) {
            val entry = StarportSkillData.entryByName.getValue(name)
            val sid = entry.skillId
            assertEquals(c.id, c.coreSkillId, sid)
            if (!seen.add(name)) continue
            val sim = start(plain.copy(
                initialLearnedSkillsFromCores = if (sid == "gun") emptyList() else listOf(sid),
                coreGrantedEntriesBySkill = mapOf(sid to listOf(listOf(name))),
            ))
            assertEquals(c.id, listOf("$sid:$name"), sim.grantedCoreEntries)
            assertTrue(c.id, entry.id in sim.takenEntryIds)
            assertTrue(c.id, name in sim.skillEntries)
            sim.enemies.add(target())
            sim.cooldowns[sid] = 0f
            repeat(24) { sim.step(.05f) }
            assertTrue(name, sim.cooldowns.getValue(sid) > 0f || sim.dpsMap.isNotEmpty())
        }
        assertFalse("Retired gift", "寒霜侵蚀" in seen)
        assertEquals(72, seen.size)
        assertTrue(seen.all { StarportSkillData.entryByName.getValue(it).enabled })
    }

    @Test fun singlePrismaticGuaranteesTwoOrThreeRelevantCardsAndDoesNotBuffOtherSkills() {
        for (star in listOf(1, 5)) {
            val b = plain.copy(
                initialLearnedSkillsFromCores = listOf("thermo"),
                prismaticCoreWeights = mapOf("thermo" to .1f * star),
                prismaticCoreGuarantees = if (star == 5) setOf("thermo") else emptySet(),
                prismaticFinalDamageBySkill = mapOf("thermo" to .05f),
            )
            val sim = start(b)
            sim.openDraft()
            assertEquals(3, sim.draftOptions.size)
            assertTrue(sim.draftOptions.count { it.skillId == "thermo" } >= if (star == 5) 3 else 2)
            assertEquals(3, sim.draftOptions.map { it.id }.distinct().size)
            fun hit(sid: String) = sim.applyDamage(target(), 100f, ElementType.FIRE, sid, allowProc = false)
            assertEquals(hit("napalm") * 1.05f, hit("thermo"), .001f)
        }
    }

    @Test fun allGunCollectionsStackExactlyOnceAndWearingDoesNotChangePower() {
        val guns = cat.activeCosmetics.filter { it.category == CosmeticCategory.GUN }
        assertEquals(50, guns.size)
        val noChange = cat.computeBonuses(fresh)
        for (gun in guns) for (star in 1..5) {
            val save = fresh.copy(cosmeticStars = fresh.cosmeticStars + (gun.id to star))
            val worn = cat.equipAppearance(save, gun.id)
            val expected = if (gun.id == "gun_amber") star else star + 1
            assertEquals(gun.id, expected * 10, cat.powerBreakdown(worn).gunSkins)
            val b = cat.computeBonuses(worn)
            assertEquals(gun.id, expected * .2f, b.gunCollectionDmgBonus, .0001f)
            assertEquals(gun.id, noChange.panelAttack(), b.panelAttack(), .0001f)
            assertEquals(gun.id, cat.computePower(save), cat.computePower(worn))
            assertEquals(gun.id, start(cat.computeBonuses(save)).computeGunShotBaseDamage(), start(b).computeGunShotBaseDamage(), .001f)
        }
        val all = fresh.copy(cosmeticStars = fresh.cosmeticStars + guns.associate { it.id to 5 })
        assertEquals(2_500, cat.powerBreakdown(all).gunSkins)
        assertEquals(50f, cat.computeBonuses(all).gunCollectionDmgBonus, .001f)
    }

    private fun cast(sid: String, vararg entries: String) = start(plain.copy(
        initialLearnedSkillsFromCores = listOf(sid),
        coreGrantedEntriesBySkill = mapOf(sid to entries.map { listOf(it) }),
    ), mapOf("gun" to 1, sid to 1)).apply {
        enemies.add(target())
        cooldowns[sid] = 0f
        step(.02f)
    }

    @Test fun giftedEntriesChangeRealCasts() {
        val fast = cast("singularity", "疾驰飓风").pools.single()
        val base = cast("singularity").pools.single()
        assertEquals(base.maxLife * 1.30f, fast.maxLife, .001f)
        assertEquals(base.vx * 1.40f, fast.vx, .001f)
        assertEquals(base.maxLife * 2f, cast("singularity", "长效风流").pools.single().maxLife, .001f)
        assertEquals(2, cast("quantum_orb", "双子电球").orbs.size)
        assertEquals(1.6f, cast("swarm_drone", "重甲机身").drones.first().hitScale, .001f)
        assertEquals(6, cast("arc", "雷芒六裂").bullets.count { it.fragment })
        val beam = cast("antimatter", "光核充能", "蚀甲光束", "迟滞光束")
        assertTrue(beam.enemies.first().beamSlowRemaining > 0f)
        assertEquals(.25f, beam.enemies.first().vulnerablePct, .0001f)
        assertTrue(beam.dpsMap.getValue("antimatter") > 5f * cast("antimatter").dpsMap.getValue("antimatter"))
        val laser = cast("orbital_laser", "长效功率")
        val baseDmg = cast("orbital_laser").dpsMap.getValue("orbital_laser")
        repeat(20) { laser.step(.05f) }
        assertEquals(baseDmg * 26, laser.dpsMap.getValue("orbital_laser"), .05f)
    }

    @Test fun allWallsObserveActiveStarAndDistinguishShieldFromLethalSave() {
        for (wall in cat.activeCosmetics.filter { it.category == CosmeticCategory.WALL }) for (star in 1..5) {
            val save = fresh.copy(cosmeticStars = fresh.cosmeticStars + (wall.id to star), activeWallId = wall.id)
            val b = cat.computeBonuses(save)
            assertEquals(wall.id, b.wallSkinId)
            assertEquals(star, b.wallSkinStar)
        }
        fun wall(id: String, star: Int) = start(plain.copy(wallSkinId = id, wallSkinStar = star))
        assertEquals(0f, wall("wall_sunmountain", 1).shieldHp, .01f)
        assertEquals(1000f, wall("wall_sunmountain", 3).guaranteedShieldHp, .01f)
        assertEquals(1800f, wall("wall_sunmountain", 5).guaranteedShieldHp, .01f)
        for (star in listOf(1,3,5)) {
            val festival = wall("wall_festival", star)
            festival.resolveWallHit(null, 100_000f)
            assertEquals(50f * star, festival.hp, .01f)
            assertEquals(0f, festival.wallInvincibleTimer, .01f)
        }
        val frost = wall("wall_frost", 5)
        val attacker = target()
        val distant = target(502, .8f)
        frost.enemies.addAll(listOf(attacker, distant))
        frost.resolveWallHit(attacker, 1f)
        assertTrue(attacker.freezeTimer >= 1.99f && distant.slowTimer > 0f)
        val fire = wall("wall_magma", 3)
        val burned = target()
        fire.resolveWallHit(burned, 1f)
        fire.tickNegativeDamage(burned, 1f)
        assertEquals(1_000f, fire.dpsMap.getValue("wall_magma"), .1f)
    }
}
