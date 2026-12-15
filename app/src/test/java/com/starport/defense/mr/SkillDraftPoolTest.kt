package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.StarportSkillData
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.model.CombatBonuses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillDraftPoolTest {
    private val levels = mapOf(
        "gun" to 16, "thermo" to 14, "cryo" to 14, "arc" to 8, "crawler" to 8,
        "antimatter" to 6, "napalm" to 11, "orbital_laser" to 11, "singularity" to 6,
        "zero_field" to 8, "swarm_drone" to 6, "quantum_orb" to 6, "vibro_blade" to 6,
        "star_barrage" to 6,
    )

    @Test
    fun allThirteenSingleSkillPoolsOfferEveryEligibleEntry() {
        val activeSkills = levels.keys - "gun"
        assertEquals(13, activeSkills.size)
        for (skill in activeSkills) {
            val seen = checkPool(skill, levels)
            if (skill == "cryo") {
                assertTrue("Missing 双发液氮", "cryo_burst" in seen)
                assertTrue("Missing 并排霜锥 at level 14", "cryo_volley" in seen)
            }
        }
    }

    @Test
    fun cryoVolleyDoesNotAppearOneLevelEarly() {
        val seen = checkPool("cryo", levels + ("cryo" to 13))
        assertTrue("cryo_burst" in seen)
        assertFalse("cryo_volley" in seen)
    }

    @Test
    fun retiredCardsNeverEnterDraftsOrCoreGiftsAndTheFragmentChainStillWorks() {
        val retired = setOf("gun_burst", "gun_pierce_plus", "cryo_frostbite")
        val data = StarportSkillData
        assertEquals(retired, data.entries.filterNot { data.isDraftEnabled(it.id) }.map { it.id }.toSet())
        for (card in data.entries) {
            if (card.id in retired) {
                assertFalse(card.id, data.isEntryEligible(card, levels.keys, card.reqEntryIds, emptyMap(), levels, 150))
            } else {
                assertTrue("${card.id} still needs a retired card", card.reqEntryIds.none { it in retired })
            }
        }
        val fragment = data.entryById.getValue("cryo_mini_frost")
        val prerequisites = setOf("cryo_frostbite_inf", "cryo_scatter")
        assertEquals(prerequisites, fragment.reqEntryIds)
        fun eligible(taken: Set<String>) = data.isEntryEligible(fragment, listOf("cryo"), taken, emptyMap(), levels, 1)
        assertTrue(eligible(prerequisites))
        for (id in prerequisites) assertFalse(eligible(prerequisites - id))

        val bonuses = CombatBonuses(
            initialLearnedSkillsFromCores = listOf("cryo"),
            coreGrantedEntriesBySkill = mapOf(
                "gun" to listOf(listOf("双联点射"), listOf("超穿甲弹芯")),
                "cryo" to listOf(listOf("寒霜侵蚀"), listOf("寒霜侵蚀", "寒锋贯刺")),
            ),
        )
        val sim = BattleSimulation(945L)
        sim.start(StarportCatalog.stageMap.getValue(7), bonuses, levels, coop = false)
        assertEquals(setOf("cryo_pierce"), sim.takenEntryIds)
        assertEquals("cryo:寒锋贯刺", sim.grantedCoreEntries.single())
        assertEquals("寒锋贯刺", sim.skillEntries.single())
    }

    @Test
    fun customizedStacksAndRelativeWeightsMatchThePlan() {
        val caps = mapOf(
            "thermo_fuel" to 2, "cryo_burst" to 3, "cryo_volley" to 2, "cryo_pierce" to 3,
            "orb_dmg" to 2, "blade_dmg" to 3, "blade_combo" to 2, "barrage_double" to 2,
        )
        for ((id, cap) in caps) {
            val card = StarportSkillData.entryById.getValue(id)
            val maxLevels = levels.mapValues { 31 }
            fun canTake(n: Int) = StarportSkillData.isEntryEligible(
                card, maxLevels.keys, card.reqEntryIds, mapOf(id to n), maxLevels, 150,
            )
            assertEquals(id, cap, card.maxStacks)
            assertTrue(id, canTake(cap - 1))
            assertFalse(id, canTake(cap))
        }
        val weights = mapOf(
            "cryo_dmg" to 100, "cryo_burst" to 50, "cryo_volley" to 50, "cryo_mega" to 10,
            "gun_burst_plus" to 50, "gun_rapid" to 60, "gun_pierce_ricochet" to 40,
            "gun_split" to 105, "orb_perpetual" to 10, "crawler_tank_wave" to 20,
        )
        for ((id, weight) in weights) assertEquals(id, weight, StarportSkillData.draftWeight(id))
    }

    private fun checkPool(skill: String, skillLevels: Map<String, Int>): Set<String> {
        val seed = 945L
        val bonuses = CombatBonuses()
        val sim = BattleSimulation(seed)
        sim.start(
            StarportCatalog.stageMap.getValue(7), bonuses, skillLevels,
            coop = false, customSeed = seed, commanderLv = 32,
        )
        sim.activeSkills.add(skill)
        val active = listOf(skill)
        // Freeze the expected pool before any hands are dealt, with no learned entries or stacks.
        val eligible = StarportSkillData.entriesBySkill.getValue(skill).filter {
            StarportSkillData.isEntryEligible(it, active, emptySet(), emptyMap(), skillLevels, bonuses.gunResearchLevel)
        }
        assertTrue("Empty eligible pool for $skill", eligible.isNotEmpty())
        val byCardId = eligible.associateBy { "entry_${it.skillId}::${it.name}" }
        assertEquals("Duplicate card names for $skill", eligible.size, byCardId.size)
        val expected = eligible.mapTo(mutableSetOf()) { it.id }
        val seen = mutableSetOf<String>()

        // Compare equal-weight burst and volley in the same frozen level-14 pool.
        val hits = mutableMapOf<String, Int>()
        val minHands = if (skill == "cryo" && skillLevels[skill] == 14) 8192 else 96
        val maxHands = if (skill == "cryo") 32768 else 1024
        for (round in 1..maxHands) {
            sim.openDraft()
            val hand = sim.draftOptions
            val context = "$skill level ${skillLevels.getValue(skill)}, hand $round"
            assertEquals(context, 3, hand.size)
            val cardIds = mutableSetOf<String>()
            for (card in hand) {
                assertTrue("$context duplicated ${card.id}", cardIds.add(card.id))
                if (card.id.startsWith("entry_")) {
                    val entry = byCardId[card.id] ?: throw AssertionError("$context offered ineligible ${card.id}")
                    assertEquals(context, skill, card.skillId)
                    assertEquals(context, entry.name, card.title)
                    assertFalse(context, card.isNewLearn)
                    seen.add(entry.id)
                    hits[entry.id] = (hits[entry.id] ?: 0) + 1
                } else if (card.isNewLearn) {
                    assertTrue("$context invalid learn card ${card.id}", card.skillId != skill &&
                        card.skillId != "gun" && StarportCatalog.isSkillUnlocked(32, card.skillId))
                } else if (card.skillId != "gun") {
                    assertEquals("$context upgraded an inactive skill", skill, card.skillId)
                    assertEquals(context, "${skill}_up", card.id)
                }
            }
            if (round >= minHands && seen == expected) break
        }

        assertEquals("$skill missing ${expected - seen}", expected, seen)
        if (skill == "cryo" && skillLevels[skill] == 14) {
            val common = hits.getValue("cryo_dmg")
            val volley = hits.getValue("cryo_volley")
            val burst = hits.getValue("cryo_burst")
            assertTrue("Expected relative frequencies for weights 100 / 50 / 50, got $hits",
                volley > 0 && burst > volley * .65 && burst < volley * 1.5 &&
                    common > maxOf(burst, volley) * 1.5)
        }
        assertEquals(active, sim.activeSkills)
        assertTrue(sim.takenEntryIds.isEmpty())
        assertTrue(sim.cardStacks.isEmpty())
        return seen
    }
}
