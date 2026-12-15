package com.starport.defense.mr

import com.starport.defense.mr.StarportSimulationTest.CampaignFixture
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.panelAttack
import com.starport.defense.mr.domain.engine.GlobalRescue
import com.starport.defense.mr.domain.engine.CampaignHp
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.PlayerSaveState
import com.starport.defense.mr.domain.model.StageMutator
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/** Match the solo campaign samples used for the last five stages. No device save is involved. */
internal enum class BuildBand(val offset: Int) { BEHIND(-10), AVG(0), AHEAD(10) }

private fun needsAntiHeal(stage: Int): Boolean {
    val target = StarportCatalog.stageMap.getValue(stage)
    return StageMutator.RAPID_REGEN in target.mutators || StageMutator.VAMPIRIC in target.mutators ||
        target.fullLineup.any { id ->
            when (StarportCatalog.enemyMap.getValue(id).codexId) {
                "N18", "N25", "N29", "N37", "B02", "B05" -> true
                else -> false
            }
        }
}

internal fun finalProfile(stage: Int, band: BuildBand): PlayerSaveState {
    require(stage in 96..150)
    val progression = stage + band.offset
    val source = minOf(progression, 100)
    val base = CampaignFixture.buildSaveForStage(source, withTpAndIk = true)

    // Use the actual opponent for the counter gem. Percentage swaps keep the old item's
    // quality and UID. The laser gem requires quality 7, so some profiles keep boot crit.
    val utility = if (needsAntiHeal(stage)) "gun_grievous" else "cd_b"
    val preset = base.gemPresets.single().mapValues { (slot, gems) ->
        gems.map { old ->
            val key = when (old.affixKey) {
                "gun_grievous", "cd_b" -> utility
                "cd" -> "airstrike_pct"
                "crit_rate" -> "hp_pct_dmg"
                "crit_rate_b" -> "laser_pct"
                else -> return@map old
            }
            val template = StarportCatalog.affixByKey.getValue(key)
            if (old.rarity !in template.minRarity..template.maxRarity) return@map old
            check(template.slot == slot)
            val uid = if (key == utility) "a_${source}_${slot.id}_$key" else old.uid
            StarportCatalog.createGemFromTemplate(template, old.rarity, uid, old.colIndex)
        }
    }

    // Freeze reference gems, skills, skins and cores at S100. Assume each profile farms the
    // latest rescue it could unlock before this attempt. Even AHEAD cannot farm T17 yet.
    val extra = progression - source
    val lastCleared = minOf(stage, progression) - 1
    val difficulty = GlobalRescue.difficulties.last { GlobalRescue.checkpoint(it) <= lastCleared }
    val tier = GlobalRescue.tierForDifficulty(base, difficulty)
    val wall = minOf(base.wallLevel + extra, 108)
    val upgraded = base.copy(
        gemPresets = listOf(preset),
        equipSlots = base.equipSlots.mapValues { (_, item) -> item.copy(level = item.level + extra, tier = tier) },
        wallLevel = wall,
        wallMechLevels = mapOf(
            "shield" to minOf(10, wall / 10), "repair" to minOf(10, wall / 10),
            "thorns" to minOf(10, wall / 12), "repulsor" to minOf(10, wall / 12),
        ),
    )
    val dawn = StarportCatalog.cosmetics.first { it.id == "cmd_dawn" }
    return StarportCatalog.toggleCommanderSkinSlot(upgraded, dawn).first.also {
        check(it.equippedSkinGroups.single().regularIds == listOf("cmd_dawn"))
    }
}

class FinalCampaignProfileTest {
    @Test fun gearTiersRequireThePreviousCheckpointAndItsRescue() {
        for (checkpoint in 101..141 step 10) {
            val difficulty = requireNotNull(GlobalRescue.difficultyOf(checkpoint))
            for (band in listOf(BuildBand.AVG, BuildBand.AHEAD)) {
                assertTrue(finalProfile(checkpoint, band).equipSlots.values.all { it.tier == difficulty })
                assertTrue(finalProfile(checkpoint + 1, band).equipSlots.values.all { it.tier == difficulty + 1 })
            }
        }
    }

