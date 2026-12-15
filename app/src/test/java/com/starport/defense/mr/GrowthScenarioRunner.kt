package com.starport.defense.mr

import com.starport.defense.mr.StarportSimulationTest.CampaignFixture
import com.starport.defense.mr.domain.engine.CampaignHp
import com.starport.defense.mr.domain.engine.PercentTrial
import com.starport.defense.mr.domain.model.PlayerSaveState
import com.starport.defense.mr.domain.catalog.StarportCatalog
import kotlin.math.pow
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Standalone JVM entry, one profile per team, equipment band, stage and collection seed.
 * All scenarios share the same account, stage schedule, draft policy and battle seeds.
 * Example arguments (quote each option when calling java from PowerShell):
 * --out=build/growth-comparison --runs=20 --seed=83521000 --workers=8 --stages=146-150
 * --teams=ICE,WIND --bands=BEHIND,AVG,AHEAD --chests=20261213,20261214
 * --scenarios=LIVE,LIVE@1.15,THERMO_2S,BURNS_2S,THERMO_HIT_1S,THERMO_HIT_2S@1.2:1.1:1.0
 * @ values are relative to shipped normal, elite and boss multipliers, respectively.
 */
object GrowthScenarioRunner {
    private data class Scenario(val trial: PercentTrial, val scale: CampaignHp, val curve: String) {
        val name = curve + trial.name + if (scale == CampaignHp.STANDARD) ""
            else "@${scale.normal}:${scale.elite}:${scale.boss}"

        fun health(stage: Int): CampaignHp {
            val base = if (curve.isEmpty()) CampaignHp.forStage(stage) else {
                // Both elite and boss in 146–150 derive from the stage's first boss.
                // Use 145 as the anchor. A dual boss splits the same bar between phases.
                val source = CampaignHp.forStage(145)
                val ramp = source.normal * 1.02f.pow(stage - 145)
                val hp = if (curve == "FLOOR_") maxOf(ramp, CampaignHp.forStage(stage).normal) else ramp
                CampaignHp(hp, hp, hp, fixed = true)
            }
            return base.scaledBy(scale)
        }
    }

    private fun parseScenario(raw: String): Scenario {
        val curve = listOf("RAMP_", "FLOOR_").firstOrNull { raw.startsWith(it) }.orEmpty()
        val trial = PercentTrial.valueOf(raw.removePrefix(curve).substringBefore('@').uppercase(Locale.ROOT))
        val values = raw.substringAfter('@', "1").split(':').map { it.toFloat() }
        require(values.size in setOf(1, 3)) { "Expected TRIAL, TRIAL@factor, or TRIAL@normal:elite:boss" }
        return Scenario(trial, CampaignHp(values[0], values.getOrElse(1) { values[0] }, values.last()), curve)
    }

    internal fun replayHp(stage: Int, option: String): CampaignHp = parseScenario(option).health(stage)

    private class Options(args: Array<String>) {
        private val flags = args.associate {
            require(it.startsWith("--") && '=' in it) { "Expected --name=value, got $it" }
            it.substringBefore('=').drop(2) to it.substringAfter('=')
        }.toMutableMap()

        private fun option(key: String, default: String) = flags.remove(key)?.trim() ?: default
        private fun list(key: String, default: String) = option(key, default).uppercase(Locale.ROOT)
            .split(',').map { it.trim() }.distinct()

        val folder = File(option("out", "build/atelier/growth-run"))
        val runs = option("runs", "20").toInt()
        val workers = option("workers", "8").toInt()
        val seed = option("seed", "83521000").toLong()
        val stepLimit = option("steps", "120000").toInt()
        val stages = list("stages", "146-150").flatMap { range ->
            val start = range.substringBefore('-').toInt()
            val end = range.substringAfter('-').toInt()
            require(start in 146..150 && end in start..150)
            (start..end).toList()
        }.distinct()
        val teams = list("teams", "ICE,WIND")
        val bands = list("bands", "BEHIND,AVG,AHEAD").map { BuildBand.valueOf(it) }
        val chests = list("chests", "20261213").map { it.toInt() }.distinct()
        val scenarios = list("scenarios", "LIVE").map(::parseScenario).distinct()
            .sortedBy { if (it.name == "LIVE") 0 else 1 }

        init {
            require(runs > 0 && workers in 1..32 && stepLimit > 0)
            require(teams.all { it == "ICE" || it == "WIND" })
            require(flags.isEmpty()) { "Unknown parameters ${flags.keys}" }
        }
    }

    private data class Profile(
        val stage: Int, val team: String, val band: String, val chest: Int,
        val save: PlayerSaveState,
    ) {
        val name = "$stage,$team,$band,$chest"
    }

    private data class Result(val seed: Long, val win: Boolean?, val wave: Int, val seconds: Float, val rest: String)
    private class Stats {
        private var wins = 0
        private var complete = 0
        var timeouts = 0
            private set
        private var waves = 0L
        private var seconds = 0.0
        private var paired = 0
        private var gained = 0
        private var lost = 0

