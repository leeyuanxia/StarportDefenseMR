package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.CampaignWaves
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.model.EnemyTier
import com.starport.defense.mr.domain.model.StageMutator
import org.junit.Assert.*
import org.junit.Test

class CampaignCatalogTest {
    private val counts = listOf(3, 6, 8, 10, 14, 20, 26, 34, 43, 51, 56, 61, 66, 72, 77, 82, 87, 90, 94, 100)
    private val other = listOf(3, 6, 10, 15, 22, 30, 40, 52, 65, 78, 84, 92, 100, 108, 116, 124, 131, 136, 141, 147)
    private val stages = StarportCatalog.stages
    private fun stage(id: Int) = StarportCatalog.stageMap.getValue(id)
    private fun code(key: String) = StarportCatalog.enemyMap.getValue(key).codexId

    @Test fun everySpeciesHasOneStableKeyAndTheOriginalSaveIdsStillResolve() {
        val old = mapOf(
            "sw_grub" to "N01", "sw_hopper" to "N03", "sw_acid" to "N17", "sw_burrow" to "N33",
            "sw_brood" to "E01", "sw_boss_queen" to "B01", "si_shard" to "N35", "si_splitter" to "N36",
            "si_frost" to "N09", "si_magma" to "N11", "si_bastion" to "E12", "si_boss_titan" to "B04",
            "ae_trooper" to "N15", "ae_drone" to "N06", "ae_medic" to "N37", "ae_shield" to "N34",
            "ae_walker" to "E11", "ae_boss_core" to "B03", "vd_stalker" to "N12", "vd_leech" to "N18",
            "vd_banner" to "N19", "vd_mirror" to "N38", "vd_ravager" to "E15", "vd_boss_lord" to "B10",
        )
        assertEquals(75, StarportCatalog.enemyMap.size)
        assertEquals(75, StarportCatalog.enemies.map { it.codexId }.distinct().size)
        old.forEach { (key, expected) -> assertEquals(expected, code(key)) }
        StarportCatalog.enemies.forEach { spec ->
            if (spec.id !in old) assertEquals(spec.codexId.lowercase(), spec.id)
            assertTrue(spec.speedFactor > 0f && spec.hpFactor > 0f && spec.weakElements.isNotEmpty())
            spec.splitChildId?.let { child ->
                val childSpec = StarportCatalog.enemyMap.getValue(child)
                assertEquals(EnemyTier.NORMAL, childSpec.tier)
                assertNull(childSpec.splitChildId)
            }
        }
    }

    @Test fun chapterAndEncounterOrderMatchesTheNewCampaign() {
        assertEquals((1..150).toList(), stages.map { it.id })
        assertEquals(150, stages.distinctBy { it.fullLineup.toSet() }.size)
        assertEquals(30, stages.map { it.chapterName }.distinct().size)
        stages.chunked(5).forEach { chapter ->
            assertEquals(1, chapter.map { it.chapterName }.distinct().size)
            assertTrue(chapter.first().chapterName.isNotBlank())
        }
        assertEquals(28, stages.count { it.eliteIds.size == 2 })
        assertEquals(listOf(50, 75, 85, 90, 95, 100, 110, 120, 130, 140, 150),
            stages.filter { it.bossIds.size == 2 }.map { it.id })
        assertEquals(listOf("N01", "N03", "N05", "E03", "B01"), stage(5).fullLineup.map(::code))
        assertEquals(listOf("N13", "N14", "N16", "N22", "B09"), stage(88).fullLineup.map(::code))
        assertEquals(listOf("N17", "N30", "N32", "E24", "B11", "B12"), stage(150).fullLineup.map(::code))
        assertTrue(StageMutator.RAPID_REGEN in stage(99).mutators)
        assertFalse(StageMutator.RAPID_REGEN in stage(100).mutators)
        assertTrue(stages.take(29).none { StageMutator.VAMPIRIC in it.mutators || StageMutator.RAPID_REGEN in it.mutators })
        val firstAppearances = mapOf(6 to "N06", 16 to "E12", 17 to "N14", 24 to "N17", 30 to "N18",
            34 to "N20", 61 to "N37", 76 to "N35", 79 to "N36", 86 to "N38", 150 to "B12")
        firstAppearances.forEach { (id, expected) ->
            assertEquals(expected, id, stages.first { expected in it.fullLineup.map(::code) }.id)
        }
        listOf("N23","N24","N25","N26","N27","N29","N30","N28","N31","N32").forEachIndexed { index, expected ->
            val s = stages.first { expected in it.minions.map(::code) }
            assertEquals(101 + index, s.id)
            assertEquals(15, s.minionWeights[s.minions.map(::code).indexOf(expected)])
        }
    }

