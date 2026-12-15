package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.*
import java.time.Instant
import java.time.ZoneId

/** Pure save transformations. Call inside the same update as the battle, patrol or upgrade. */
object DailyForge {
    const val DIRECTED_LIMIT = 500

    private fun DailyForgeState.openDays(): Set<Long> = buildSet {
        add(dayKey)
        battle?.let { add(it.start.dayKey) }
        pending.forEach { add(it.dayKey) }
    }

    private fun epochSec() = System.currentTimeMillis() / 1000L
    private val thresholds = listOf(30, 60, 100)

    fun dayKey(now: Long = epochSec(), zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochSecond(now).atZone(zone).toLocalDateTime().minusHours(4).toLocalDate().toEpochDay()

    fun refresh(save: PlayerSaveState, now: Long = epochSec()): PlayerSaveState {
        val key = dayKey(now)
        val d = save.dailyForge
        if (key <= d.dayKey) return save
        // Skipped days do not create rewards. Importing a legacy save preserves its patrol stock.
        val refill = if (d.dayKey == Long.MIN_VALUE) 0 else 1
        val battle = d.battle?.let { if (it.start.dayKey == d.dayKey) it.copy(start = d.today) else it }
        val week = WeeklyActivity.weekOf(key)
        val battleWeek = battle?.let { WeeklyActivity.weekOf(it.start.dayKey) }
        val next = d.copy(today = ForgeDay(dayKey = key), battle = battle,
            weekProgress = d.weekProgress.filterKeys { it == week || it == battleWeek })
        val open = next.openDays()
        return save.copy(
            quickPatrolLeft = (save.quickPatrolLeft.coerceIn(0, 3) + refill).coerceAtMost(3),
            dailyForge = next.copy(directedByDay = d.directedByDay.filterKeys { it in open }),
        )
    }

    fun unlocked(save: PlayerSaveState): Boolean =
        StarportCatalog.sideModeTier(save) >= 10 || save.equipSlots.values.any { it.level >= 90 }

    fun upgradeCost(level: Int): Int = if (level in 90..99) 2 else 0

    // +90..100 already consumes 120 points over six slots. The remaining 80
    // unlock a shared +100..150 ceiling; do not charge the same progress six times.
    fun gearLimit(save: PlayerSaveState): Int {
        val lowest = save.equipSlots.values.minOfOrNull { it.level } ?: 0
        if (lowest < 100 || save.equipSlots.size != EquipSlot.entries.size) return 100
        val earned = save.dailyForge.forgeBalance.coerceIn(0, 80)
        return minOf(100 + earned * 50 / 80, lowest + 10)
    }

    fun levelBlock(save: PlayerSaveState, level: Int): String? = when {
        level >= 150 -> "已达完美强化 +150"
        level < 100 || level < gearLimit(save) -> null
        save.equipSlots.values.any { it.level < 100 } -> "先将六件装备全部强化到 +100"
        level >= (save.equipSlots.values.minOfOrNull { it.level } ?: 0) + 10 -> "请先强化最低等级装备，六件相差最多 10 级"
        else -> "强化上限 +${gearLimit(save)} · 继续完成每日活跃可提升至 +150"
    }

    fun spend(save: PlayerSaveState, level: Int): PlayerSaveState? {
        if (levelBlock(save, level) != null) return null
        val cost = upgradeCost(level)
        if (cost == 0) return save
        val d = save.dailyForge
        if (d.forgeBalance < cost) return null
        return save.copy(dailyForge = d.copy(forgeBalance = d.forgeBalance - cost))
    }

    fun ticketsAt(threshold: Int) = when (threshold) {
        30 -> 10
        60 -> 20
        100 -> 30
        else -> 0
    }

    fun cumulativeTickets(threshold: Int) = thresholds.filter { it <= threshold }.sumOf(::ticketsAt)

    /** Cumulative preview. Tasks store only the *increment* at each threshold. */
    fun reward(tier: Int, threshold: Int): DailyForgeReward {
        val t = tier.coerceIn(1, 15)
        val (gold, plans, materials, manuals, points) = when (threshold) {
            30 -> listOf(12500, 4, 3, 4, 1)
            60 -> listOf(25000, 9, 6, 10, 2)
            100 -> listOf(50000, 18, 12, 18, 4)
            0 -> listOf(0, 0, 0, 0, 0)
            else -> error("Unsupported activity threshold: $threshold")
        }
        val books = manuals * t / 10
        return DailyForgeReward(
            dayKey = Long.MIN_VALUE, threshold = threshold, tier = t,
            gold = gold * t * t / 100, blueprints = (plans * t + 9) / 10,
            materials = (materials * t + 9) / 10, manuals = books,
            fragments = books * (4 + 3 * t), points = points, potions = points, forgeUnlocked = t >= 10,
        )
    }

    private fun credit(
        save: PlayerSaveState, before: ForgeDay, after: ForgeDay,
        tier: Int, forgeUnlocked: Boolean,
    ): PlayerSaveState {
        val d = save.dailyForge
        val pending = d.pending.toMutableList()
        for ((i, threshold) in thresholds.withIndex()) {
            if (threshold <= before.activity || threshold > after.activity) continue
            if (pending.any { it.dayKey == before.dayKey && it.threshold == threshold }) continue
            val previous = reward(tier, thresholds.getOrNull(i - 1) ?: 0)
            val current = reward(tier, threshold)
            pending += current.copy(
                dayKey = before.dayKey, forgeUnlocked = forgeUnlocked,
                qualifiesForPlans = threshold == 100 && tier >= 10 && after.modeCount >= 2,
                gold = current.gold - previous.gold,
                blueprints = current.blueprints - previous.blueprints,
                materials = current.materials - previous.materials,
                manuals = current.manuals - previous.manuals,
                fragments = current.fragments - previous.fragments,
                points = current.points - previous.points,
                potions = current.potions - previous.potions,
            )
        }
        // A player can complete both real objectives after using the wave fallback.
        // Credit that day once even if the 100-activity chest was already claimed.
        var advanced = save
        if (before.activity == 100 && before.modeCount < 2 && after.modeCount >= 2 && tier >= 10) {
            val index = pending.indexOfFirst { it.dayKey == before.dayKey && it.threshold == 100 && it.points > 0 }
            if (index >= 0) pending[index] = pending[index].copy(qualifiesForPlans = true)
            else advanced = save.copy(blueprints = plus(save.blueprints, if (d.planDays == 4) 200 else 0),
                dailyForge = d.copy(planDays = (d.planDays + 1) % 5))
        }
        val weekly = WeeklyActivity.record(advanced.dailyForge, before, after, tier)
        return advanced.copy(dailyForge = weekly.copy(
            today = if (after.dayKey == d.dayKey) after else d.today,
            pending = pending,
        ))
    }

    fun patrol(save: PlayerSaveState, now: Long = epochSec()): PlayerSaveState {
        val s = refresh(save, now)
        val before = s.dailyForge.today
        if (before.patrol) return s
        return credit(s, before, before.copy(patrol = true), StarportCatalog.sideModeTier(s), unlocked(s))
    }

    fun beginBattle(
        save: PlayerSaveState, mode: SortieMode, stageId: Int, now: Long = epochSec(),
    ): PlayerSaveState {
        val s = refresh(save, now)
        val d = s.dailyForge
        return s.copy(dailyForge = d.copy(
            battleId = d.battleId + 1,
            battle = ForgeBattle(d.today, mode, stageId, StarportCatalog.sideModeTier(s), unlocked(s)),
        ))
    }

    fun finishBattle(
        save: PlayerSaveState, battleId: Long, summary: BattleResultSummary,
        now: Long = epochSec(),
    ): PlayerSaveState {
        val s = refresh(save, now)
        val d = s.dailyForge
        val run = d.battle ?: return s
        if (battleId != d.battleId) return s
        val consumed = s.copy(dailyForge = d.copy(battle = null))
        if (run.stageId !in 1..150 || (run.stageId + 9) / 10 !in (run.tier - 1)..run.tier) return consumed
        val a = if (run.start.dayKey == d.dayKey) d.today else run.start
        val wave = summary.reachedWave.coerceAtLeast(0)
        fun best(mode: SortieMode, old: Int, target: Int) =
            if (run.mode == mode) maxOf(old, wave.coerceAtMost(target)) else old
        // A loss on reaching wave N completed only N-1 waves. Do not give a second
        // dungeon credit for waves already used to complete that run's objective.
        val passed = when (run.mode) {
            SortieMode.ELITE, SortieMode.RESCUE -> wave >= 8
            SortieMode.TRIAL -> wave >= 6
            SortieMode.FOG_MAZE, SortieMode.ENDLESS -> wave >= 5
            SortieMode.CAMPAIGN -> false
        }
        val completed = if (passed || summary.victory) 0 else (wave - 1).coerceIn(0, 8)
        val after = a.copy(
            kills = (a.kills + summary.kills.coerceIn(0, 150)).coerceAtMost(150),
            bestWave = maxOf(a.bestWave, wave.coerceAtMost(10)),
            elite = maxOf(best(SortieMode.ELITE, a.elite, 8), best(SortieMode.RESCUE, a.elite, 8)),
            trial = best(SortieMode.TRIAL, a.trial, 6),
            maze = best(SortieMode.FOG_MAZE, a.maze, 5),
            endless = best(SortieMode.ENDLESS, a.endless, 5),
            completeWaves = (a.completeWaves + completed).coerceAtMost(16),
        )
        return credit(consumed, a, after, run.tier, run.forgeUnlocked)
    }

    fun readyCount(save: PlayerSaveState): Int = save.dailyForge.pending.size + WeeklyActivity.readyCount(save)

    fun tasks(save: PlayerSaveState): List<TaskItem> {
        val a = save.dailyForge.today
        fun item(id: String, title: String, progress: Int, target: Int, points: Int) =
            TaskItem("forge_$id", title, "日常", progress.coerceAtMost(target), target,
                "+$points 活跃", 0, 0, progress >= target)
        // Assign each makeup credit to one missing row; real completions always take precedence.
        var makeup = a.makeupCount
        fun mode(id: String, title: String, progress: Int, target: Int): TaskItem {
            if (progress >= target || makeup == 0) return item(id, title, progress, target, 20)
            makeup--
            return item(id, "累计补足 · $title", target, target, 20)
        }
        return listOf(
            item("patrol", "领取普通或快速巡逻", if (a.patrol) 1 else 0, 1, 10),
            item("battle", if (a.bestWave < 5 && a.battleDone) "累计补足 · 战斗" else "正常结算到第 5 波",
                if (a.battleDone) 5 else a.bestWave, 5, 20),
            item("kills", if (a.bestWave < 8 && a.kills < 150 && a.killsDone) "累计补足 · 击杀" else "消灭 150 只或达到第 8 波",
                if (a.killsDone) 150 else a.kills, 150, 10),
            mode("elite", "主线精英或环球救援到第 8 波", a.elite, 8),
            mode("trial", "元素试炼到第 6 波", a.trial, 6),
            mode("maze", "雾境迷宫到第 5 波", a.maze, 5),
            mode("endless", "无尽到第 5 波", a.endless, 5),
            item("pair", "完成两种副本目标", a.modeCount + a.makeupCount, 2, 20),
            item("ten", "任意战斗到第 10 波", a.bestWave, 10, 10),
        )
    }

    fun retreat(save: PlayerSaveState): PlayerSaveState =
        if (save.dailyForge.battle == null) save
        else save.copy(dailyForge = save.dailyForge.copy(battle = null))

    private val remainingCosts by lazy {
        IntArray(32).apply {
            for (lv in 30 downTo 0) this[lv] = this[lv + 1] + StarportCatalog.skillUpgradeFragmentCost(lv)
        }
    }

    fun skillNeed(save: PlayerSaveState, id: String): Int {
        if (!StarportCatalog.isSkillUnlocked(save.commanderLevel, id)) return 0
        val level = (save.skillLevels[id] ?: 0).coerceIn(0, 31)
        return (remainingCosts[level] - (save.skillFragments[id] ?: 0).coerceAtLeast(0)).coerceAtLeast(0)
    }

    fun eligibleTargets(save: PlayerSaveState): List<String> =
        StarportCatalog.skills.map { it.id }.filter { skillNeed(save, it) > 0 }

    fun toggleTarget(save: PlayerSaveState, skillId: String): Pair<PlayerSaveState, String> {
        val d = save.dailyForge
        val targets = d.targets.filter { skillNeed(save, it) > 0 }
        val name = StarportCatalog.skillMap[skillId]?.name ?: return save to "未知技能"
        val next = when {
            skillId in d.targets -> targets - skillId
            skillNeed(save, skillId) == 0 -> return save to "该技能尚未解锁或碎片已足够"
            targets.size >= 5 -> return save to "最多选择五项技能，请先取消一个目标"
            else -> targets + skillId
        }
        val message = if (skillId in next) "已指定$name · 优先级 ${next.size}" else "已取消指定$name"
        return save.copy(dailyForge = d.copy(targets = next)) to message
    }

    private fun plus(a: Int, b: Int) = (a.toLong() + b).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    /** Claim overdue and current rewards in a single save. Manuals here replace their
     * usual random fragment drop with the same number of directed fragments. */
    fun claim(
        save: PlayerSaveState, threshold: Int = 100, now: Long = epochSec(),
    ): Pair<PlayerSaveState, String> {
        val s = refresh(save, now)
        val d = s.dailyForge
        if (threshold !in thresholds || d.pending.none { it.threshold <= threshold }) {
            return s to "暂无可领的日常奖励"
        }
        val need = eligibleTargets(s).associateWith { skillNeed(s, it) }.toMutableMap()
        val order = d.targets.ifEmpty { need.keys.sortedByDescending { s.skillLevels[it] ?: 0 } }
        val stock = s.skillFragments.toMutableMap()
        // Keep each quota tied to the original day, even after a restart or a new target selection.
        val directed = d.directedByDay.mapValues { it.value.toMutableMap() }.toMutableMap()
        val remaining = mutableListOf<DailyForgeReward>()
        var gold = 0
        var plans = 0
        var mats = 0
        var manuals = 0
        var fragments = 0
        var potions = 0
        var tickets = 0
        var planDays = d.planDays
        var balance = 0
        var points = 0
        var claimed = d.today.claimed
        var reselect = false
        val given = mutableSetOf<String>()
        for (r in d.pending) {
            if (r.threshold > threshold) {
                remaining += r
                continue
            }
            // A fragment-only retry has zero points. Pay tickets only with the original credit.
            if (r.points > 0) tickets = plus(tickets, ticketsAt(r.threshold))
            if (r.qualifiesForPlans && r.points > 0) {
                planDays++
                if (planDays >= 5) {
                    plans = plus(plans, 200)
                    planDays = 0
                }
            }
            potions = plus(potions, r.guaranteedPotions)
            if (need.isEmpty()) {
                // An already paid chest may still have a fragment-only remainder.
                potions = plus(potions, if (r.fragments > 0 && r.points == 0) 1 else r.potions)
            } else {
                var left = r.fragments
                val paid = directed.getOrPut(r.dayKey) { mutableMapOf() }
                for (id in order) {
                    if (left == 0) break
                    val missing = need[id] ?: continue
                    val used = paid[id] ?: 0
                    val amount = minOf(missing, left, DIRECTED_LIMIT - used)
                    if (amount <= 0) continue
                    paid[id] = used + amount
                    stock[id] = (stock[id] ?: 0) + amount
                    if (amount == missing) need.remove(id) else need[id] = missing - amount
                    given += id
                    left -= amount
                    fragments = plus(fragments, amount)
                }
                if (left > 0) {
                    if (need.keys.any { (paid[it] ?: 0) < DIRECTED_LIMIT }) {
                        reselect = true
                        remaining += r.copy(gold = 0, blueprints = 0, materials = 0, manuals = 0,
                            fragments = left, points = 0, potions = 0, qualifiesForPlans = false)
                    } else {
                        // No other target can accept these fragments on their earning day.
                        potions = plus(potions, 1)
                    }
                }
                manuals = plus(manuals, r.manuals)
            }
            if (r.dayKey == d.dayKey) claimed = maxOf(claimed, r.threshold)
            gold = plus(gold, r.gold)
            plans = plus(plans, r.blueprints)
            mats = plus(mats, r.materials)
            points = plus(points, r.points)
            if (r.forgeUnlocked) balance = plus(balance, r.points)
        }
        if (s.treasureTickets > Int.MAX_VALUE - tickets) return s to "宝藏券已达上限，奖励已保留"
        val open = d.copy(pending = remaining).openDays()
        val next = s.copy(
            treasureTickets = plus(s.treasureTickets, tickets),
            gold = plus(s.gold, gold), blueprints = plus(s.blueprints, plans),
            wallMaterials = plus(s.wallMaterials, mats), manuals = plus(s.manuals, manuals),
            potions = plus(s.potions, potions), skillFragments = stock,
            dailyForge = d.copy(
                today = d.today.copy(claimed = claimed), pending = remaining,
                forgeBalance = plus(d.forgeBalance, balance), lifetimeForgePoints = plus(d.lifetimeForgePoints, points),
                planDays = planDays,
                directedByDay = directed.filter { (day, values) -> day in open && values.isNotEmpty() },
            ),
        )
        val extras = WeeklyActivity.dailyExtras(next, d.pending.filter { it.threshold <= threshold && it.points > 0 })
        val text = buildList {
            if (tickets > 0) add("先锋宝藏券+$tickets")
            if (extras.detail.isNotEmpty()) add(extras.detail)
            if (points > 0) add("星币+$gold 图纸+$plans 基建+$mats 打造+$points")
            if (potions > 0) add("洗练水+$potions")
            if (fragments > 0) {
                val skill = if (given.size == 1) StarportCatalog.skillMap[given.first()]?.name.orEmpty() else "${given.size}项技能"
                add("${skill}碎片+$fragments")
                if (d.targets.isEmpty()) add("可自选定向技能")
            }
            if (reselect) add("目标已足或已达每日 500 片，请改选其他技能补领")
        }.joinToString(" · ")
        return extras.save to text.ifEmpty { "技能碎片已充足" }
    }
}