        fun record(r: Result, ref: Boolean?) {
            if (r.win == null) {
                timeouts++
                return
            }
            complete++
            if (r.win) wins++
            waves += r.wave
            seconds += r.seconds
            if (ref != null) {
                paired++
                if (r.win && !ref) gained++
                if (!r.win && ref) lost++
            }
        }

        fun row(): String {
            val rates = if (complete == 0) ",," else
                "%.3f,%.3f,%.3f".format(Locale.ROOT, 100.0 * wins / complete, waves.toDouble() / complete, seconds / complete)
            return "${complete + timeouts},$wins,$timeouts,$rates,$paired,$gained,$lost"
        }
    }

    private fun simulate(profile: Profile, trial: PercentTrial, hp: CampaignHp, seed: Long, limit: Int): Result {
        val sim = CampaignFixture.runHeadlessStage(profile.stage, profile.save, seed, limit, hp) {
            it.percentTrial = trial
            check(it.activeSkills == it.bonuses.initialLearnedSkillsFromCores)
        }
        return Result(seed, sim.lastResult?.victory, sim.wave, sim.elapsedSec,
            "${sim.hp.toInt()},${sim.totalSpawnedMonsters},${sim.teleportProcs},${sim.instakillProcs},${sim.activeSkills.joinToString("|")}")
    }

    private const val SUMMARY = "n,win,timeout,winPercent,avgWave,avgSeconds,pairedWithLive,gainedVsLive,lostVsLive"

    @JvmStatic fun main(args: Array<String>) {
        val cfg = Options(args)
        val dir = cfg.folder.apply { mkdirs() }
        check(dir.isDirectory)
        val profiles = buildList {
            File(dir, "profiles.csv").bufferedWriter().use { out ->
                out.appendLine(GrowthLoadoutAudit.header())
                for (team in cfg.teams) for (band in cfg.bands) for (chest in cfg.chests) for (stage in cfg.stages) {
                    val save = GrowthLoadoutAudit.profile(stage, band.name, team, chest)
                    add(Profile(stage, team, band.name, chest, save))
                    out.appendLine(GrowthLoadoutAudit.snapshot(stage, band.name, team, chest))
                }
            }
        }
        File(dir, "arguments.txt").writeText(args.joinToString("\n"))
        val pool = Executors.newFixedThreadPool(cfg.workers)
        val aggregate = linkedMapOf<String, Stats>()
        val baseline = mutableMapOf<String, Array<Boolean?>>()
        var timeouts = 0
        try {
            File(dir, "battles.csv").bufferedWriter().use { battles ->
                File(dir, "summary.csv").bufferedWriter().use { summary ->
                    val prefix = "scenario,stage,team,band,chestSeed,normalHp,eliteHp,bossHp"
                    battles.appendLine("$prefix,seed,win,timeout,wave,seconds,wallHp,spawned,teleport,instakill,skills")
                    summary.appendLine("$prefix,$SUMMARY")
                    for (scenario in cfg.scenarios) {
                        // Include multiple stages per batch so even a small seed sample can use all workers.
                        val jobs = profiles.asSequence().flatMap { p ->
                            val hp = scenario.health(p.stage)
                            (0 until cfg.runs).asSequence().map { i ->
                                val seed = cfg.seed + p.stage * 1000L + i * 37L
                                Triple(p, i, pool.submit<Result> {
                                    simulate(p, scenario.trial, hp, seed, cfg.stepLimit)
                                })
                            }
                        }
                        var stats = Stats()
                        for (batch in jobs.chunked(cfg.workers * 8)) for ((p, i, future) in batch) {
                            val r = future.get()
                            val hp = scenario.health(p.stage)
                            val head = "${scenario.name},${p.name},${hp.normal},${hp.elite},${hp.boss}"
                            val won = r.win?.let { if (it) "1" else "0" }.orEmpty()
                            val timeout = if (r.win == null) 1 else 0
                            battles.appendLine("$head,${r.seed},$won,$timeout,${r.wave},${r.seconds},${r.rest}")
                            val ref = if (scenario.name == "LIVE") {
                                baseline.getOrPut(p.name) { arrayOfNulls(cfg.runs) }[i] = r.win
                                null
                            } else baseline[p.name]?.get(i)
                            stats.record(r, ref)
                            val key = "${scenario.name},${p.team},${p.band}"
                            aggregate.getOrPut(key) { Stats() }.record(r, ref)
                            if (i + 1 == cfg.runs) {
                                summary.appendLine("$head,${stats.row()}")
                                timeouts += stats.timeouts
                                stats = Stats()
                                battles.flush()
                                summary.flush()
                            }
                        }
                        File(dir, "aggregate.csv").bufferedWriter().use { out ->
                            out.appendLine("scenario,team,band,$SUMMARY")
                            aggregate.forEach { (key, totals) ->
                                val line = "$key,${totals.row()}"
                                out.appendLine(line)
                                if (key.substringBefore(',') == scenario.name) println(line)
                            }
                        }
                    }
                }
            }
        } finally {
            pool.shutdownNow()
        }
        println("Growth audit output ${dir.absolutePath}")
        check(timeouts == 0) { "$timeouts unresolved battles. See battles.csv and raise --steps." }
    }
}
