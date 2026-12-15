package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.CampaignHp
import com.starport.defense.mr.domain.engine.ChildRole
import com.starport.defense.mr.domain.engine.Reinforcement
import com.starport.defense.mr.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class CampaignCurveTest {
    @Test fun allTiersIncreaseEveryFiveStagesAndBothMajorsHaveMoreHpThanMinions() {
        val sim = BattleSimulation(45L)
        for (first in 1..150 step 5) {
            val hp = CampaignHp.forStage(first)
            assertTrue("Stage $first needs absolute HP", hp.fixed)
            assertEquals(hp.normal * 20f, hp.elite, 0f)
            assertEquals(hp.normal * 42f, hp.boss, 0f)
            val lastMinion = hp.spawnHp(EnemyTier.NORMAL, 20)
            assertTrue("Stage $first elite", hp.elite > lastMinion)
            assertTrue("Stage $first boss", hp.boss > lastMinion)
            for (wave in 1..20) {
                // Each step adds one tenth of the first wave, with no compounding.
                val ratio = hp.spawnHp(EnemyTier.NORMAL, wave) / hp.normal
                assertEquals("Stage $first wave $wave", (9 + wave) / 10f, ratio, .000001f)
                assertEquals(hp.elite, hp.spawnHp(EnemyTier.ELITE, wave), 0f)
                assertEquals(hp.boss, hp.spawnHp(EnemyTier.BOSS, wave), 0f)
            }
            for (tier in EnemyTier.entries) {
                val value = hp.forTier(tier)
                assertTrue("Stage $first $tier HP", value.isFinite() && value > 0f)
                if (first > 1) {
                    val previous = CampaignHp.forStage(first - 1).forTier(tier)
                    assertTrue("Stage $first $tier HP $value must exceed $previous", value > previous)
                }
            }
            for (id in first..first + 4) {
                assertEquals("Stage $id must match stage $first", hp, CampaignHp.forStage(id))
                sim.start(StarportCatalog.stageMap.getValue(id), CombatBonuses(), mapOf("gun" to 1), false)
                assertEquals(3, sim.enemies.size)
                for (unit in sim.enemies) {
                    assertEquals("Stage $id ${unit.spec.id}", hp.normal, unit.maxHp, 0f)
                    assertEquals(unit.maxHp, unit.hp, 0f)
                }
            }
        }
        assertEquals(CampaignHp.forStage(1), CampaignHp.forStage(0))
        assertEquals(CampaignHp.forStage(150), CampaignHp.forStage(Int.MAX_VALUE))
    }

    @Test fun all150SoloStagesDeployExactlyOneThousandMinionsAndSeparateMilestones() {
        val expectedByWave = intArrayOf(0, 3, 6, 8, 10, 14, 20, 26, 34, 43, 51,
            56, 61, 66, 72, 77, 82, 87, 90, 94, 100)
        for (id in 1..150) {
            val sim = BattleSimulation(45L)
            sim.start(StarportCatalog.stageMap.getValue(id), CombatBonuses(mercLeftId = ""),
                mapOf("gun" to 1), false)
            sim.toggleSpeed()
            sim.activeSkills.clear()
            sim.cooldowns["gun"] = 9999f
            assertEquals("Stage $id", 20, sim.maxWaves)
            assertEquals("Stage $id", 1_000, sim.totalRunMonsters)
            val quota = IntArray(21) { w -> if (w == 0) 0 else sim.waveMinionCount(w, false) }
            assertArrayEquals("Stage $id scheduled", expectedByWave, quota)
            val hp = CampaignHp.forStage(id)
            val events = mutableListOf<String>()
            val normals = IntArray(21)
            for (tick in 1..9_000) {
                for (unit in sim.enemies) {
                    if (unit.auxiliary) continue // Only scheduled spawns count toward the wave and tier budgets.
                    val label = "Stage $id wave ${sim.wave} ${unit.spec.id}"
                    val normal = unit.spec.tier == EnemyTier.NORMAL
                    if (normal) assertEquals(label, sim.wave, unit.sourceWave)
                    assertEquals(label, hp.spawnHp(unit.spec.tier, sim.wave), unit.maxHp, 0f)
                    val rate = if (normal) CampaignHp.minionAttackScale(sim.wave) else 1f
                    val base = BattleSimulation.computeEnemyAttackDamage(
                        unit.spec.tier, unit.spec.id, unit.attacksAtRange, id)
                    val expectedAttack = base * CampaignHp.breachPressure(id) * rate
                    assertEquals(label, expectedAttack, sim.enemyAttackDamage(unit, unit.attacksAtRange),
                        expectedAttack * .000001f)
                    if (unit.isElite || unit.isBoss) events += unit.spec.id else normals[sim.wave]++
                }
                // Remove spawns without awarding XP or triggering summons and death effects.
                sim.enemies.clear()
                // Some stages grant XP at a wave boundary even without a kill.
                if (sim.overlay == BattleOverlay.DRAFT) {
                    sim.pickDraft(0)
                    sim.activeSkills.clear()
                }
                sim.step(.05f)
                if (!sim.running) break
            }
            assertTrue("Stage $id did not finish", sim.lastResult?.victory == true)
            assertEquals(20, sim.wave)
            assertEquals("Stage $id deployed", 1_000, sim.totalSpawnedMonsters)
            assertEquals("Stage $id actual minions", 1_000, normals.sum())
            assertArrayEquals("Stage $id per-wave minions", quota, normals)
            assertEquals(sim.stage.eliteIds + sim.stage.bossIds, events)
        }
    }

    @Test fun survivingFirstWaveMinionStillHitsWithItsOwnAttackAfterTheNextWaveArrives() {
        for (wave in 1..20) {
            assertEquals("Wave $wave", minOf(10, 5 + wave) / 10f, CampaignHp.minionAttackScale(wave), .000001f)
        }
        val sim = BattleSimulation(45L)
        sim.start(StarportCatalog.stageMap.getValue(1), CombatBonuses(atkFlat = 0, mercRightId = "merc_iron"),
            mapOf("gun" to 1), false)
        sim.activeSkills.clear()
        sim.cooldowns["gun"] = 9999f
        val first = sim.enemies.first().apply { stunTimer = 90f }
        val originalHp = first.maxHp
        sim.enemies.retainAll { it === first }
        repeat(450) { sim.step(.05f) }
        assertEquals(2, sim.wave)
        val second = sim.enemies.first { it.sourceWave == 2 }
        assertEquals(1, first.sourceWave)
        assertEquals(originalHp, first.maxHp, 0f)
        assertEquals(1.1f, second.maxHp / first.maxHp, .000001f)
        // Resolve a real contact hit from each spawn, not just the preview calculation.
        for ((unit, rate) in listOf(first to .6f, second to .7f)) {
            sim.enemies.clear()
            sim.enemies.add(unit)
            unit.z = unit.wallStopZ
            unit.stunTimer = 0f
            unit.windupTimer = .001f
            val before = sim.hp
            sim.step(.05f)
            val base = BattleSimulation.computeEnemyAttackDamage(
                unit.spec.tier, unit.spec.id, unit.attacksAtRange, sim.stage.id)
            assertEquals("Source wave ${unit.sourceWave}", base * rate, before - sim.hp, .001f)
        }
    }

    @Test fun pressureAndLateSupportHaveStrictBoundaries() {
        assertEquals(1f, CampaignHp.breachPressure(105), 0f)
        for (id in 106..146) assertTrue(CampaignHp.breachPressure(id) > CampaignHp.breachPressure(id - 1))
        assertEquals(1.64f, CampaignHp.breachPressure(150), .0001f)
        assertEquals(1, CampaignHp.sustainedFire(899.95f))
        assertEquals(2, CampaignHp.sustainedFire(900f))
        assertEquals(2, CampaignHp.sustainedFire(959.99f))
        assertEquals(3, CampaignHp.sustainedFire(960f))
        assertEquals(16, CampaignHp.sustainedFire(1800f))
        assertEquals(16, CampaignHp.sustainedFire(99999f))
    }

    @Test fun holdingTheFinalWaveBoostsOnlyTheOrdinaryHitAndResetsOnRestart() {
        val sim = BattleSimulation(17L)
        val bonuses = CombatBonuses(atkFlat = 10, wallMaxHp = 1_000_000,
            pctHpGeneric = .04f, critRate = 0f, mercLeftId = "")
        fun reset() {
            sim.start(StarportCatalog.stageMap.getValue(146), bonuses, mapOf("gun" to 1), false)
            sim.enemies.clear()
            sim.cooldowns["gun"] = 99999f
            sim.activeSkills.clear()
        }
        fun target() = BattleSimulation.LiveEnemy(100001, StarportCatalog.enemyMap.getValue("sw_grub"),
            0f, 2f, 0f, 1_000_000f, 1_000_000f, 0f, 0f, 0)
        fun hit(proc: Boolean): Float {
            val enemy = target()
            sim.applyDamage(enemy, 100f, ElementType.PHYSICAL, "arc", allowProc = proc)
            return enemy.maxHp - enemy.hp
        }
        reset()
        val base = hit(false)
        val percent = hit(true) - base
        assertTrue(percent > 0f)
        val sentinel = target().apply { stunTimer = 10000f }
        sim.enemies.add(sentinel)
        repeat(18100) {
            sim.enemies.removeAll { it !== sentinel }
            sim.step(.05f)
        }
        assertEquals(sim.maxWaves, sim.wave)
        assertEquals(2f * base, hit(false), .1f)
        assertEquals(percent, hit(true) - hit(false), .1f)
        reset()
        assertEquals(base, hit(false), .1f)
    }

    private fun start(mode: SortieMode, health: CampaignHp, coop: Boolean = false, seed: Long = 45L) =
        BattleSimulation(seed).apply {
            start(StarportCatalog.stageMap.getValue(146), CombatBonuses(atkFlat = 1, critRate = 0f,
                wallMaxHp = 50_000_000), mapOf("gun" to 1), coop = coop, customSeed = seed,
                battleMode = BattleModeConfig(mode = mode), soloCampaignHp = health)
            activeSkills.clear()
            cooldowns["gun"] = 9999f
        }

    @Test fun queuedChildrenInheritTheirParentWaveAndOnlyFallingCratesUseTheShortWindowCap() {
        for (base in listOf(1_000f, CampaignHp.forStage(146).normal)) {
            val hp = CampaignHp(base, base * 20f, base * 42f, fixed = true)
            val sim = start(SortieMode.CAMPAIGN, hp)
            for (role in ChildRole.entries) {
                sim.queueReinforcement(Reinforcement("n30", .1f, .5f, .24f, 2.6f, role, sourceWave = 10))
            }
            sim.step(.05f)
            val expected = hp.spawnHp(EnemyTier.NORMAL, 10)
            for (role in ChildRole.entries) {
                val unit = sim.enemies.single { it.auxiliary && it.objectRole == role }
                assertEquals(10, unit.sourceWave)
                val health = when (role) {
                    ChildRole.MINION -> expected
                    ChildRole.COVER -> expected * .24f
                    ChildRole.CRATE -> minOf(expected * .24f, 800_000f)
                }
                assertEquals(health, unit.maxHp, 0f)
            }
        }
    }

    @Test fun sideModesAndCoopIgnoreSoloBudget() {
        val heavy = CampaignHp(2f, 3f, 4f)
        for (mode in SortieMode.entries) {
            fun hp(mod: CampaignHp, coop: Boolean) = start(mode,mod,coop).enemies.map { it.maxHp }
            if (mode == SortieMode.CAMPAIGN) {
                assertEquals(hp(CampaignHp.STANDARD,false).map { it * 2 },hp(heavy,false))
                assertEquals(hp(CampaignHp.STANDARD,true),hp(heavy,true))
            } else assertEquals(hp(CampaignHp.STANDARD,false),hp(heavy,false))
        }
    }

    @Test fun historicalMultiplierFixturesDoNotUseSoloSpawnStats() {
        val control = CampaignHp(2f, 3f, 4f)
        val sim = BattleSimulation(45L)
        sim.start(StarportCatalog.stageMap.getValue(1), CombatBonuses(), mapOf("gun" to 1),
            coop = false, soloCampaignHp = control)
        for (unit in sim.enemies) {
            val base = BattleSimulation.computeEnemyAttackDamage(
                unit.spec.tier, unit.spec.id, unit.attacksAtRange, sim.stage.id)
            assertEquals(base, sim.enemyAttackDamage(unit, unit.attacksAtRange), 0f)
            assertEquals(BattleSimulation.openingMinionHp(1, unit.spec, 1), unit.maxHp, 0f)
        }
    }

    @Test fun cappedEliteModeReleasesQueuedSpawnsInOrderAtTheCurrentWaveHp() {
        fun wavesTwoAndThree(blockUntil: Float): List<Pair<String, Float>> {
            val sim = start(SortieMode.ELITE, CampaignHp.STANDARD)
            sim.toggleSpeed()
            val initial = sim.totalSpawnedMonsters
            val count = sim.waveMinionCount(2, false) + sim.waveMinionCount(3, false)
            val result = mutableListOf<Pair<String, Float>>()
            val guard = sim.enemies.first().apply { stunTimer = 100f }
            val blockers = List(BattleSimulation.MAX_ACTIVE_SOLO) { i -> guard.copy(id = 10_000 + i) }
            for (step in 1..550) {
                sim.enemies.clear()
                val blocked = sim.elapsedSec >= 19.5f && sim.elapsedSec < blockUntil
                if (blocked) sim.enemies.addAll(blockers) else sim.enemies.add(guard)
                val before = sim.totalSpawnedMonsters
                sim.step(.05f)
                if (blocked) assertEquals(initial, sim.totalSpawnedMonsters)
                if (sim.totalSpawnedMonsters > before) {
                    if (result.isEmpty()) {
                        assertEquals(if (blockUntil > sim.waveStartTimeSec(3)) 3 else 2, sim.wave)
                        assertTrue(sim.elapsedSec >= blockUntil)
                    }
                    for (unit in sim.enemies) if (unit !== guard) result += unit.spec.id to unit.maxHp
                    if (result.size == count) return result
                }
            }
            error("Did not release both waves after $blockUntil seconds")
        }
        val onTime = wavesTwoAndThree(0f)
        assertEquals(onTime, wavesTwoAndThree(21f))
        // After wave three begins, the delayed roster still follows FIFO order but uses wave three HP.
        val secondCount = start(SortieMode.ELITE, CampaignHp.STANDARD).waveMinionCount(2, false)
        val thirdWaveHp = onTime.drop(secondCount).toMap()
        assertEquals(onTime.map { (id, _) -> id to thirdWaveHp.getValue(id) }, wavesTwoAndThree(41f))
    }
}
