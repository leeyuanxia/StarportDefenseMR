package com.starport.defense.mr.ui.console

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text
import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.SortieRoute
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.WeeklyActivity
import com.starport.defense.mr.domain.model.*
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.components.TacticalCard
import com.starport.defense.mr.ui.components.spatialClickable
import com.starport.defense.mr.ui.theme.AppColors

private val tasksToModes = mapOf(
    "forge_trial" to SortieMode.TRIAL,
    "forge_maze" to SortieMode.FOG_MAZE, "forge_endless" to SortieMode.ENDLESS,
)

@Composable
private fun ForgeTitle(title: String, note: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, color = AppColors.warmWhite, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
        Text(note, color = AppColors.amberBright, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ForgeNote(label: String, accent: Boolean = false) {
    Text(label, fontSize = 11.5.sp, lineHeight = 16.sp, color = if (accent) AppColors.amberBright else AppColors.mutedText)
}

@Composable
private fun ForgeMeter(n: Int, max: Int, tint: Color) {
    Box(Modifier.fillMaxWidth().height(6.dp).background(Color(0x30FFFFFF), RoundedCornerShape(5.dp))) {
        Box(Modifier.fillMaxWidth((n.toFloat() / max).coerceIn(0f, 1f)).fillMaxHeight().background(tint, RoundedCornerShape(5.dp)))
    }
}

@Composable
internal fun DailyForgePanel(state: StarportViewModel.UiState, vm: StarportViewModel, modifier: Modifier) {
    val s = state.save
    val d = s.dailyForge
    val tier = StarportCatalog.sideModeTier(s)
    val eligible = remember(s) { DailyForge.eligibleTargets(s) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TacticalCard(Modifier.weight(1.10f).fillMaxHeight(), padding = 14.dp) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ForgeTitle("今日目标  ${d.activity} / 100", "本地 04:00 刷新")
                ForgeMeter(d.activity, 100, AppColors.keplerAmber)
                ForgeNote("点目标前往对应玩法。救援 8 波＋试炼 6 波＋巡逻，即可领满。")
                DailyForge.tasks(s).forEach { task ->
                    val mode = tasksToModes[task.id]
                    Row(
                        Modifier.fillMaxWidth().background(if (task.claimed) Color(0x1824CDAD) else Color(0x11FFFFFF), RoundedCornerShape(10.dp))
                            .spatialClickable {
                                when {
                                    task.id == "forge_patrol" -> vm.openModal(StarportViewModel.ModalKind.PATROL)
                                    mode != null -> vm.openSortie(mode)
                                    task.id == "forge_elite" -> vm.openRescueTask()
                                    task.id == "forge_pair" -> if (d.today.elite >= 8) vm.openSortie(SortieMode.TRIAL) else vm.openRescueTask()
                                    else -> vm.openSortie(SortieMode.CAMPAIGN)
                                }
                            }.padding(horizontal = 9.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(task.title, modifier = Modifier.weight(1f), color = AppColors.warmWhite, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (task.claimed) "已达成" else "${task.progress}/${task.target}", fontSize = 11.sp,
                            color = if (task.claimed) AppColors.success else AppColors.mutedText)
                        Text(task.rewardLabel, fontSize = 11.sp, color = AppColors.amberBright)
                    }
                }
                ForgeNote("当档与上一档可计入。未达标每累计 8 个完整波次补 1 项，今日 ${d.completeWaves}/16。主动撤退无奖励。")
            }
        }

        TacticalCard(Modifier.weight(1f).fillMaxHeight(), padding = 14.dp) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val thresholds = listOf(30, 60, 100)
                val tickets = thresholds.sumOf { DailyForge.ticketsAt(it) }
                ForgeTitle("每日活跃奖励", "满活跃共 $tickets 张宝藏券")
                val activityWater = DailyForge.reward(tier, 100).guaranteedPotions
                val packWater = FreePack.DAILY.potions
                ForgeNote("每日洗练水共 ${activityWater + packWater} 瓶，满活跃 $activityWater 瓶，每日礼包另领 $packWater 瓶。", true)
                val overdue = d.pending.count { it.dayKey < d.dayKey }
                ForgeNote(if (overdue > 0) "往日还有 $overdue 项待领，点顶部一键领取。"
                    else "每档列出本档新增奖励，领高档时会补齐未领的低档。")
                val weeklyReady = WeeklyActivity.readyCount(s)
                Button(onClick = { vm.openDaily(3) }, size = ButtonDefaults.Small, modifier = Modifier.fillMaxWidth()) {
                    val hint = if (weeklyReady > 0) "待领 $weeklyReady 项" else "查看奖励"
                    Text("周活跃   ${WeeklyActivity.progress(s)} / ${WeeklyActivity.TARGET}    ·    $hint  ›", fontSize = 12.sp)
                }
                for ((index, n) in thresholds.withIndex()) {
                    val pending = d.pending.filter { it.threshold == n }
                    val ready = pending.isNotEmpty()
                    val earned = pending.firstOrNull { it.dayKey == d.dayKey && it.points > 0 }
                    // Saved rewards are incremental. Derive the same increments for future tiers.
                    val preview = earned ?: DailyForge.reward(tier, n)
                    val previous = DailyForge.reward(tier, if (earned == null && index > 0) thresholds[index - 1] else 0)
                    val points = preview.points - previous.points
                    val skillReward = if (eligible.isEmpty()) "碎片折算另加 ${preview.potions - previous.potions} 瓶洗练水"
                        else "手册 ×${preview.manuals - previous.manuals}  定向碎片 ×${preview.fragments - previous.fragments}"
                    Column(Modifier.fillMaxWidth().background(Color(0x12FFFFFF), RoundedCornerShape(12.dp)).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("$n 活跃  ·  宝藏券 ×${DailyForge.ticketsAt(n)}", fontWeight = FontWeight.Bold, color = AppColors.amberBright, fontSize = 14.sp)
                            Button(onClick = { vm.claimActivity(n) }, enabled = ready, size = ButtonDefaults.Small) {
                                Text(when {
                                    ready && pending.all { it.points == 0 } -> "补领碎片"
                                    ready -> "领取"
                                    d.todayClaimed >= n -> "已领"
                                    else -> "未达成"
                                }, fontSize = 11.sp)
                            }
                        }
                        when (n) {
                            60 -> ForgeNote("随机枪械碎片 ×${WeeklyActivity.DAILY_GUN_FRAGMENTS} · 全部集齐后转等量洗练水", true)
                            100 -> {
                                val rarity = WeeklyActivity.gemRarity(preview.tier, false)
                                ForgeNote("T${preview.tier} · 随机${AppColors.rarityName(rarity)}宝石 ×1", true)
                            }
                        }
                        val pointsLabel = if (earned?.forgeUnlocked ?: DailyForge.unlocked(s)) "强化点 +$points" else "强化点未解锁"
                        ForgeNote("$pointsLabel  洗练水 ×${preview.guaranteedPotions - previous.guaranteedPotions}  $skillReward")
                        ForgeNote("星币 ${preview.gold - previous.gold}  图纸 ${preview.blueprints - previous.blueprints}  基建 ${preview.materials - previous.materials}")
                    }
                }
                ForgeNote("每日随机宝石品级随副本阶位提升。T1–2 绿，T3–5 蓝，T6–8 紫，T9 起黄。")
            }
        }

        TacticalCard(Modifier.weight(1.03f).fillMaxHeight(), padding = 14.dp) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ForgeTitle("装备强化", "可用强化点 ${d.forgeBalance}")
                ForgeNote(state.lastSortieHint ?: "挑选优先强化的技能，或去练习档积累材料。", true)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Button(onClick = { vm.openRescueTask() }, size = ButtonDefaults.Small) { Text("环球救援", fontSize = 12.sp) }
                    Button(onClick = { vm.openSortie(SortieMode.TRIAL, true) }, size = ButtonDefaults.Small) { Text("试炼练习", fontSize = 12.sp) }
                }
                val upgrades = s.equipSlots.values.sumOf { (it.level - 90).coerceIn(0, 10) }
                ForgeMeter(upgrades, 60, AppColors.keplerAmber)
                ForgeNote(if (DailyForge.unlocked(s)) "六件 +100 进度 $upgrades/60 · 每级 2 点，每天最多 4 点。满活跃 30 天平均，50 天完美。"
                    else "任一装备达 90 级或进入 T10 后，达成每日活跃目标可获得装备强化点。")
                Button(onClick = { vm.selectTab(ConsoleTab.ARMORY); vm.selectArmorySub(1) }, size = ButtonDefaults.Small) { Text("前往装备强化  ›", fontSize = 12.sp) }
                ForgeNote("全套 +100 后，余额 80 点开放 +150 · 当前上限 +${DailyForge.gearLimit(s)}")
                ForgeNote("T10 起满活跃且完成两种副本目标，每 5 天另奖 200 图纸 · ${d.planDays}/5")
                SlotSuggestion(s, vm)
                ForgeTitle("指定技能碎片", "${d.targets.size} / 5")
                ForgeNote("每项技能每个达标日最多 ${DailyForge.DIRECTED_LIMIT} 片。超出后按顺序分配，若所有技能均已足量或达上限，每档余量转 1 洗练水。")
                val unassigned = d.pending.filter { it.points == 0 }.sumOf { it.fragments }
                if (unassigned > 0) ForgeNote("剩余 $unassigned 片，改选其他技能后补领。补领按原达标日计上限。", true)
                ForgeNote(when {
                    eligible.isEmpty() -> "已解锁技能碎片充足，日常手册和碎片改领洗练水。"
                    d.targets.isEmpty() -> "未指定时优先高等级技能。按点选顺序分配，点已选项可取消。"
                    else -> "按序补至 31 级所需数量。再次点击可取消。"
                })
                (d.targets + eligible).distinct().chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (id in pair) {
                            val idx = d.targets.indexOf(id)
                            val name = StarportCatalog.skillMap[id]?.name ?: id
                            Column(Modifier.weight(1f).background(if (idx >= 0) Color(0x4831BCC5) else Color(0x15FFFFFF), RoundedCornerShape(10.dp))
                                .spatialClickable { vm.toggleForgeTarget(id) }.padding(8.dp)) {
                                Text((if (idx >= 0) "${idx + 1} · " else "") + name, color = AppColors.warmWhite,
                                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val paid = d.directedByDay[d.dayKey]?.get(id) ?: 0
                                ForgeNote("还需 ${DailyForge.skillNeed(s, id)} 片 · 今日 $paid/${DailyForge.DIRECTED_LIMIT}")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SlotSuggestion(save: PlayerSaveState, vm: StarportViewModel) {
    val preview = remember(save) {
        listOf("cmd_dawn", "cmd_crimson", "cmd_glacier", "core_thermo", "core_cryo").firstNotNullOfOrNull { id ->
            SortieRoute.trySlot(save, id)?.let { id to it.first }
        }
    } ?: return
    val (id, after) = preview
    val beforeBonus = remember(save) { StarportCatalog.computeBonuses(save) }
    val afterBonus = remember(after) { StarportCatalog.computeBonuses(after) }
    val item = StarportCatalog.cosmetics.first { it.id == id }
    val atk = { b: CombatBonuses -> (b.atkFlat * (1f + b.atkPct)).toInt() }
    ForgeNote("空槽建议 · ${item.name}\n攻击 ${atk(beforeBonus)} → ${atk(afterBonus)}   城墙 ${beforeBonus.wallMaxHp} → ${afterBonus.wallMaxHp}\n${item.bonusLabel}")
    Button(onClick = { vm.applySuggestedSlot(id) }, size = ButtonDefaults.Small) { Text("确认装入效果槽 · 保留外观", fontSize = 11.sp) }
}
