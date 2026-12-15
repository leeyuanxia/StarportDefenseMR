package com.starport.defense.mr.ui.console

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.*
import com.starport.defense.mr.BuildConfig
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.CollectionLoot
import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.FreePacks
import com.starport.defense.mr.domain.engine.RewardRules
import com.starport.defense.mr.domain.model.EnemyTier
import com.starport.defense.mr.domain.model.Faction
import com.starport.defense.mr.domain.model.MoveLayer
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.components.AssetImage
import com.starport.defense.mr.ui.components.FrostedPillChip
import com.starport.defense.mr.ui.components.FrostedSegmentBar
import com.starport.defense.mr.ui.components.PedestalShowcase
import com.starport.defense.mr.ui.components.SmallTag
import com.starport.defense.mr.ui.components.TacticalCard
import com.starport.defense.mr.ui.components.spatialClickable
import com.starport.defense.mr.ui.theme.AppColors
import java.util.Locale

private fun chestRates(legendary: Float, mythic: Float, supreme: Float): String =
    String.format(Locale.ROOT, "黄 %.2f%% · 红 %.2f%% · 至尊 %.2f%%", legendary * 100, mythic * 100, supreme * 100)

private val standardRates = with(StarportCatalog) {
    chestRates(CHEST_RATE_LEGENDARY, CHEST_RATE_MYTHIC, CHEST_RATE_SUPREME)
}
private val brilliantRates = with(StarportCatalog) {
    chestRates(BRILLIANT_RATE_LEGENDARY, BRILLIANT_RATE_MYTHIC, BRILLIANT_RATE_SUPREME)
}