    @Test fun allStageSharesSurviveSoloCoopAndSurgeRounding() {
        assertEquals(counts, BattleSimulation.WAVE_MONSTER_COUNTS_20.toList())
        val sizes = listOf(counts, other, other.map { (it * 1.35f).toInt() },
            other.mapIndexed { i, n -> if (i == 0) 3 else (n * 1.15f).toInt() },
            other.mapIndexed { i, n -> if (i == 0) 4 else (n * 1.15f * 1.35f).toInt() })
        for (s in stages) {
            assertEquals(100, s.minionWeights.sum())
            val caps = mapOf("N17" to 20, "N35" to 15, "N36" to 5, "N37" to 10)
            s.minions.forEachIndexed { i, id ->
                assertTrue(s.minionWeights[i] <= caps.getOrDefault(code(id), 100))
            }
            for (size in sizes) {
                val roster = CampaignWaves.plan(s, size)
                assertEquals("S${s.id}", size, roster.map { it.size })
                assertEquals(roster, CampaignWaves.plan(s, size))
                val perId = roster.flatten().groupingBy { it }.eachCount()
                assertEquals(s.minions.toSet(), perId.keys)
                val errors = s.minions.indices.map { i ->
                    perId.getValue(s.minions[i]) * 100 - s.minionWeights[i] * size.sum()
                }
                assertTrue("S${s.id}: $errors", errors.all { it in -99..99 })
                assertTrue("Largest remainder S${s.id}: $errors", errors.max() - errors.min() <= 100)
                assertEquals(1, roster.first().distinct().size)
            }
        }
    }

    @Test fun lessonWindowsAndHeavyEnemyDebutsUseTheSpecifiedWaves() {
        val roster = CampaignWaves.plan(stage(5), counts)
        fun totals(waves: List<List<String>>) = stage(5).minions.map { id ->
            waves.sumOf { batch -> batch.count { it == id } }
        }
        assertEquals(listOf(550, 250, 200), totals(roster))
        assertEquals(listOf(34, 7, 0), totals(roster.take(5)))
        assertEquals(listOf(172, 73, 46), totals(roster.subList(5, 12)))
        assertEquals(listOf(344, 170, 154), totals(roster.drop(12)))
        for ((s, id, debut) in listOf(Triple(6, "ae_drone", 5), Triple(76, "si_shard", 6),
            Triple(79, "si_splitter", 9))) {
            val waves = CampaignWaves.plan(stage(s), counts)
            assertEquals(id, debut, waves.indexOfFirst { id in it } + 1)
        }
        val short = CampaignWaves.plan(stage(5), listOf(2, 1, 4)).flatten().groupingBy { it }.eachCount()
        assertEquals(mapOf("sw_grub" to 4, "sw_hopper" to 2, "n05" to 1), short)
    }

    @Test fun timedEventsAreUniqueAndUseOneSharedBossBudget() {
        for (s in stages) {
            val events = CampaignWaves.events(s)
            assertEquals(s.eliteIds + s.bossIds, events.map { it.enemyId })
            assertEquals(events.size, events.distinctBy { it.atSec }.size)
            val bossEvents = events.filter { it.enemyId in s.bossIds }
            if (bossEvents.isNotEmpty()) assertEquals(1f, bossEvents.map { it.hpShare }.sum(), .0001f)
            if (bossEvents.size == 2) {
                assertEquals(listOf(.45f, .55f), bossEvents.map { it.hpShare })
                assertEquals(listOf(false, true), bossEvents.map { it.afterPreviousBoss })
                assertEquals(listOf(210f, 330f), bossEvents.map { it.atSec })
            }
        }
        assertTrue(CampaignWaves.events(stage(1)).isEmpty())
        assertTrue(CampaignWaves.events(stage(2)).isEmpty())
        assertEquals(CampaignWaves.Event("sw_brood", 60f), CampaignWaves.events(stage(1), true).single())
        assertEquals(listOf("E10" to 90f, "E12" to 210f),
            CampaignWaves.events(stage(16)).map { code(it.enemyId) to it.atSec })
        assertEquals(CampaignWaves.Event("b09", 210f), CampaignWaves.events(stage(88)).single())
        assertEquals(listOf(60f, 150f, 210f), CampaignWaves.events(stage(150), true).map { it.atSec })
    }
}