    @Test fun grievousGemTriggersWithActualProfileDurationOnRegeneratingStages() {
        for (stage in listOf(96, 97, 98, 99, 146, 147, 148, 149)) for (band in BuildBand.entries) {
            val save = finalProfile(stage, band)
            val stats = StarportCatalog.computeBonuses(save)
            val target = StarportCatalog.stageMap.getValue(stage)
            assertTrue(StageMutator.RAPID_REGEN in target.mutators)
            assertTrue(stats.gunGrievousChance > 0f)
            assertTrue(stats.ccDurationBonus > 0f)
            val sim = BattleSimulation(seed = 707L)
            // Isolate the proc from unrelated damage and instant-kill gems.
            val bonuses = CombatBonuses(gunGrievousChance = stats.gunGrievousChance, ccDurationBonus = stats.ccDurationBonus)
            sim.start(target, bonuses, mapOf("gun" to 1), coop = false, customSeed = 707L)
            val enemy = sim.enemies.first()
            for (hit in 1..1000) {
                sim.applyDamage(enemy, 1f, ElementType.PHYSICAL, "gun", isProjectile = true)
                if (enemy.grievousTimer > 0f) break
            }
            assertEquals(3f * (1f + stats.ccDurationBonus), enemy.grievousTimer, 0.001f)
            println("Stage $stage $band proc=${stats.gunGrievousChance} duration=${enemy.grievousTimer}")
        }
    }

    @Test fun grievousHalvesHealingOnceAndSuppressesShieldUntilItExpires() {
        val sim = BattleSimulation(seed = 707L)
        sim.start(StarportCatalog.stageMap.getValue(99), CombatBonuses(atkFlat = 1),
            mapOf("gun" to 1), coop = false, customSeed = 707L)
        sim.enemies.clear()
        sim.cooldowns["gun"] = 99f
        val targets = (0..3).map { index ->
            BattleSimulation.LiveEnemy(900 + index, StarportCatalog.enemyMap.getValue("sw_grub"),
                0f, 2.5f, 0f, 50_000f, 100_000f, 0f, 10_000f, 0).also {
                it.shieldRegenTimer = 0.01f
                if (index >= 2) it.burnTimer = 5f
                if (index % 2 == 1) sim.applyGrievous(it, 3f)
                sim.enemies.add(it)
            }
        }
        repeat(20) { sim.step(0.05f) }
        targets.forEachIndexed { index, enemy ->
            assertEquals(if (index % 2 == 0) 500f else 250f, enemy.hp - 50_000f, 1f)
            assertEquals(if (index % 2 == 1) 0f else 600f, enemy.shield, 0.1f)
        }
        val wounded = targets[1]
        wounded.grievousTimer = 0.01f
        wounded.shieldRegenTimer = 0.01f
        val before = wounded.hp
        sim.step(0.05f)
        // 0.01 s wounded and 0.04 s at the full rate of 500 HP/s.
        assertEquals(22.5f, wounded.hp - before, 0.1f)
        assertEquals(600f, wounded.shield, 0.1f)
    }

    @Test fun extendedProfilesUseOnlyObtainableGearAndPreserveTheGemSuite() {
        for (stage in 146..150) {
            var previousAttack = 0f
            for (band in BuildBand.entries) {
                val save = finalProfile(stage, band)
                val bonuses = StarportCatalog.computeBonuses(save)
                assertTrue(bonuses.panelAttack() > previousAttack)
                previousAttack = bonuses.panelAttack()
                assertTrue(save.equipSlots.values.all { it.tier == if (band == BuildBand.BEHIND) 15 else 16 })
                assertTrue(save.equipSlots.values.all { it.level == stage + band.offset - 10 })
                assertEquals(108, save.wallLevel)
                assertTrue(bonuses.teleportChance > 0f && bonuses.instantKillChance > 0f)
                assertTrue(bonuses.pctHpGeneric > 0f && bonuses.pctHpCrit > 0f && bonuses.pctHpLaser > 0f)
                assertTrue(bonuses.pctHpAirstrike > 0f && bonuses.pctHpWind > 0f &&
                    bonuses.pctHpThermo > 0f && bonuses.pctHpElecBurn > 0f)
                assertEquals(needsAntiHeal(stage), bonuses.gunGrievousChance > 0f)
            }
        }
    }