@Composable
fun SupplyTab(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val packs = FreePacks.availability(state.save)
    val packLabel = if (packs.ready.isEmpty()) "免费礼包" else "免费礼包 · ${packs.ready.size}"
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            FrostedSegmentBar(
                options = listOf("补给宝箱", "异星图鉴", "每日活跃", "每周活跃", "新兵与成就", packLabel, "先锋宝藏"),
                selectedIndex = state.supplySub,
                onSelect = { vm.selectSupplySub(it) },
            )
            if (state.supplySub == 6) {
                SmallTag("宝藏券 ${state.save.treasureTickets} · 赤晶 ${state.save.redCrystals}", Color(0x443B1F2B), AppColors.amberBright)
            } else if (state.supplySub == 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallTag("三箱独立保底", Color(0x443B1F2B), AppColors.amberBright)
                    SmallTag("🔑 普通钥匙 ${state.save.supplyKeys}", Color(0x32FFFFFF), AppColors.warmWhite)
                    SmallTag("🗝 璀璨钥匙 ${state.save.brilliantKeys}", AppColors.rarityColor(5).copy(alpha = 0.35f), AppColors.amberBright)
                }
            } else if (state.supplySub == 1) {
                val unclaimedCodex = StarportCatalog.claimableCodexIds(state.save).size
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { vm.claimAllCodexDiamonds() },
                        enabled = unclaimedCodex > 0,
                        size = ButtonDefaults.Small,
                        colors = if (unclaimedCodex > 0) ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk) else ButtonDefaults.buttonColors(),
                    ) {
                        Text(
                            if (unclaimedCodex > 0) "★ 一键领图鉴 (+${unclaimedCodex * 30}💎)" else "已遭遇图鉴已领完",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    SearchField(
                        value = state.codexQuery,
                        onValueChange = { vm.setCodexQuery(it) },
                        onSearch = {},
                        modifier = Modifier.width(240.dp),
                        placeholder = { Text("搜索单位 / 弱点 / 抗性", maxLines = 1, softWrap = false) },
                    )
                }
            } else if (state.supplySub == 5) {
                Button(
                    onClick = { vm.claimFreePacks() },
                    enabled = packs.ready.isNotEmpty(),
                    size = ButtonDefaults.Small,
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                ) {
                    Text(when {
                        packs.clockBehind -> "请检查设备日期"
                        packs.ready.isEmpty() -> "本期礼包已领完"
                        else -> "一键领取礼包 (${packs.ready.size})"
                    }, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                }
            } else {
                val readyTasks = StarportCatalog.claimableTasks(state.save).size + DailyForge.readyCount(state.save)
                Button(
                    onClick = { vm.claimAllTasks() },
                    enabled = readyTasks > 0,
                    size = ButtonDefaults.Small,
                    colors = if (readyTasks > 0) ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk) else ButtonDefaults.buttonColors(),
                ) {
                    Text(
                        if (readyTasks > 0) "★ 一键领取全部任务 ($readyTasks)" else "✓ 当前无可领任务",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        when (state.supplySub) {
            0 -> {
                var showMerc by rememberSaveable { mutableStateOf(false) }
                // 3 Gacha Chest Cards with signature colored top accent bar matching `11-supply-gacha.png`!
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    StarportCatalog.gachaBanners.forEach { b ->
                        if (b.id == "skin" && showMerc) {
                            MercChoiceCard(state, vm, Modifier.weight(1f)) { showMerc = false }
                            return@forEach
                        }
                        val isBrilliantBanner = RewardRules.acceptsBrilliantKey(b.id)
                        val (legCur, mythCur) = RewardRules.counters(state.save, b.id)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(20.dp))
                                .background(Brush.verticalGradient(listOf(AppColors.cardDarkAlt, AppColors.cardDark)))
                                .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(20.dp)),
                        ) {
                            // Bold colored top stripe (gold / cyan / magenta)
                            Box(Modifier.fillMaxWidth().height(4.dp).background(b.accent))
                            Column(
                                modifier = Modifier.fillMaxSize().padding(13.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                if (b.id == "skin") {
                                    Row(
                                        Modifier.fillMaxWidth().height(84.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        AssetImage(b.chestAsset, b.name, Modifier.size(76.dp))
                                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text("每 20 抽送 5 片 · ${state.save.skinDrawProgress}/20", color = AppColors.amberBright, fontSize = 11.sp)
                                            Button(onClick = { showMerc = true }, size = ButtonDefaults.Small) {
                                                Text("佣兵自选 ${state.save.mercChoiceShards} 片 · 规则", fontSize = 11.sp, maxLines = 1)
                                            }
                                        }
                                    }
                                } else PedestalShowcase(b.accent, 114.dp) {
                                    AssetImage(b.chestAsset, b.name, Modifier.size(94.dp))
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(b.name, fontSize = 18.sp, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                                    val contents = when (b.id) {
                                        "gem" -> "全 6 部位宝石"
                                        "gear" -> "图纸、基建、手册、技能碎片与洗练水"
                                        else -> "洗练水45% 锻造石30% 基建10% 枪10% 佣兵5% · 包色定数量"
                                    }
                                    Text(contents, color = AppColors.hintText, fontSize = 11.5.sp)
                                    val normal = if (isBrilliantBanner) "星钻" else "星钻 / 普通钥匙"
                                    Text(if (b.id == "gem") "星钻 · ${StarportCatalog.gemRateLabel(false)} · 最高黄" else "$normal · $standardRates", color = AppColors.mutedText, fontSize = 11.sp)
                                    if (isBrilliantBanner) {
                                        Text(if (b.id == "gem") "璀璨 · ${StarportCatalog.gemRateLabel(true)}" else "璀璨钥匙必紫+ · $brilliantRates", color = AppColors.amberBright, fontSize = 11.sp)
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("传说黄保底", color = AppColors.hintText, fontSize = 11.sp)
                                        Text("$legCur / ${StarportCatalog.PITY_LEGENDARY_THRESHOLD}", color = AppColors.rarityColor(5), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                    LinearProgressIndicator(
                                        progress = { (legCur.toFloat() / StarportCatalog.PITY_LEGENDARY_THRESHOLD).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().height(4.dp),
                                        colors = LinearProgressDefaults.linearProgressColors(backgroundColor = Color(0x24FFFFFF), indicatorColor = AppColors.rarityColor(5)),
                                    )
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(if (b.id == "gem") "绝世红保底 · 仅璀璨" else "绝世红保底", color = AppColors.hintText, fontSize = 11.sp)
                                        Text("$mythCur / ${StarportCatalog.PITY_MYTHIC_THRESHOLD}", color = AppColors.rarityColor(6), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                    LinearProgressIndicator(
                                        progress = { (mythCur.toFloat() / StarportCatalog.PITY_MYTHIC_THRESHOLD).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().height(4.dp),
                                        colors = LinearProgressDefaults.linearProgressColors(backgroundColor = Color(0x24FFFFFF), indicatorColor = AppColors.rarityColor(6)),
                                    )
                                }
                                val keysOwned = if (isBrilliantBanner) state.save.brilliantKeys else state.save.supplyKeys
                                val keyIcon = if (isBrilliantBanner) "🗝" else "🔑"
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (keysOwned >= 10) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = { vm.pullGacha(b.id, 1, useKey = true) },
                                                modifier = Modifier.weight(0.9f),
                                                size = ButtonDefaults.Small,
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E5B3A), contentColor = AppColors.warmWhite),
                                            ) {
                                                Text("$keyIcon 单开 (1把)", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                            }
                                            Button(
                                                onClick = { vm.pullGacha(b.id, 10, useKey = true) },
                                                modifier = Modifier.weight(1.35f),
                                                size = ButtonDefaults.Small,
                                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.success, contentColor = AppColors.darkInk),
                                            ) {
                                                Text("$keyIcon 钥匙十连 (余$keysOwned)", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                                            }
                                        }
                                    } else if (keysOwned > 0) {
                                        Button(
                                            onClick = { vm.pullGacha(b.id, 1, useKey = true) },
                                            modifier = Modifier.fillMaxWidth(),
                                            size = ButtonDefaults.Small,
                                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.success, contentColor = AppColors.darkInk),
                                        ) {
                                            Text(
                                                if (b.id == "gem") "🗝 璀璨宝石箱（余$keysOwned）" else if (isBrilliantBanner) "🗝 璀璨钥匙免费开（必紫+ · 余$keysOwned）" else "🔑 补给钥匙免费开（余$keysOwned）",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { vm.pullGacha(b.id, 1) },
                                            modifier = Modifier.weight(1f),
                                            size = ButtonDefaults.Small,
                                        ) {
                                            Text("单抽 ${b.singleCost}💎", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                        }
                                        Button(
                                            onClick = { vm.pullGacha(b.id, 10) },
                                            modifier = Modifier.weight(1f),
                                            size = ButtonDefaults.Small,
                                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                                        ) {
                                            Text("十连 ${b.tenCost}💎", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FrostedPillChip("全部 (${StarportCatalog.enemies.size})", selected = state.codexFactionFilter == null, onClick = { vm.setCodexFaction(null) })
                    Faction.entries.forEach { f ->
                        FrostedPillChip(f.displayName, selected = state.codexFactionFilter == f, onClick = { vm.setCodexFaction(f) })
                    }
                }
                val q = state.codexQuery.trim().lowercase()
                val list = StarportCatalog.enemies.filter { e ->
                    (state.codexFactionFilter == null || e.faction == state.codexFactionFilter) &&
                        (q.isEmpty() || e.name.lowercase().contains(q) || e.weaknessLabel.lowercase().contains(q) || e.immuneLabel.lowercase().contains(q))
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(list, key = { it.id }) { e ->
                        val fc = e.faction.color
                        val claimed = e.id in state.save.claimedCodexIds
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xC80E1422))
                                .border(1.2.dp, fc.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                                .spatialClickable { vm.openMonsterDossier(e.id) }
                                .padding(9.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(92.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Brush.radialGradient(listOf(fc.copy(alpha = 0.28f), Color(0xEE080B14)))),
                                contentAlignment = Alignment.Center,
                            ) {
                                AssetImage(e.assetPath, e.name, Modifier.size(if (e.tier == EnemyTier.BOSS) 82.dp else if (e.tier == EnemyTier.ELITE) 74.dp else 64.dp))
                                SmallTag(
                                    when (e.layer) {
                                        MoveLayer.FLYING -> "✈飞行"
                                        MoveLayer.BURROW -> "潜地"
                                        MoveLayer.GROUND -> "地面"
                                    },
                                    if (e.layer == MoveLayer.FLYING) Color(0xCC0284C7) else Color(0xAA334155),
                                    AppColors.warmWhite,
                                    modifier = Modifier.align(Alignment.TopStart).padding(4.dp),
                                )
                                SmallTag(
                                    e.tier.label,
                                    if (e.tier == EnemyTier.BOSS) AppColors.rarityColor(7) else if (e.tier == EnemyTier.ELITE) AppColors.rarityColor(5) else AppColors.pillDark,
                                    if (e.tier == EnemyTier.NORMAL) AppColors.warmWhite else AppColors.darkInk,
                                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                                )
                            }
                            Text(e.name, color = AppColors.warmWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("弱点: ${e.weaknessLabel}", color = AppColors.success, fontSize = 10.sp, maxLines = 1)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (e.tier != EnemyTier.NORMAL) {
                                        SmallTag(
                                            e.ccTierTag,
                                            if (e.isFullCcImmune) Color(0xCCDC2626) else if (e.isZeroCcImmune) Color(0xCC16A34A) else Color(0xCCD97706),
                                            AppColors.warmWhite,
                                        )
                                    }
                                    SmallTag(if (claimed) "✓ 已领" else if (e.id in state.save.encounteredEnemyIds) "+30💎" else "待遭遇", if (claimed) Color(0x24FFFFFF) else AppColors.accentBlue, AppColors.warmWhite)
                                }
                            }
                        }
                    }
                }
            }

            2 -> DailyForgePanel(state, vm, Modifier.fillMaxWidth().weight(1f))
            3 -> WeeklyActivityPanel(state, vm, Modifier.fillMaxWidth().weight(1f))
            6 -> RelicTreasurePanel(state, vm, Modifier.fillMaxWidth().weight(1f))
            5 -> FreePacksPanel(packs, { vm.claimFreePacks(it) }, Modifier.fillMaxWidth().weight(1f))
            else -> {
                val tasks = StarportCatalog.defaultTasks(state.save)
                LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tasks, key = { it.id }) { t ->
                        val ready = !t.claimed && t.progress >= t.target
                        TacticalCard(Modifier.fillMaxWidth(), padding = 13.dp) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        SmallTag(t.category, if (t.category == "日常") AppColors.accentBlue else AppColors.rarityColor(4), AppColors.warmWhite)
                                        Text(t.title, color = AppColors.warmWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    }
                                    Text("进度 ${t.progress}/${t.target} ｜ 奖励：${t.rewardLabel}", color = AppColors.hintText, fontSize = 11.5.sp)
                                }
                                Button(
                                    onClick = { vm.claimTask(t) },
                                    enabled = ready,
                                    size = ButtonDefaults.Small,
                                    colors = if (ready) ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk) else ButtonDefaults.buttonColors(),
                                ) { Text(if (t.claimed) "已领取" else if (ready) "领取奖励" else "进行中") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NetworkTab(state: StarportViewModel.UiState, vm: StarportViewModel) {
    if (BuildConfig.OFFLINE_ONLY) {
        OfflineHallOfFameTab(state, vm)
        return
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            FrostedSegmentBar(
                options = listOf("星际救援 (2P 协防)", "全球排行榜"),
                selectedIndex = state.networkSub,
                onSelect = { vm.selectNetworkSub(it) },
            )
            Text(
                "${if (state.onlineConnected) "● 已连接" else "▲ 离线演练"} · ${state.save.serverUrl} · ${state.rttMs} ms",
                color = if (state.onlineConnected) AppColors.success else AppColors.hintText,
                fontSize = 11.5.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (state.matchingActive) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                TacticalCard(Modifier.width(480.dp), padding = 28.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        SmallTag("MATCHING · 难度 ${state.coopDifficulty} 阶", AppColors.keplerAmber, AppColors.amberInk)
                        Text("正在匹配星际救援队友…", style = PicoTheme.typography.headlineSmall, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                        Text("正在同步服务端波次随机种子与 1.48×1.50 m 双防线沙盘坐标", color = AppColors.mutedText, fontSize = 12.5.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { vm.cancelQuickMatch() }, size = ButtonDefaults.Regular) { Text("取消匹配") }
                            Button(
                                onClick = { vm.startBattle(coop = true) },
                                size = ButtonDefaults.Regular,
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                            ) { Text("立即进入双防线") }
                        }
                    }
                }
            }
            return
        }

        if (state.networkSub == 0) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TacticalCard(Modifier.weight(0.48f).fillMaxHeight(), padding = 16.dp) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("星际救援 · 实时 2P 双防线协防", style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                            Text("支持 20Hz 操作同步、10s 非阻塞三选一、断线 6s 自动 AI 代打与 60s 原局重连。", color = AppColors.mutedText, fontSize = 12.sp)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("难度阶数：${state.coopDifficulty} 阶", color = AppColors.amberBright, fontWeight = FontWeight.Bold)
                                Button(onClick = { vm.setCoopDifficulty(state.coopDifficulty - 1) }, size = ButtonDefaults.Min) { Text("-") }
                                Button(onClick = { vm.setCoopDifficulty(state.coopDifficulty + 1) }, size = ButtonDefaults.Min) { Text("+") }
                            }
                            HorizontalDivider()
                            Text("输入 6 位房间码加入好友房间：", color = AppColors.hintText, fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                TextField(
                                    value = state.roomCodeInput,
                                    onValueChange = { vm.setRoomCodeInput(it) },
                                    modifier = Modifier.weight(1f),
                                    isError = state.roomErrorText.isNotEmpty(),
                                    placeholder = { Text("例如 482910") },
                                    supportingText = if (state.roomErrorText.isNotEmpty()) ({ Text(state.roomErrorText, color = AppColors.danger) }) else null,
                                )
                                Button(onClick = { vm.joinCoopRoom() }, size = ButtonDefaults.Small) { Text("加入房间") }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { vm.createCoopRoom() }, size = ButtonDefaults.Regular, modifier = Modifier.weight(1f)) { Text("创建私人房") }
                            Button(
                                onClick = { vm.startQuickMatch() },
                                size = ButtonDefaults.Regular,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                            ) { Text("快速匹配") }
                        }
                    }
                }

                TacticalCard(Modifier.weight(0.52f).fillMaxHeight(), padding = 16.dp) {
                    val room = state.coopRoom
                    if (room == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("尚未加入协防房间", style = PicoTheme.typography.titleMedium, color = AppColors.warmWhite, fontWeight = FontWeight.Bold)
                                Text("可在左侧创建 6 位码房间、输入好友房间码，或快速匹配立即体验双人沙盘。", color = AppColors.hintText, fontSize = 12.sp)
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("房间码：${room.roomCode}", style = PicoTheme.typography.headlineSmall, color = AppColors.amberBright, fontWeight = FontWeight.ExtraBold)
                                SmallTag("难度 ${room.difficulty} 阶", AppColors.accentBlue, AppColors.warmWhite)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color(0x99121B2E)).border(1.5.dp, AppColors.keplerAmber, RoundedCornerShape(14.dp)).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AssetImage(StarportCatalog.commanderSkin(state.save.commanderSkinId).assetPath, null, Modifier.size(84.dp))
                                    Text("P1 · ${room.hostName}", color = AppColors.warmWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text("战力 ${String.format("%,d", room.hostPower)}", color = AppColors.hintText, fontSize = 11.sp)
                                    SmallTag(if (room.hostReady) "✓ 已就绪" else "未就绪", if (room.hostReady) AppColors.success else Color(0x33FFFFFF), if (room.hostReady) AppColors.darkInk else AppColors.warmWhite)
                                }
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color(0x99121B2E)).border(1.5.dp, AppColors.shieldCyan, RoundedCornerShape(14.dp)).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AssetImage(StarportCatalog.commanderSkin("cmd_glacier").assetPath, null, Modifier.size(84.dp))
                                    Text("P2 · ${room.guestName}", color = AppColors.warmWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(if (room.guestPower > 0) "战力 ${String.format("%,d", room.guestPower)}" else "等待加入", color = AppColors.hintText, fontSize = 11.sp)
                                    SmallTag(if (room.guestReady) "✓ 已就绪" else "等待中", if (room.guestReady) AppColors.success else Color(0x33FFFFFF), if (room.guestReady) AppColors.darkInk else AppColors.warmWhite)
                                }
                            }
                            Text(room.statusText, color = AppColors.mutedText, fontSize = 12.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Button(onClick = { vm.requestLeaveRoom() }, size = ButtonDefaults.Small) { Text("退出房间") }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ToggleButton(checked = room.hostReady, onCheckedChange = { vm.toggleRoomReady() }, size = ToggleButtonDefaults.Small) {
                                        Text(if (room.hostReady) "✓ 已准备" else "点击准备")
                                    }
                                    Button(
                                        onClick = { vm.startBattle(coop = true) },
                                        size = ButtonDefaults.Regular,
                                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                                    ) { Text("开始双人协防") }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("campaign" to "主线进度榜", "endless" to "无尽深渊榜", "crisis" to "终末伤害榜", "coop" to "星际救援榜").forEach { (id, lbl) ->
                        ToggleableChip(label = { Text(lbl) }, isToggleOn = state.activeLeaderboardId == id, onClick = { vm.loadLeaderboard(id) })
                    }
                }
                SmallTag(if (state.leaderboardLive) "✓ 实时云端榜单" else "本地缓存快照", if (state.leaderboardLive) AppColors.success.copy(alpha = 0.35f) else Color(0x28FFFFFF), AppColors.warmWhite)
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(state.leaderboardEntries, key = { "${it.rank}_${it.nickname}" }) { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(13.dp))
                            .background(if (entry.isMe) AppColors.cardSelected else Color(0xB80E1422))
                            .border(1.dp, if (entry.isMe) AppColors.keplerAmber else Color(0x20FFFFFF), RoundedCornerShape(13.dp))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            SmallTag("#${entry.rank}", if (entry.rank <= 3) AppColors.rarityColor(7) else Color(0x30FFFFFF), if (entry.rank <= 3) AppColors.amberInk else AppColors.warmWhite)
                            Text(entry.nickname + if (entry.isMe) "（我）" else "", color = AppColors.warmWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Text("战力 ${String.format("%,d", entry.power)}", color = AppColors.hintText, fontSize = 12.sp)
                            Text(entry.scoreLabel, color = AppColors.amberBright, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Pure Offline Single-Player Tab 6:
 * - Sub 0: 150-stage campaign progress and ten-stage reward choices.
 * - Sub 1: Pure Offline AI Wingman Dual-Lane Defense (1.48m wide MR sandtable, ZERO server required!)
 */
@Composable
private fun OfflineHallOfFameTab(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val s = state.save
    val totalStars = StarportCatalog.totalCampaignStars(s)
    val clearedStages = s.stageStars.size
    val unclaimedStages = StarportCatalog.claimableMilestoneStages(s)
    val sideTier = StarportCatalog.sideModeTier(s)

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            FrostedSegmentBar(
                options = listOf("150 关荣誉与自选箱", "AI 战友双防线演练"),
                selectedIndex = state.networkSub,
                onSelect = { vm.selectNetworkSub(it) },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallTag("★ $totalStars / 450 星", AppColors.rarityColor(7), AppColors.amberInk)
                SmallTag("副玩法阶位 T$sideTier/${StarportCatalog.sideModeTierCap}", AppColors.accentBlue, AppColors.warmWhite)
                SmallTag("无尽最高 ${s.endlessBestWave} 波", AppColors.factionVoid, AppColors.warmWhite)
            }
        }

        if (state.networkSub == 0) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                // Campaign progress and lifetime stats.
                TacticalCard(Modifier.weight(0.45f).fillMaxHeight(), padding = 15.dp) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("星港防线 · 150 关单机征程", style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                            Text("累计通关 $clearedStages / 150 关 ｜ 累计击杀 ${String.format("%,d", s.totalKills)} ｜ 出战 ${s.battlesPlayed} 场", color = AppColors.mutedText, fontSize = 11.5.sp)
                        }
                        val acts = listOf(
                            Triple("第一幕 · 启航守备 (1–20)", 1..20, "解锁15技能 · 4机关"),
                            Triple("第二幕 · 异星混编 (21–50)", 21..50, "环境词缀 · 50关双王"),
                            Triple("第三幕 · 极境突围 (51–80)", 51..80, "双词缀 · 红核Lv.31"),
                            Triple("第四幕 · 星港终焉 (81–100)", 81..100, "百关双王"),
                            Triple("第五幕 · 深空追击 (101–125)", 101..125, "增援 · 重组"),
                            Triple("第六幕 · 终局防线 (126–150)", 126..150, "双核决战"),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            acts.forEach { (title, range, hint) ->
                                val actCleared = range.count { (s.stageStars[it] ?: 0) > 0 }
                                val actTotal = range.last - range.first + 1
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(Color(0x88101624))
                                        .border(1.dp, if (actCleared == actTotal) AppColors.success else Color(0x24FFFFFF), RoundedCornerShape(11.dp))
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(title, color = AppColors.warmWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        Text("$actCleared/$actTotal 关", color = if (actCleared == actTotal) AppColors.success else AppColors.amberBright, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                    LinearProgressIndicator(
                                        progress = { actCleared.toFloat() / actTotal.toFloat() },
                                        modifier = Modifier.fillMaxWidth().height(4.dp),
                                        colors = LinearProgressDefaults.linearProgressColors(backgroundColor = Color(0x28FFFFFF), indicatorColor = if (actCleared == actTotal) AppColors.success else AppColors.keplerAmber),
                                    )
                                    Text(hint, color = AppColors.hintText, fontSize = 10.sp)
                                }
                            }
                        }
                        Text("每箱可选 ${RewardRules.TICKETS_PER_PICK} 张先锋宝藏券或 ${RewardRules.GUN_SHARDS_PER_PICK} 片枪械碎片。每箱另送 180 星钻、1 把璀璨钥匙和 2 瓶洗练水。", color = AppColors.hintText, fontSize = 10.5.sp)
                    }
                }

                // Tickets are the default. Shards always require an explicit, visible selection.
                TacticalCard(Modifier.weight(0.55f).fillMaxHeight(), padding = 15.dp) {
                    var filterIndex by rememberSaveable(state.profile, s.userId) { mutableIntStateOf(0) }
                    val tickets = filterIndex != 1
                    val pages = remember { RewardRules.milestoneTargets.chunked(6).ifEmpty { listOf(emptyList()) } }
                    var requestedPage by rememberSaveable(state.profile, s.userId, filterIndex) { mutableIntStateOf(0) }
                    val page = requestedPage.coerceIn(0, pages.lastIndex)
                    // Never carry a choice to another account, category, or hidden page.
                    var requestedId by rememberSaveable(state.profile, s.userId, filterIndex, page) { mutableStateOf("") }
                    val target = pages[page].firstOrNull { it.id == requestedId }
                    val selectedId = if (tickets) RewardRules.TICKET_ID else target?.id.orEmpty()
                    val readyMilestones = unclaimedStages.size
                    val boxSize = if (tickets) RewardRules.TICKETS_PER_PICK else target?.unit ?: 0
                    val openCount = if (selectedId.isEmpty()) 0 else minOf(readyMilestones, RewardRules.milestoneBoxLimit(s, selectedId))
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("每 10 关 · 里程碑自选箱", style = PicoTheme.typography.titleMedium, color = AppColors.amberBright, fontWeight = FontWeight.ExtraBold)
                            Button(
                                onClick = { vm.claimMilestoneChests(selectedId) },
                                enabled = openCount > 0,
                                size = ButtonDefaults.Small,
                                colors = if (openCount > 0) ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk) else ButtonDefaults.buttonColors(),
                            ) {
                                Text(
                                    when {
                                        readyMilestones == 0 -> "暂无可开箱"
                                        tickets && openCount == 0 -> "宝藏券库存已满"
                                        openCount == 0 -> "待选目标 · $readyMilestones 箱"
                                        tickets && openCount == readyMilestones -> "全领 $openCount 箱 · ${openCount * boxSize} 张宝藏券"
                                        tickets -> "领取 $openCount 箱 · ${openCount * boxSize} 张宝藏券"
                                        else -> "领取 $openCount 箱 · ${openCount * boxSize} 片"
                                    },
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("先锋宝藏券", "枪械碎片").forEachIndexed { index, title ->
                                FrostedPillChip(title, selected = tickets == (index == 0), onClick = { filterIndex = index })
                            }
                        }
                        if (tickets) {
                            Row(
                                Modifier.fillMaxWidth().height(60.dp)
                                    .background(AppColors.shieldCyan.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("每箱 $boxSize 张先锋宝藏券", fontSize = 15.sp, color = AppColors.shieldCyan, fontWeight = FontWeight.Bold)
                                Text("现有 ${s.treasureTickets} 张  ·  待领 $readyMilestones 箱", fontSize = 13.sp, color = AppColors.warmWhite)
                            }
                            Text("点关卡单领，或点右上方批量领取。可在「补给 · 先锋宝藏」中使用。", color = AppColors.amberBright, fontSize = 11.sp)
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button(onClick = { requestedPage = (page - 1).coerceAtLeast(0) }, enabled = page > 0, size = ButtonDefaults.Min) { Text("‹") }
                                pages[page].forEach { c ->
                                    val sel = selectedId == c.id
                                    val needed = RewardRules.milestoneBoxLimit(s, c.id) > 0
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (sel) AppColors.cardSelected else Color(0x88101624))
                                            .border(1.4.dp, if (sel) AppColors.keplerAmber else Color(0x26FFFFFF), RoundedCornerShape(10.dp))
                                            .spatialClickable(enabled = needed) { requestedId = c.id }
                                            .padding(vertical = 6.dp, horizontal = 4.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            AssetImage(c.assetPath, c.name, Modifier.size(30.dp))
                                            val label = when {
                                                needed -> c.name.substringBefore("·").take(6)
                                                StarportCatalog.cosmeticStar(s, c.id) >= 5 -> "已满星"
                                                else -> "碎片已足"
                                            }
                                            Text(label, color = if (needed) AppColors.warmWhite else AppColors.hintText, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        }
                                    }
                                }
                                repeat(6 - pages[page].size) { Spacer(Modifier.weight(1f)) }
                                Button(onClick = { requestedPage = (page + 1).coerceAtMost(pages.lastIndex) }, enabled = page < pages.lastIndex, size = ButtonDefaults.Min) { Text("›") }
                            }
                            val tip = when {
                                target == null -> "先选择碎片，再点关卡单领或批量领取"
                                RewardRules.milestoneBoxLimit(s, target.id) == 0 -> "${target.name} 已集齐，请改选奖励"
                                else -> "已选 ${target.name} · 每箱 $boxSize 片 · ${RewardRules.shardProgress(s, target.id, 0)}" +
                                    if (openCount < readyMilestones) " · 多余箱子保留" else ""
                            }
                            Text("第 ${page + 1}/${pages.size} 页 · $tip", color = AppColors.amberBright, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(5),
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            items(StarportCatalog.milestoneStages, key = { it }) { ms ->
                                val claimed = ms in s.claimedMilestoneChests
                                val ready = ms in unclaimedStages
                                Column(
                                    modifier = Modifier
                                        .height(78.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            when {
                                                claimed -> Color(0x44162033)
                                                ready -> Color(0x55FACC15)
                                                else -> Color(0x880E1422)
                                            }
                                        )
                                        .border(1.4.dp, if (ready) Color(0xFFFACC15) else Color(0x28FFFFFF), RoundedCornerShape(12.dp))
                                        .spatialClickable(enabled = ready && openCount > 0) { vm.claimMilestoneChests(selectedId, ms) }
                                        .padding(6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("第 $ms 关", color = if (ready) Color.White else AppColors.warmWhite, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(when {
                                        claimed -> "✓ 已领"
                                        !ready -> "🔒 未达"
                                        tickets && openCount == 0 -> "库存已满"
                                        openCount == 0 -> "待选择"
                                        else -> "★ 可开启"
                                    }, color = if (ready) Color(0xFFFDE047) else AppColors.hintText, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    Text(when {
                                        claimed -> ""
                                        tickets -> "宝藏券 × $boxSize"
                                        boxSize > 0 -> "碎片 × $boxSize"
                                        else -> "自选碎片"
                                    }, color = AppColors.amberBright, fontSize = 9.5.sp)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Sub 1: Pure Offline AI Wingman Dual-Lane Sandbox (1.48m wide MR board, ZERO network!)
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TacticalCard(Modifier.weight(0.48f).fillMaxHeight(), padding = 16.dp) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SmallTag("🤖 纯离线单机特色玩法", AppColors.shieldCyan, AppColors.darkInk)
                            Text("AI 战友 · 1.48m 双防线沙盘演练", style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                            Text("无需服务器、无需联网！右侧防线由本地 AI 冰霜先锋协同防守并自动升级技能，你可以独自体验完整双倍宽屏 MR 战盘与 1.45× 超大怪潮！", color = AppColors.mutedText, fontSize = 12.sp)
                            HorizontalDivider()
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("演练难度：${state.coopDifficulty} 阶（对应约第 ${(state.coopDifficulty * 3).coerceIn(1, 100)} 关）", color = AppColors.amberBright, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Button(onClick = { vm.setCoopDifficulty(state.coopDifficulty - 1) }, size = ButtonDefaults.Min) { Text("-") }
                                Button(onClick = { vm.setCoopDifficulty(state.coopDifficulty + 1) }, size = ButtonDefaults.Min) { Text("+") }
                            }
                        }
                        Button(
                            onClick = { vm.startAiWingmanBattle() },
                            modifier = Modifier.fillMaxWidth(),
                            size = ButtonDefaults.Regular,
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                        ) { Text("立即开启离线 AI 双防线 (免费)") }
                    }
                }
                TacticalCard(Modifier.weight(0.52f).fillMaxHeight(), padding = 16.dp) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                        Text("双防线出战编队预览", style = PicoTheme.typography.titleMedium, color = AppColors.warmWhite, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color(0x99121B2E)).border(1.5.dp, AppColors.keplerAmber, RoundedCornerShape(14.dp)).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                AssetImage(StarportCatalog.commanderSkin(s.commanderSkinId).assetPath, null, Modifier.size(96.dp))
                                Text("左路 · ${s.nickname}", color = AppColors.warmWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                Text("战力 ${String.format("%,d", state.power)}", color = AppColors.amberBright, fontSize = 11.5.sp)
                                SmallTag("玩家主控防线", AppColors.keplerAmber, AppColors.amberInk)
                            }
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color(0x99121B2E)).border(1.5.dp, AppColors.shieldCyan, RoundedCornerShape(14.dp)).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                AssetImage(StarportCatalog.commanderSkin("cmd_glacier").assetPath, null, Modifier.size(96.dp))
                                Text("右路 · AI 极霜搭档", color = AppColors.warmWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                Text("自动集火 · 协助冻结", color = AppColors.shieldCyan, fontSize = 11.5.sp)
                                SmallTag("✓ 离线实时托管", AppColors.success, AppColors.darkInk)
                            }
                        }
                        Text("通关同样掉落星币、图纸、手册、技能碎片与实装宝石，支持全套战术信号联动！", color = AppColors.hintText, fontSize = 11.5.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun MercChoiceCard(
    state: StarportViewModel.UiState,
    vm: StarportViewModel,
    modifier: Modifier,
    onBack: () -> Unit,
) {
    val save = state.save
    TacticalCard(modifier.fillMaxHeight(), padding = 13.dp) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("佣兵自选 · ${save.mercChoiceShards} 片", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.warmWhite)
                Button(onClick = onBack, size = ButtonDefaults.Small) { Text("返回宝箱", fontSize = 12.sp) }
            }
            Text("幻形每 20 抽赠 5 片 · 当前 ${save.skinDrawProgress}/20", color = AppColors.amberBright, fontSize = 12.sp)
            Text("选中佣兵即兑换，单次最多 5 片，剩余可保留。", color = AppColors.mutedText, fontSize = 11.sp)
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                items(CollectionLoot.mercenaries, key = { it.id }) { item ->
                    val missing = CollectionLoot.missing(save, item)
                    val count = minOf(missing, save.mercChoiceShards, CollectionLoot.MERC_AMOUNT)
                    Row(
                        Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (count > 0) AppColors.cardSelected else AppColors.cardDarkAlt)
                            .then(if (count > 0) Modifier.spatialClickable { vm.redeemMercShards(item.id) } else Modifier)
                            .padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        AssetImage(item.assetPath, item.name, Modifier.size(30.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.name.substringAfterLast("·"), color = AppColors.warmWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(RewardRules.shardProgress(save, item.id, 0), color = AppColors.mutedText, fontSize = 10.sp, maxLines = 1)
                            Text(when {
                                missing == 0 -> "已备齐"
                                count == 0 -> "暂无自选片"
                                else -> "兑换 +$count 片"
                            }, color = if (count > 0) AppColors.amberBright else AppColors.hintText, fontSize = 10.5.sp, maxLines = 1)
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("幻形分布 · 洗练水45% 锻造石30% 基建材料10%", color = AppColors.shieldCyan, fontSize = 10.5.sp)
                Text("枪械碎片10%  佣兵碎片5%", color = AppColors.shieldCyan, fontSize = 10.5.sp)
                Text("包色决定数量 · 绿蓝4  紫6  黄10  红15  至尊20", color = AppColors.mutedText, fontSize = 10.5.sp)
                Text("同类碎片备齐后，剩余每片转 1 瓶洗练水。", color = AppColors.mutedText, fontSize = 10.5.sp)
            }
        }
    }
}
