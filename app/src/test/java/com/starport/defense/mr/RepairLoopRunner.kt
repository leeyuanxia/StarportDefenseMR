package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.panelAttack
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.ceil

/** Matched tests keep the same codex stats and squad fire even when repair is disabled.
 * With --seed=N each collection seed gets its own non-overlapping stream of combat seeds.
 * Example: results 10 --stage=150 --seed=173950000 PAIR_LIVE TRIO_LIVE
 */
object RepairLoopRunner {
    private data class Record(val id: Int, val name: String, val spawn: Float, val hp: Float, val shield: Float) {
        var death = 0f
        var fire = 0f
        var arc = 0f
        var wind = 0f
        var damage = 0.0
        var largest = 0f
    }
    private class Probe : BattleSimulation.BossProbe {
        val records = linkedMapOf<Int, Record>()
        override fun spawn(e: LiveEnemy,time: Float) {
            records[e.id] = Record(e.id,e.spec.id,time,e.maxHp,e.shield)
        }
        override fun death(e: LiveEnemy,time: Float) {
            records[e.id]?.death=time
        }
        override fun burn(e: LiveEnemy,source: String,amount: Float,portion: Float) {
            val record=records[e.id] ?: return
            when (source) {
                "thermo" -> record.fire += portion
                "arc" -> record.arc += portion
                "singularity" -> record.wind += portion
                else -> error(source)
            }
            record.damage += amount
            record.largest=maxOf(record.largest,amount)
        }
    }
    private const val RAMP = "RAMP_LIVE@1:1.04:1.04"
    private data class Row(val battle: String, val bosses: List<String>)
    private fun sample(stage: Int, team: String, band: String, chest: Int, seed: Long, mode: String): Row {
        val save=GrowthLoadoutAudit.profile(stage,band,team,chest)
        val natural=mode=="CURRENT" || mode=="RAMP"
        val drive=mode.startsWith("TRIO")
        val repair=natural || mode=="REPAIR" || mode.startsWith("PAIR") || drive
        val pot=mode=="POT" || mode.startsWith("PAIR") || drive
        val config=if(natural) save else save.copy(
            // Give both control and treatment identical 1★ ownership. The passive slot alone changes.
            cosmeticStars=save.cosmeticStars + mapOf("wall_12" to 1, "wall_10" to 1),
            activeWallId="wall_titan",additionalWallIds=buildList {
                if (pot) add("wall_12")
                if (drive) add("wall_10")
            },
            mercLeftId=if(repair)"merc_iron" else "")
        val ref=StarportCatalog.computeBonuses(config)
        if (!repair) check(ref.copy(mercLeftId="merc_iron")==StarportCatalog.computeBonuses(config.copy(mercLeftId="merc_iron")))
        val scale=GrowthScenarioRunner.replayHp(stage,if(mode=="CURRENT" || mode.endsWith("_LIVE"))"LIVE" else RAMP)
        val probe=Probe()
        val sim=StarportSimulationTest.CampaignFixture.runHeadlessStage(stage,config,seed,120_000,scale) {
            it.bossProbe=probe
            check(it.bonuses.activeWallStars==StarportCatalog.activeWallStars(config))
        }
        val result=sim.lastResult
        val atk=ref.panelAttack()
        val cap=BattleSimulation.L2_PERCENT_ATK_CAP_MUL * atk
        val key="$mode,$stage,$team,$band,$chest,$seed"
        val w=sim.classicWalls
        val survivors=sim.enemies.filter { it.hp>0f }
        val battle=listOf(key,if(result?.victory==true)1 else 0,sim.wave,sim.elapsedSec,sim.hp,sim.maxHp,atk,
            w.cauldronCasts,w.cauldronThrows,w.cauldronBossThrows,sim.engineer.pulses,sim.engineer.applied,
            ref.activeWallStars!!.entries.joinToString("|"){"${it.key}=${it.value}"},
            w.driveTriggers,ref.wallGemCdReduction,if(result==null)1 else 0,
            survivors.size,survivors.count { it.isElite },survivors.count { it.isBoss },
            survivors.count { it.z <= it.wallStopZ + .001f },
            survivors.groupingBy { it.spec.id }.eachCount().entries.joinToString("|") { "${it.key}=${it.value}" }
        ).joinToString(",")
        return Row(battle,probe.records.values.map { r ->
            check(r.largest<=cap*1.00001f)
            listOf(key,r.name,r.spawn,r.death,r.hp,r.shield,cap,ceil(r.hp.toDouble()/cap).toInt(),
                r.fire,r.arc,r.wind,r.largest,r.damage).joinToString(",")
        })
    }

    @JvmStatic fun main(args:Array<String>) {
        val out=File(args[0]).apply { mkdirs() }
        val runs=args[1].toInt().also { require(it > 0) }
        val stages=args.find { it.startsWith("--stage=") }?.substringAfter('=')?.toInt()
            ?.let { require(it in 146..150); it..it } ?: 146..150
        val seedBase=args.find { it.startsWith("--seed=") }?.substringAfter('=')?.toLong()
        val modes=args.drop(2).filterNot { it.startsWith("--") }
        require(modes.isNotEmpty() && modes.all { it in setOf("PAIR_LIVE","TRIO_LIVE","CURRENT","RAMP",
            "PAIR","TRIO","POT","REPAIR","NONE") })
        val pool=Executors.newFixedThreadPool(9)
        try {
            File(out,"loop.csv").bufferedWriter().use { battles ->
                File(out,"boss.csv").bufferedWriter().use { bosses ->
                    val keys="mode,stage,team,band,chest,seed"
                    battles.appendLine("$keys,win,wave,seconds,hp,maxHp,attack,casts,thrown,bossThrows,repairTicks,restored,walls,driveTriggers,cdReduction,timeout,survivors,elites,bosses,inReach,survivingIds")
                    bosses.appendLine("$keys,boss,spawn,death,maxHp,shield,cap,minimumHits,fire,arc,wind,largest,burnDamage")
                    for(mode in modes) {
                        val results=buildList {
                            for (chest in 20261213..20261217) for (stage in stages) for(team in listOf("ICE","WIND"))
                                for (b in BuildBand.entries) repeat(runs) { i ->
                                    val seed=if(seedBase==null)
                                        (if(chest <= 20261214) 83_521_000L else 96_544_000L)+stage*1000L+i*37
                                    else seedBase+((chest-20261213)*5L+stage-146)*runs*37L+i*37L
                                    add(pool.submit<Row>{sample(stage,team,b.name,chest,seed,mode)})
                                }
                        }
                        for(job in results) {
                            val row=job.get()
                            battles.appendLine(row.battle)
                            row.bosses.forEach { bosses.appendLine(it) }
                        }
                        battles.flush()
                        bosses.flush()
                        println("$mode ${results.size} complete")
                    }
                }
            }
        } finally {pool.shutdownNow()}
    }
}