    @Test fun fixedGrowthAndPercentageGemsMatchReferenceProfiles() {
        val reference = mapOf(
            // S100 BEHIND has not cleared elite 91. T10 replaces T11 on all 6 slots.
            // 6 * 260 less power and 6 * 12 / 3 * 1.705 = 40.92 less panel attack.
            BuildBand.BEHIND to listOf(236859 to 7791.85f, 239689 to 7853.23f, 241734 to 7914.61f, 243740 to 8057.83f, 249585 to 8163.54f),
            BuildBand.AVG to listOf(281610 to 9329.76f, 284440 to 9396.25f, 289325 to 9578.69f, 290755 to 9645.18f, 301245 to 10680.93f),
            BuildBand.AHEAD to listOf(310165 to 11102.13f, 311545 to 11172.33f, 312925 to 11242.53f, 314305 to 11312.73f, 315685 to 11382.93f),
        )
        for ((band, cases) in reference) cases.forEachIndexed { i, (power, attack) ->
            val stage = 96 + i
            val label = "Stage $stage $band"
            val save = finalProfile(stage, band)
            val stats = StarportCatalog.computeBonuses(save)
            // Reference loadouts predate the 10 rating points on the single starter gun star.
            assertEquals(label, 1, StarportCatalog.gunSkinStars(save))
            assertEquals(label, power + 10, stats.playerPower)
            assertEquals(label, attack, stats.panelAttack(), 0.01f)
            val preset = save.gemPresets.single()
            val boots = preset.getValue(EquipSlot.BOOTS).map { it.affixKey }
            assertTrue(label, (if (needsAntiHeal(stage)) "gun_grievous" else "cd_b") in boots)
            assertTrue(label, stats.teleportChance > 0f && stats.instantKillChance > 0f)
            if (band != BuildBand.BEHIND) {
                assertTrue(label, stats.pctHpGeneric > 0f && stats.pctHpCrit > 0f && stats.pctHpAirstrike > 0f)
                assertTrue(label, stats.pctHpWind > 0f && stats.pctHpThermo > 0f && stats.pctHpElecBurn > 0f)
                assertEquals(label, band == BuildBand.AHEAD || stage == 100, stats.pctHpLaser > 0f)
                assertEquals(label, 4, preset.values.flatten().count { it.affixKey.startsWith("pct_crit") })
            }
        }
    }
}

/**
 * Opt in with STARPORT_FINAL_RUNS (per stage and band). Use --rerun-tasks when changing
 * environment values. STARPORT_FINAL_STAGES accepts 96-100,146-150 (default 146-150).
 * STARPORT_FINAL_BANDS accepts behind,avg,ahead. STARPORT_FINAL_WORKERS defaults to 8.
 * STARPORT_FINAL_STEPS caps each replay at 0.05 s per tick, default 120000.
 * STARPORT_FINAL_HP=1.10,0.90,0.85 scales normal/elite/boss relative to shipped values.
 * Prefix a triple with a stage and separate overrides with "|" to vary it per opponent,
 * e.g. 146:1.15,1,1|150:1,1.05,1.15. This only affects the test's own simulations.
 * Both output files use fixed row order regardless of worker timing.
 */
class FinalCampaignAuditTest {
    private data class Outcome(val seed: Long, val win: Int, val timeout: Int, val wave: Int,
                               val teleports: Int, val instakills: Int, val seconds: Float, val field: String)

    private fun multipliers(spec: String): Map<Int, CampaignHp> {
        if (spec.isBlank()) return emptyMap()
        return spec.split('|').associate { token ->
            val id = token.substringBefore(':', "0").trim().toInt()
            require(id == 0 || id in 96..150)
            val values = token.substringAfter(':').split(',').map { it.trim().toFloat() }
            require(values.size == 3)
            id to CampaignHp(values[0], values[1], values[2])
        }
    }

