package com.starport.defense.mr.data

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.WeeklyActivity
import com.starport.defense.mr.domain.model.*
import org.json.JSONArray
import org.json.JSONObject

/** The same payload is used for local backups and cloud saves. Never re-roll a pending reward. */
internal object DailyForgeCodec {
    private fun encodeDay(d: ForgeDay) = JSONObject().apply {
        put("key", d.dayKey)
        put("patrol", d.patrol)
        put("kills", d.kills)
        put("wave", d.bestWave)
        put("elite", d.elite)
        put("trial", d.trial)
        put("maze", d.maze)
        put("endless", d.endless)
        put("completeWaves", d.completeWaves)
        put("claimed", d.claimed)
    }

    private fun JSONObject.count(key: String, max: Int = Int.MAX_VALUE) =
        optLong(key, 0L).coerceIn(0L, max.toLong()).toInt()

    private fun decodeDay(o: JSONObject) = ForgeDay(
        dayKey = o.optLong("key", Long.MIN_VALUE), patrol = o.optBoolean("patrol", false),
        kills = o.count("kills", 150), bestWave = o.count("wave", 10),
        elite = o.count("elite", 8), trial = o.count("trial", 6),
        maze = o.count("maze", 5), endless = o.count("endless", 5),
        completeWaves = o.count("completeWaves", 16), claimed = o.count("claimed", 100),
    )

    fun encode(d: DailyForgeState) = JSONObject().apply {
        put("today", encodeDay(d.today))
        put("battleId", d.battleId)
        d.battle?.let { b ->
            put("battle", JSONObject().apply {
                put("start", encodeDay(b.start))
                put("mode", b.mode.name)
                put("stage", b.stageId)
                put("tier", b.tier)
                put("unlocked", b.forgeUnlocked)
            })
        }
        put("targets", JSONArray(d.targets))
        put("forgeBalance", d.forgeBalance)
        put("lifetimeForgePoints", d.lifetimeForgePoints)
        put("legacyRounds", d.legacyRounds)
        put("weekProgress", JSONObject(d.weekProgress.mapKeys { it.key.toString() }))
        put("pendingWeeks", JSONObject(d.pendingWeeks.mapKeys { it.key.toString() }))
        put("planDays", d.planDays)
        put("directedByDay", JSONArray().apply {
            d.directedByDay.forEach { (day, counts) ->
                put(JSONObject().apply {
                    put("day", day)
                    counts.forEach { (id, count) -> put(id, count) }
                })
            }
        })
        put("pending", JSONArray().apply {
            d.pending.forEach { r ->
                put(JSONObject().apply {
                    put("day", r.dayKey)
                    put("threshold", r.threshold)
                    put("tier", r.tier)
                    put("gold", r.gold)
                    put("blueprints", r.blueprints)
                    put("materials", r.materials)
                    put("manuals", r.manuals)
                    put("fragments", r.fragments)
                    put("points", r.points)
                    put("potions", r.potions)
                    put("unlocked", r.forgeUnlocked)
                    put("planDay", r.qualifiesForPlans)
                })
            }
        })
    }

    fun decode(o: JSONObject?): DailyForgeState {
        if (o == null) return DailyForgeState()
        val today = o.optJSONObject("today")?.let(::decodeDay) ?: ForgeDay()
        val battle = o.optJSONObject("battle")?.let { b ->
            val start = b.optJSONObject("start")?.let(::decodeDay) ?: return@let null
            val mode = SortieMode.entries.firstOrNull { it.name == b.optString("mode") } ?: return@let null
            ForgeBattle(start, mode, b.optInt("stage"), b.optInt("tier").coerceIn(1, 15), b.optBoolean("unlocked", false))
        }
        val targets = o.optJSONArray("targets") ?: JSONArray()
        val pending = o.optJSONArray("pending") ?: JSONArray()
        val paid = o.optJSONArray("directedByDay") ?: JSONArray()
        val directed = buildMap<Long, Map<String, Int>> {
            for (i in 0 until paid.length()) {
                val row = paid.optJSONObject(i) ?: continue
                val day = row.optLong("day", Long.MIN_VALUE)
                if (day == Long.MIN_VALUE || day > today.dayKey) continue
                val counts = StarportCatalog.skillMap.keys.associateWith {
                    row.count(it, DailyForge.DIRECTED_LIMIT)
                }.filterValues { it > 0 }
                if (counts.isNotEmpty()) put(day, counts)
            }
        }
        val points = o.count("lifetimeForgePoints")
        val week = WeeklyActivity.weekOf(today.dayKey)
        fun weekMap(name: String, limit: Int): Map<Long, Int> = buildMap {
            val map = o.optJSONObject(name) ?: return@buildMap
            for (key in map.keys()) {
                val monday = key.toLongOrNull() ?: continue
                if (monday !in -365000000000L..week || WeeklyActivity.weekOf(monday) != monday) continue
                val value = map.count(key, limit)
                if (value > 0) put(monday, value)
            }
        }
        val legacy = if (o.has("legacyRounds")) o.count("legacyRounds")
            else points / 20 - o.count("claimedForgeRounds", points / 20)
        val progress = weekMap("weekProgress", WeeklyActivity.TARGET).toMutableMap()
        if (week != Long.MIN_VALUE && today.activity > 0) {
            progress[week] = maxOf(progress[week] ?: 0, today.activity)
        }
        return DailyForgeState(
            today = today,
            battleId = o.optLong("battleId", 0L).coerceAtLeast(0L),
            battle = battle,
            targets = (0 until targets.length()).map { targets.optString(it) }
                .filter { it in StarportCatalog.skillMap }.distinct().take(5),
            forgeBalance = o.count("forgeBalance", points),
            lifetimeForgePoints = points,
            legacyRounds = legacy,
            weekProgress = progress,
            pendingWeeks = weekMap("pendingWeeks", 15),
            planDays = o.count("planDays", 4),
            directedByDay = directed,
            pending = (0 until pending.length()).mapNotNull { index ->
                val r = pending.optJSONObject(index) ?: return@mapNotNull null
                val day = r.optLong("day", Long.MIN_VALUE)
                val threshold = r.optInt("threshold")
                if (day == Long.MIN_VALUE || day > today.dayKey || threshold !in listOf(30, 60, 100)) {
                    return@mapNotNull null
                }
                DailyForgeReward(
                    day, threshold, r.optInt("tier").coerceIn(1, 15),
                    r.count("gold", 112500), r.count("blueprints", 27), r.count("materials", 18),
                    r.count("manuals", 27), r.count("fragments", 1323), r.count("points", 4),
                    r.count("potions", 4), r.optBoolean("unlocked", false),
                    threshold == 100 && r.optBoolean("planDay", false),
                )
            }.distinctBy { it.dayKey to it.threshold },
        )
    }
}
