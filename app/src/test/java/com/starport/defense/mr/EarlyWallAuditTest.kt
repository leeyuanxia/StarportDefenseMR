package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.model.BattleOverlay
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors

/** Optional local replay. Only a combat loadout is needed, not an account or a writable save. */
class EarlyWallAuditTest {
    private fun measureOpeningShots(profile: com.starport.defense.mr.domain.model.PlayerSaveState, file: File) {
        file.bufferedWriter().use { out ->
            out.appendLine("profile,stage,wave,monster,hp,baseHit,hits")
            for (stage in 1..7) for ((name, save) in listOf("starter" to StarportCatalog.freshStarterSaveState(1_796_700_000L), "current" to profile)) {
                val sim = BattleSimulation(911L)
                val stats = StarportCatalog.computeBonuses(save).copy(critRate = 0f)
                sim.start(StarportCatalog.stageMap.getValue(stage), stats, save.skillLevels, coop = false,
                    customSeed = 911L, commanderLv = save.commanderLevel)
                sim.cooldowns["gun"] = 9999f
                val seen = mutableSetOf<Pair<Int, String>>()
                var frames = 0
                while (sim.lastResult == null && frames++ < 13000) {
                    for (e in sim.enemies) {
                        if (e.isBoss || e.isElite || !seen.add(sim.wave to e.spec.id)) continue
                        val t = e.copy(hp = e.maxHp, shield = e.maxShield, burrowed = false, z = 1.5f)
                        val base = sim.computeGunShotBaseDamage()
                        var hits = 0
                        var firstHit = 0f
                        while (t.hp > 0f && hits < 200) {
                            val d = sim.applyDamage(t, base, sim.gunElement, "gun", isProjectile = true, absoluteHit = true)
                            if (hits++ == 0) firstHit = d
                        }
                        out.appendLine("$name,$stage,${sim.wave},${t.spec.id},${t.maxHp},$firstHit,$hits")
                    }
                    sim.enemies.clear()
                    sim.step(0.05f)
                }
            }
        }
    }

    @Test fun countCampaignCongestion() {
        val dir = File("build/early-wall")
        val batch = System.getenv("STARPORT_WALL_AUDIT")
        assumeTrue(!batch.isNullOrBlank())
        val count = System.getenv("STARPORT_WALL_RUNS")?.toInt() ?: 20
        val profile = PlayerSaveCodec.fromJson(JSONObject(File(dir, "loadout.json").readText()))
        measureOpeningShots(profile, File(dir, "$batch-shots.csv"))
        val stats = StarportCatalog.computeBonuses(profile)
        val pool = Executors.newFixedThreadPool(6)
        val preferred = setOf("gun", "thermo", "cryo", "arc", "orbital_laser", "vibro_blade", "singularity")
        try {
            File(dir, "$batch.csv").bufferedWriter().use { out ->
                out.appendLine("stage,seed,won,seconds,wallVisitors,peakAtWall,secondsWithCrowd,peakOnField,wallHP,shield,attack,flatDR")
                for (stage in listOf(5,4,6,3,7,8,1,2,9,10)) {
                    val samples = List(count) { i ->
                        pool.submit<String> {
                            val seed = 10310000L + 1000 * stage + 37 * i
                            val sim = BattleSimulation(seed)
                            sim.start(StarportCatalog.stageMap.getValue(stage), stats, profile.skillLevels, coop = false,
                                customSeed = seed, commanderLv = profile.commanderLevel)
                            val visitors = hashSetOf<Int>()
                            var peak = 0
                            var crowded = 0
                            var field = 0
                            var steps = 0
                            while (sim.lastResult == null && steps++ < 60000) {
                                when (sim.overlay) {
                                    BattleOverlay.DRAFT -> {
                                        val draft = sim.draftOptions
                                        val pick = draft.indexOfFirst { it.isNewLearn && sim.activeSkills.size < 4 && it.skillId in preferred }
                                            .takeIf { it >= 0 }
                                            ?: draft.indexOfFirst { it.isNewLearn && sim.activeSkills.size < 4 }.takeIf { it >= 0 }
                                            ?: draft.indexOfFirst { it.skillId in preferred }
                                        sim.pickDraft(pick.coerceAtLeast(0))
                                    }
                                    BattleOverlay.AIRDROP -> sim.claimAirdrop()
                                    else -> {
                                        sim.activeSupplyPod?.let { sim.tryOpenSupplyPodAt(it.x, it.z) }
                                        sim.step(0.05f)
                                        var front = 0
                                        field = maxOf(field, sim.enemies.size)
                                        for (e in sim.enemies) {
                                            if (e.hp > 0f && !e.isBoss && !e.isElite && !e.attacksAtRange && e.z <= e.wallStopZ + .001f) {
                                                front++
                                                visitors.add(e.id)
                                            }
                                        }
                                        peak = maxOf(peak, front)
                                        if (front >= 5) crowded++
                                    }
                                }
                            }
                            val won = when (sim.lastResult?.victory) { true -> 1; false -> 0; null -> -1 }
                            listOf(stage, seed, won, sim.elapsedSec, visitors.size, peak, crowded / 20f,
                                field, sim.hp, sim.shieldHp, stats.atkFlat, stats.flatWallDr).joinToString(",")
                        }
                    }
                    for (item in samples) out.appendLine(item.get())
                    out.flush()
                }
            }
        } finally { pool.shutdownNow() }
    }
}