    @Test fun sampleSoloCampaign() {
        val requested = System.getenv("STARPORT_FINAL_RUNS")
        assumeTrue("Set STARPORT_FINAL_RUNS to enable the campaign audit", !requested.isNullOrBlank())
        val runs = requireNotNull(requested).toInt()
        require(runs > 0)
        val start = System.getenv("STARPORT_FINAL_SEED")?.toLong() ?: 34_710_000L
        val stages = (System.getenv("STARPORT_FINAL_STAGES") ?: "146-150").split(',').flatMap { range ->
            val bounds = range.trim().split('-')
            require(bounds.size in 1..2)
            val first = bounds.first().toInt()
            val last = bounds.last().toInt()
            require(first in 96..150 && last in first..150)
            first..last
        }.distinct().sorted()
        val bands = System.getenv("STARPORT_FINAL_BANDS")?.split(',')?.map {
            BuildBand.valueOf(it.trim().uppercase(Locale.ROOT))
        }?.distinct() ?: BuildBand.entries
        val spec = System.getenv("STARPORT_FINAL_HP").orEmpty()
        val overrides = multipliers(spec)
        val scales = stages.associateWith { stage ->
            val base = CampaignHp.forStage(stage)
            val m = overrides[stage] ?: overrides[0] ?: CampaignHp.STANDARD
            base.scaledBy(m)
        }
        val stageTag = if (stages.size > 10) "${stages.first()}-${stages.last()}-${stages.hashCode()}"
            else stages.joinToString("_")
        val tag = stageTag + "-" + bands.joinToString("_") { it.name.lowercase() } +
            if (overrides.isEmpty()) "" else "-hp-${spec.hashCode().toUInt().toString(16)}"
        val dir = File("build/final-campaign/$start-$runs/$tag").apply { mkdirs() }
        File(dir, "health.csv").bufferedWriter().use { out ->
            out.appendLine("stage,normal,elite,boss")
            scales.forEach { (stage, hp) -> out.appendLine("$stage,${hp.normal},${hp.elite},${hp.boss}") }
        }
        val stepLimit = System.getenv("STARPORT_FINAL_STEPS")?.toInt() ?: 120_000
        require(stepLimit > 0)
        val workers = System.getenv("STARPORT_FINAL_WORKERS")?.toInt()?.coerceIn(1, 32) ?: 8
        val pool = Executors.newFixedThreadPool(minOf(workers, runs))
        var totalTimeouts = 0
        try {
            File(dir, "battles.csv").bufferedWriter().use { raw ->
                File(dir, "summary.csv").bufferedWriter().use { summary ->
                    raw.appendLine("stage,profile,power,atk,seed,win,timeout,wave,teleport,kill,elapsed,wallHp,alive,spawned,majors")
                    summary.appendLine("stage,profile,power,atk,n,win,timeout,winPercent,avgWave")
                    for (stage in stages) for (band in bands) {
                        val save = finalProfile(stage, band)
                        val stats = StarportCatalog.computeBonuses(save)
                        val head = "%d,%s,%d,%.2f".format(Locale.ROOT, stage, band.name.lowercase(), stats.playerPower, stats.panelAttack())
                        val jobs = List(runs) { i ->
                            val seed = start + stage * 1000L + i * 37L
                            pool.submit<Outcome> {
                                // Regenerating enemies can survive past 1,200 simulated seconds under repeated teleports.
                                val sim = CampaignFixture.runHeadlessStage(stage, save, seed,
                                    stepLimit = stepLimit, health = scales.getValue(stage))
                                val result = sim.lastResult
                                val majors = sim.enemies.filter { it.isBoss || it.isElite }.joinToString("|") { e ->
                                    "%s:hp%.1f:shield%.1f:z%.2f:deep%.2f:wound%.2f:hits%d".format(
                                        Locale.ROOT, e.spec.id, 100f * e.hp / e.maxHp, 100f * e.shield / e.maxHp,
                                        e.z, e.deepFreezeTimer, e.grievousTimer, e.attackCount)
                                }
                                val field = "${sim.hp.toInt()},${sim.enemies.size},${sim.totalSpawnedMonsters},$majors"
                                Outcome(seed, if (result?.victory == true) 1 else 0, if (result == null) 1 else 0,
                                    sim.wave, sim.teleportProcs, sim.instakillProcs, sim.elapsedSec, field)
                            }
                        }
                        var wins = 0
                        var timeouts = 0
                        var waves = 0L
                        for (job in jobs) {
                            val r = job.get()
                            wins += r.win
                            timeouts += r.timeout
                            waves += r.wave
                            raw.appendLine("$head,${r.seed},${r.win},${r.timeout},${r.wave},${r.teleports},${r.instakills}," +
                                "%.3f".format(Locale.ROOT, r.seconds) + ",${r.field}")
                        }
                        totalTimeouts += timeouts
                        val line = "$head,$runs,$wins,$timeouts," +
                            "%.3f,%.3f".format(Locale.ROOT, wins * 100.0 / runs, waves.toDouble() / runs)
                        summary.appendLine(line)
                        raw.flush()
                        summary.flush()
                        println(line)
                    }
                }
            }
        } finally {
            pool.shutdownNow()
        }
        println("Final campaign audit written to ${dir.absolutePath}")
        assertEquals("Incomplete battles in battles.csv", 0, totalTimeouts)
    }
}
