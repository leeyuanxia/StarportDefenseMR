package com.starport.defense.mr.ui.console

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.*
import com.starport.defense.mr.BuildConfig
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.SkillFragmentDrops
import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.SortieRoute
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.CampaignHp
import com.starport.defense.mr.domain.engine.FogMazeRules
import com.starport.defense.mr.domain.engine.RewardRules
import com.starport.defense.mr.domain.engine.GlobalRescue
import com.starport.defense.mr.domain.engine.GearForging
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.PlayerSaveState
import com.starport.defense.mr.domain.model.EnemyTier
import com.starport.defense.mr.domain.model.SortieMode
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.components.AssetImage
import com.starport.defense.mr.ui.components.FrostedSegmentBar
import com.starport.defense.mr.ui.components.PedestalShowcase
import com.starport.defense.mr.ui.components.SmallTag
import com.starport.defense.mr.ui.components.TacticalCard
import com.starport.defense.mr.ui.components.spatialClickable
import com.starport.defense.mr.ui.theme.AppColors
import kotlinx.coroutines.delay

@Composable
internal fun rememberPatrol(save: PlayerSaveState, detail: Boolean = false): RewardRules.Patrol =
    produceState(
        initialValue = RewardRules.patrol(save, System.currentTimeMillis() / 1000L),
        key1 = save.patrolStartEpochSec,
        key2 = save.patrolClaimedCycleSec,
        key3 = detail,
    ) {
        while (true) {
            val now = System.currentTimeMillis()
            val current = RewardRules.patrol(save, now / 1000L)
            value = current
            if (current.elapsedSec == RewardRules.PATROL_CAP_SEC) break
            val interval = if (detail) 1 else 60 - current.elapsedSec % 60
            delay(interval * 1000L - now % 1000L)
        }
    }.value

@Composable
fun SortieTab(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val patrol = rememberPatrol(state.save)
    val pH = patrol.elapsedSec / 3600
    val pM = patrol.elapsedSec / 60 % 60
    val modes = listOf(SortieMode.CAMPAIGN, SortieMode.RESCUE, SortieMode.FOG_MAZE, SortieMode.TRIAL, SortieMode.ENDLESS)

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Sleek compact frosted segment pill bar + right pitch-dark patrol pill matching `01-sortie-campaign.png`!
        Row(
            Modifier.fillMaxWidth().height(40.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FrostedSegmentBar(
                options = modes.map { it.label },
                selectedIndex = modes.indexOf(state.sortieMode).coerceAtLeast(0),
                onSelect = { vm.selectSortieMode(modes[it]) },
            )
            val d = state.save.dailyForge
            val ready = DailyForge.readyCount(state.save)
            if (state.sortieMode.supportsPractice) {
                val route = SortieRoute.select(state.save, state.sortieMode, state.practice)
                Button(onClick = { vm.choosePractice(!state.practice) }, size = ButtonDefaults.Small,
                    colors = if (state.practice) ButtonDefaults.buttonColors(containerColor = AppColors.shieldCyan, contentColor = AppColors.darkInk) else ButtonDefaults.buttonColors()) {
                    Text(if (state.practice) "练习 T${route.tier} · 切回正常" else "正常 T${route.tier} · 切到练习", fontSize = 11.5.sp, maxLines = 1)
                }
            }
            Button(onClick = { vm.openDaily() }, size = ButtonDefaults.Small,
                colors = if (ready > 0) ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk) else ButtonDefaults.buttonColors()) {
                Text("每日活跃 ${d.activity}/100" + if (ready > 0) " · $ready 待领" else "  ›", fontSize = 12.sp, maxLines = 1)
            }
            val patrolReady = patrol.ready
            Box(contentAlignment = Alignment.TopEnd) {
                Box(
                    modifier = Modifier
                        .height(38.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (patrolReady) Color(0xCC241C0F) else AppColors.pillDark)
                        .border(
                            1.1.dp,
                            if (patrolReady) AppColors.keplerAmber.copy(alpha = 0.72f) else Color(0x3CFFFFFF),
                            RoundedCornerShape(999.dp),
                        )
                        .spatialClickable { vm.openModal(StarportViewModel.ModalKind.PATROL) }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "📡 基地巡逻 · ${String.format("%02d:%02d", pH, pM)}",
                        color = if (patrolReady) AppColors.amberBright else AppColors.warmWhite,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (patrolReady) {
                    Box(
                        modifier = Modifier
                            .offset(x = (-1).dp, y = (-2).dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(AppColors.keplerAmber),
                    )
                }
            }
        }

        // Main split area (right stage card NEVER scrolls — fits 100% completely in one view!)
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            when (state.sortieMode) {
                SortieMode.CAMPAIGN, SortieMode.ELITE -> CampaignSplit(state, vm)
                SortieMode.RESCUE -> RescueSplit(state, vm)
                SortieMode.FOG_MAZE -> FogMazeSplit(state, vm)
                SortieMode.TRIAL -> TrialSplit(state, vm)
                SortieMode.ENDLESS -> EndlessSplit(state, vm)
            }
        }
    }
}

@Composable
private fun RowScope.CampaignSplit(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val selectedId = state.save.selectedStageId
    val st = StarportCatalog.stageMap[selectedId] ?: StarportCatalog.stages.first()
    val stStars = state.save.stageStars[st.id] ?: 0
    val checkpoint = GlobalRescue.difficultyOf(st.id)
    val activeMutators = st.visibleMutators(state.sortieMode)
    val elite = state.sortieMode == SortieMode.ELITE
    val eliteCleared = st.id in state.save.eliteClearedStages
    val bossSpec = StarportCatalog.enemyMap[st.previewId]

    // Left: Chapter Star Milestone Chest bar (5★/10★/15★) + scrollable stage list (1..150)
    val chapterIdx = ((selectedId - 1) / 5) + 1
    val chapStars = StarportCatalog.chapterStars(state.save, chapterIdx)
    val allReadyChapChests = StarportCatalog.claimableChapterChests(state.save).size
    Column(Modifier.weight(0.42f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xCC111829))
                .border(1.dp, AppColors.keplerAmber.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    "第 $chapterIdx 章 · ★$chapStars/15",
                    color = AppColors.amberBright,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val nextChest = StarportCatalog.chapterStarChests.firstOrNull {
                    "ch${chapterIdx}_${it.threshold}" !in state.save.claimedChapterChests
                }
                val chestPieces = nextChest?.let { SkillFragmentDrops.chapterCount(state.save, chapterIdx, it) } ?: 0
                Text(
                    if (nextChest != null && chestPieces > 0) "${nextChest.threshold}★箱 · 技能碎片×$chestPieces" else "满15★必掉传说黄宝石",
                    color = AppColors.hintText,
                    fontSize = 9.8.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                StarportCatalog.chapterStarChests.forEach { chest ->
                    val key = "ch${chapterIdx}_${chest.threshold}"
                    val claimed = key in state.save.claimedChapterChests
                    val ready = !claimed && chapStars >= chest.threshold
                    val bg = when {
                        claimed -> Color(0x28FFFFFF)
                        ready -> if (chest.threshold >= 15) Color(0xFFFACC15) else AppColors.keplerAmber
                        else -> Color(0x551E293B)
                    }
                    Box(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(bg)
                            .border(1.dp, if (ready) Color.White else Color(0x30FFFFFF), RoundedCornerShape(9.dp))
                            .spatialClickable(enabled = !claimed) { vm.claimChapterChest(chapterIdx, chest.threshold) }
                            .padding(horizontal = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (claimed) "✓${chest.threshold}★" else "${chest.threshold}★箱",
                            color = if (ready) AppColors.amberInk else AppColors.warmWhite.copy(alpha = if (claimed) 0.55f else 0.9f),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                if (allReadyChapChests > 0) {
                    Box(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color(0xFF22C55E))
                            .border(1.dp, Color.White, RoundedCornerShape(9.dp))
                            .spatialClickable { vm.claimAllChapterChests() }
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "一键领($allReadyChapChests)",
                            color = AppColors.darkInk,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)),
            contentPadding = PaddingValues(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(StarportCatalog.stages, key = { it.id }) { item ->
                val unlocked = StarportCatalog.isStageUnlocked(state.save, item.id)
                val sel = unlocked && item.id == selectedId
                val stars = state.save.stageStars[item.id] ?: 0
                val lockFilter = if (!unlocked) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(15.dp))
                        .background(
                            when {
                                sel -> AppColors.cardSelected
                                unlocked -> Color(0xB00E1422)
                                else -> Color(0x6E090D16)
                            },
                        )
                        .border(
                            1.5.dp,
                            when {
                                sel -> AppColors.keplerAmber
                                unlocked -> Color(0x22FFFFFF)
                                else -> Color(0x14FFFFFF)
                            },
                            RoundedCornerShape(15.dp),
                        )
                        .spatialClickable { vm.selectStage(item.id) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AssetImage(
                        "art/enemies/${item.previewId}.png",
                        item.name,
                        Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x66080C16)).padding(2.dp),
                        colorFilter = lockFilter,
                        alpha = if (unlocked) 1f else 0.42f,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.name,
                            color = if (unlocked) AppColors.warmWhite else AppColors.hintText.copy(alpha = 0.62f),
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (unlocked) "${item.biome.displayName.substringBefore(" · ")} · ${item.waves}波 · 推荐 ${String.format("%,d", item.recommendedPower)}"
                            else "🔒 通关第 ${item.id - 1} 关后解锁 · ${item.waves}波",
                            color = if (unlocked) AppColors.hintText else AppColors.hintText.copy(alpha = 0.55f),
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                    if (GlobalRescue.difficultyOf(item.id) != null && unlocked) {
                        val done = item.id in state.save.eliteClearedStages
                        Text(if (done) "精英 ✓" else "精英", fontSize = 11.sp,
                            color = when { done -> AppColors.success; stars > 0 -> AppColors.amberBright; else -> AppColors.hintText })
                    }
                    Text(
                        text = when {
                            !unlocked -> "🔒 锁定"
                            stars > 0 -> "★".repeat(stars) + "☆".repeat(3 - stars)
                            else -> "可挑战"
                        },
                        color = when {
                            !unlocked -> Color(0xFF7B8599)
                            stars > 0 -> AppColors.rarityColor(7)
                            else -> AppColors.keplerAmber
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }

    // Right: NO-SCROLL complete stage card calibrated 1:1 to `01-sortie-campaign.png`!
    TacticalCard(
        modifier = Modifier.weight(0.58f).fillMaxHeight(),
        padding = 12.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // 1. Full-bleed 3D biome banner + large floating Boss portrait (112dp -> 100% unclipped with ZERO scroll!)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF101624))
                    .border(1.dp, Color(0x30FFFFFF), RoundedCornerShape(16.dp)),
            ) {
                AssetImage(
                    st.biome.mapAsset,
                    st.biome.displayName,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0x22080C16), Color(0xE60B0F18)))),
                )
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            SmallTag(
                                when {
                                    elite -> if (eliteCleared) "精英已通关" else "精英待挑战"
                                    stStars > 0 -> "${"★".repeat(stStars)} 已通关"
                                    else -> "首通额外 +${RewardRules.firstClearDiamonds(st.id)} 钻"
                                },
                                if (if (elite) eliteCleared else stStars == 3) AppColors.success else AppColors.keplerAmber,
                                AppColors.darkInk,
                            )
                            Text(if (elite) "共 ${RewardRules.ELITE_WAVES} 波 · 双首领 · 敌方生命 ×1.32" else "共 ${st.waves} 波 · 推荐 ${String.format("%,d", st.recommendedPower)}", color = AppColors.warmWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(st.name, fontSize = 20.sp, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (st.counterHint.isNotBlank()) "💡 ${st.counterHint}" else "重点目标  ${bossSpec?.name ?: st.previewId}",
                            color = AppColors.amberBright,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (st.id in 146..150 && !elite) {
                            Text(
                                "单人主线 30 分钟后开始围攻，每秒承受防线最大生命 1% 的伤害，可减免",
                                fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFAB91),
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    AssetImage("art/enemies/${st.previewId}.png", bossSpec?.name, Modifier.size(90.dp))
                }
            }

            if (checkpoint != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    FrostedSegmentBar(
                        options = listOf("普通", if (stStars > 0) "精英" else "精英 · 未解锁"),
                        selectedIndex = if (elite) 1 else 0,
                        onSelect = { vm.selectSortieMode(if (it == 1) SortieMode.ELITE else SortieMode.CAMPAIGN) },
                        modifier = Modifier.height(36.dp),
                    )
                    Text(when {
                        stStars <= 0 -> "先通过本关普通难度，即可挑战精英"
                        eliteCleared -> "已解锁环球救援 · 难度 $checkpoint"
                        else -> "通过本关精英难度，解锁环球救援 · 难度 $checkpoint"
                    }, color = if (eliteCleared) AppColors.success else AppColors.amberBright, fontSize = 12.sp)
                }
            }

            // 2. Stage Mutators + Weakness + Quick Gem Preset 1/2/3 switcher right before battle!
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (activeMutators.isNotEmpty()) {
                        activeMutators.forEach { m ->
                            SmallTag(m.shortTag, AppColors.danger, AppColors.warmWhite)
                        }
                    } else {
                        st.factions.take(2).forEach { f -> SmallTag(f.displayName, f.color, if (f.name == "SILICA" || f.name == "VOID") AppColors.warmWhite else AppColors.darkInk) }
                    }
                    SmallTag("弱：${st.weakSummary}", Color(0x4534D399), Color(0xFFD1FAE5))
                    if (st.immuneSummary != "无" && activeMutators.isEmpty()) {
                        SmallTag("⊘ ${st.immuneSummary}", AppColors.danger, AppColors.warmWhite)
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x660B101C))
                        .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(10.dp))
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf("1·通用", "2·百爆", "3·极寒").forEachIndexed { idx, lbl ->
                        val active = state.save.activePreset == idx
                        Box(
                            modifier = Modifier
                                .height(25.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (active) AppColors.keplerAmber else Color.Transparent)
                                .spatialClickable { vm.selectPreset(idx) }
                                .padding(horizontal = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(lbl, color = if (active) AppColors.amberInk else AppColors.warmWhite.copy(alpha = 0.85f), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }

            // The preview lists actual enemy types for the selected stage.
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val hint = remember(st.id, elite) {
                    if (elite) "点击查看档案" else {
                        val hpBand = CampaignHp.forStage(st.id)
                        fun value(hp: Float) = when {
                            hp >= 1e9f -> "%.1f".format(java.util.Locale.ROOT, hp / 1e9f).removeSuffix(".0") + "B"
                            hp >= 1e6f -> "%.1f".format(java.util.Locale.ROOT, hp / 1e6f).removeSuffix(".0") + "M"
                            else -> "%,d".format(java.util.Locale.ROOT, hp.toInt())
                        }
                        "小怪首末波  ${value(hpBand.normal)} → ${value(hpBand.spawnHp(EnemyTier.NORMAL, 20))} · 护盾另计"
                    }
                }
                Text("普通 ${st.minions.size} 种 · 精英 ${st.eliteIds.size} 种 · 首领 ${st.bossIds.size} 种   |   $hint", color = AppColors.hintText, fontSize = 11.sp, maxLines = 1)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    st.fullLineup.forEach { eid ->
                        val em = StarportCatalog.enemyMap[eid] ?: return@forEach
                        val fc = em.faction.color
                        val tierColor = when (em.tier) {
                            EnemyTier.BOSS -> AppColors.rarityColor(7)
                            EnemyTier.ELITE -> AppColors.rarityColor(5)
                            EnemyTier.NORMAL -> fc.copy(alpha = 0.65f)
                        }
                        val imgSize = if (st.fullLineup.size > 6) 35.dp else when (em.tier) {
                            EnemyTier.BOSS -> 52.dp
                            EnemyTier.ELITE -> 46.dp
                            EnemyTier.NORMAL -> 42.dp
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(88.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(Brush.verticalGradient(listOf(fc.copy(alpha = 0.22f), Color(0xDE0B0F17))))
                                .border(if (em.tier == EnemyTier.NORMAL) 1.2.dp else 1.8.dp, tierColor, RoundedCornerShape(13.dp))
                                .spatialClickable { vm.openMonsterDossier(eid) }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                        ) {
                            if (em.tier != EnemyTier.NORMAL) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(tierColor)
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                ) {
                                    Text(em.tier.label, color = AppColors.darkInk, fontSize = 8.5.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
                                }
                            }
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Spacer(Modifier.height(2.dp))
                                AssetImage(em.assetPath, em.name, Modifier.size(imgSize))
                                Text(
                                    em.name.substringBefore("·"),
                                    color = AppColors.warmWhite,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // 4. Single-row bottom footer (ZERO scroll, 100% unclipped, generous 48dp spatial hit targets!)
            Row(
                Modifier.fillMaxWidth().height(48.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val tier = SortieRoute.select(state.save, state.sortieMode, state.practice).tier
                    val manuals = RewardRules.victoryManuals(tier)
                    val pieces = RewardRules.skillFragmentCount(state.save, manuals, tier)
                    Text(
                        if (elite) "通关星币 +${3600 + st.id * 950} · 宝石×3 · 洗练水×${3 + RewardRules.eliteBonusPotions(tier)}"
                        else "通关星币 +${RewardRules.campaignVictoryGold(st.id)} · 图纸×${RewardRules.campaignVictoryBlueprints(tier)} · 宝石×2",
                        color = AppColors.warmWhite, fontSize = 12.sp, maxLines = 1,
                    )
                    val loot = if (pieces > 0) " · 技能碎片×$pieces" else ""
                    val stones = if (elite) 0 else RewardRules.campaignForgeStones(st.id, st.id !in state.save.claimedFirstClearStages)
                    val smith = if (stones > 0) " · 锻造石×$stones" else ""
                    Text("手册×$manuals$loot$smith", color = AppColors.amberBright, fontSize = 11.5.sp, maxLines = 1)
                }
                Button(
                    onClick = { vm.startBattle(coop = false) },
                    size = ButtonDefaults.Regular,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.keplerAmber,
                        contentColor = AppColors.amberInk,
                    ),
                ) {
                    Text(
                        if (elite) "挑战第 ${st.id} 关精英" else if (BuildConfig.OFFLINE_ONLY) "开始防守" else "开始防守 (5 ⚡)",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.RescueSplit(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val save = state.save
    val d = state.rescueDifficulty
    val checkpoint = GlobalRescue.checkpoint(d)
    val stage = StarportCatalog.stageMap.getValue(checkpoint)
    val unlocked = GlobalRescue.unlocked(save, d)
    val eliteReady = GlobalRescue.canChallengeElite(save, checkpoint)
    val canGo = StarportCatalog.isStageUnlocked(save, checkpoint)
    val fragments = GlobalRescue.fragmentCount(save, d)
    TacticalCard(Modifier.weight(0.45f).fillMaxHeight(), padding = 14.dp) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("救援难度", color = AppColors.warmWhite, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("已完成 ${save.rescueCleared.size} / ${GlobalRescue.difficulties.count()}", color = AppColors.shieldCyan, fontSize = 13.sp)
            }
            GlobalRescue.difficulties.chunked(2).forEach { pair ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { index ->
                        val id = GlobalRescue.checkpoint(index)
                        val open = GlobalRescue.unlocked(save, index)
                        val cleared = open && index in save.rescueCleared
                        val shape = RoundedCornerShape(12.dp)
                        Row(
                            Modifier.weight(1f).fillMaxHeight().clip(shape)
                                .background(if (d == index) AppColors.cardSelected else Color(0xFF121D30))
                                .border(1.5.dp, if (d == index) AppColors.keplerAmber else Color(0x23FFFFFF), shape)
                                .spatialClickable { vm.selectRescueDifficulty(index) }.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("难度 $index", color = if (open) AppColors.warmWhite else AppColors.mutedText,
                                    fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text("第 $id 关精英", color = AppColors.hintText, fontSize = 11.sp)
                            }
                            Text(when { cleared -> "已完成"; open -> "可救援"; else -> "未解锁" },
                                color = when { cleared -> AppColors.success; open -> AppColors.amberBright; else -> AppColors.hintText },
                                fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
    TacticalCard(Modifier.weight(0.55f).fillMaxHeight(), padding = 15.dp) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(16.dp))) {
                AssetImage(stage.biome.mapAsset, stage.biome.displayName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xF2081627), Color(0x52081627)))))
                Column(Modifier.align(Alignment.CenterStart).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    SmallTag("难度 $d    ·    ${GlobalRescue.WAVES} 波", AppColors.shieldCyan, AppColors.darkInk)
                    Text("环球救援  ·  ${stage.biome.displayName}", color = AppColors.warmWhite,
                        fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    Text("精英 01:00    首领 02:00", color = AppColors.mutedText, fontSize = 12.sp)
                }
                AssetImage("art/enemies/${stage.previewId}.png", StarportCatalog.enemyMap[stage.previewId]?.name,
                    Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(100.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                val finalTierHint = d == GlobalRescue.difficulties.last &&
                    GlobalRescue.tierForDifficulty(state.save, d) < GearForging.MAX_TIER
                Text(if (finalTierHint) "每次通关奖励 · 主线 150 关通关后可获 17 阶" else "每次通关奖励", fontWeight = FontWeight.Bold, color = AppColors.warmWhite, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallTag("${GlobalRescue.tierForDifficulty(state.save, d)}阶随机装备 ×1", AppColors.keplerAmber, AppColors.darkInk)
                    SmallTag("锻造石 ×${GlobalRescue.stoneCount(d)}", AppColors.shieldCyan, AppColors.darkInk)
                    SmallTag("宝石 ×${GlobalRescue.GEM_COUNT}", Color(0xFF345378), AppColors.warmWhite)
                }
                Text("每颗独立抽取，普通 60% · 精良 30% · 卓越 9.9% · 黄色传说 0.1%",
                    color = AppColors.mutedText, fontSize = 12.sp)
                Text(if (fragments > 0) "随机技能碎片 ×$fragments，限已解锁且未满级的技能" else "暂无可升级的已解锁技能，本次不产出碎片",
                    color = AppColors.mutedText, fontSize = 12.sp)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(when {
                    unlocked -> "可重复救援，失败或撤退没有救援奖励"
                    !canGo -> "通关主线第 $checkpoint 关普通和精英难度后解锁"
                    eliteReady -> "通过第 $checkpoint 关精英难度后解锁"
                    else -> "先通过第 $checkpoint 关普通难度，再挑战精英"
                }, Modifier.weight(1f), color = AppColors.amberBright, fontSize = 12.sp)
                Button(
                    onClick = {
                        if (unlocked) vm.startBattle(false, SortieMode.RESCUE) else vm.openRescueCheckpoint(d)
                    },
                    enabled = unlocked || canGo,
                    size = ButtonDefaults.Regular,
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                ) {
                    Text(when {
                        unlocked -> "开始救援 · 难度 $d"
                        !canGo -> "主线未开放"
                        eliteReady -> "前往第 $checkpoint 关精英"
                        else -> "前往第 $checkpoint 关"
                    }, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun RowScope.FogMazeSplit(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val active = StarportCatalog.fogMazeNodes.firstOrNull { it.id == state.selectedMazeNodeId } ?: StarportCatalog.fogMazeNodes[1]
    val cleared = state.save.mazeClearedNodes
    val activeDone = active.id in cleared && active.kind != "start"
    val blocked = FogMazeRules.blockReason(state.save, active.id)
    val nodeDetail = when (active.kind) {
        "boss" -> "共 ${RewardRules.MAZE_WAVES} 波，通关获得 ${RewardRules.MAZE_COINS} 迷宫币和 ${2 + RewardRules.mazeBossBonusPotions(SortieRoute.select(state.save, state.sortieMode, state.practice).tier)} 瓶洗练水。"
        "elite" -> "共 ${RewardRules.MAZE_WAVES} 波，通关获得 ${RewardRules.MAZE_COINS} 迷宫币和 2 颗宝石。"
        "shop" -> {
            val tier = FogMazeRules.shopTier(state.save, state.practice)
            val yellow = FogMazeRules.yellowPercent(tier)
            "通关本轮精英后，消耗 ${RewardRules.MAZE_SHOP_PRICE} 迷宫币兑换 1 颗宝石。T$tier 商店 · 紫色 ${100 - yellow}% · 黄色 $yellow%。商店最高档位由本轮精英决定。"
        }
        "relic" -> "本轮迷雾战斗的全局攻击提升 18%。"
        else -> active.desc
    }
    TacticalCard(Modifier.weight(0.54f).fillMaxHeight(), padding = 18.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("雾境迷宫 · 4 层 Roguelike 星区", style = PicoTheme.typography.titleSmall, color = AppColors.amberBright, fontWeight = FontWeight.Bold)
            Button(onClick = { vm.resetFogMaze() }, size = ButtonDefaults.Min) { Text("重置星图") }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            for (layer in 0..3) {
                val nodes = StarportCatalog.fogMazeNodes.filter { it.layer == layer }
                Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
                    nodes.forEach { node ->
                        val sel = node.id == active.id
                        val done = node.id in cleared
                        val locked = !done && node.kind != "start" && FogMazeRules.blockReason(state.save, node.id) != null
                        if (node.kind == "boss") {
                            AssetImage("art/enemies/vd_boss_lord.png", null, Modifier.size(64.dp))
                        }
                        Button(
                            onClick = { vm.selectMazeNode(node.id) },
                            enabled = node.kind != "start",
                            size = ButtonDefaults.Small,
                            colors = when {
                                done && node.kind != "start" -> ButtonDefaults.buttonColors(containerColor = AppColors.success.copy(alpha = 0.72f), contentColor = AppColors.darkInk)
                                locked && !sel -> ButtonDefaults.buttonColors(containerColor = AppColors.segTrackBg, contentColor = AppColors.mutedText)
                                sel || node.kind == "boss" -> ButtonDefaults.buttonColors(
                                    containerColor = if (node.kind == "boss") AppColors.factionVoid else AppColors.keplerAmber,
                                    contentColor = if (node.kind == "boss") AppColors.warmWhite else AppColors.amberInk,
                                )
                                else -> ButtonDefaults.buttonColors()
                            },
                        ) { Text(when {
                            done && node.kind != "start" -> "✓ ${node.label}"
                            locked -> "锁定 · ${node.label}"
                            else -> node.label
                        }, fontSize = 12.sp) }
                    }
                }
                if (layer < 3) Text("──▶", color = AppColors.keplerAmber.copy(alpha = 0.65f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    TacticalCard(Modifier.weight(0.46f).fillMaxHeight(), padding = 16.dp) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallTag("第 ${active.layer + 1} / 4 层节点", AppColors.factionVoid, AppColors.warmWhite)
                    if (activeDone) SmallTag("✓ 已探索", AppColors.success, AppColors.darkInk)
                }
                Text(active.label, style = PicoTheme.typography.headlineSmall, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                Text(nodeDetail, color = AppColors.mutedText, style = PicoTheme.typography.bodyMediumMultiline)
                if (!activeDone && blocked != null) {
                    Text(blocked, color = AppColors.amberBright, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider()
                Text(
                    "继承防线耐久：${(state.save.mazeHpRatio * 100).toInt()}% ｜ 迷宫币：${state.save.mazeCoins}",
                    color = AppColors.warmWhite,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallTag("遗物总增攻：+${(state.save.mazeRelicAtkBonus * 100).toInt()}%", AppColors.elemFire, AppColors.warmWhite)
                    SmallTag("已通关节点：${(cleared.size - 1).coerceAtLeast(0)}/5", AppColors.accentBlue, AppColors.warmWhite)
                }
            }
            val btnLabel = when {
                activeDone -> "节点已完成"
                blocked != null -> "暂未开放"
                active.kind == "relic" -> "拾取遗物 (+18% 攻击)"
                active.kind == "heal" -> "纳米修墙 (+35% 耐久)"
                active.kind == "shop" -> "兑换宝石 (${RewardRules.MAZE_SHOP_PRICE} 币)"
                active.kind == "boss" -> "挑战迷雾首领"
                else -> "进入遭遇战"
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(
                    onClick = { vm.interactMazeNode(active.id) },
                    enabled = blocked == null,
                    size = ButtonDefaults.Regular,
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                ) { Text(btnLabel) }
            }
        }
    }
}

@Composable
private fun RowScope.TrialSplit(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val selEl = state.selectedTrialElement
    val runsLeft = state.save.trialRunsLeft
    val tier = SortieRoute.select(state.save, state.sortieMode, state.practice).tier
    val reward = RewardRules.trial(selEl, tier)
    Column(Modifier.weight(0.44f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RewardRules.trialElements.forEach { el ->
            val tower = when (el) {
                ElementType.FIRE -> "烈焰"
                ElementType.ICE -> "极寒"
                ElementType.ELECTRIC -> "雷霆"
                ElementType.WIND -> "飓风"
                else -> el.displayName
            }
            val title = "${tower}试炼塔 · ${BattleSimulation.FIXED_CAMPAIGN_WAVES} 波"
            val row = RewardRules.trial(el, tier)
            val bonus = "额外洗练水×${row.potions}"
            val sub = "${el.displayName}伤 1.80× · 异系 0.55× · $bonus · 手册×${row.manuals}"
            val active = el == selEl
            TacticalCard(
                modifier = Modifier.fillMaxWidth().spatialClickable { vm.selectTrialElement(el) },
                padding = 11.dp,
                borderColor = if (active) el.color else AppColors.cardBorder,
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, color = AppColors.warmWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        Text(sub, color = AppColors.hintText, fontSize = 11.sp)
                    }
                    SmallTag(if (active) "已选中" else el.displayName, if (active) el.color else Color(0x28FFFFFF), if (active) AppColors.darkInk else AppColors.warmWhite)
                }
            }
        }
    }
    TacticalCard(Modifier.weight(0.56f).fillMaxHeight(), padding = 16.dp) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            PedestalShowcase(selEl.color, 146.dp) {
                val icons = StarportCatalog.skills.filter { it.element == selEl }.take(3).map { it.assetPath }
                Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    icons.forEach { AssetImage(it, null, Modifier.size(80.dp)) }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${selEl.displayName}系元素试炼塔 · 实时倍率生效", style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.Bold)
                val pieces = SkillFragmentDrops.trialCount(state.save, reward.manuals, tier)
                val extra = if (pieces > 0) " · 技能碎片×$pieces" else ""
                val bonus = "额外洗练水×${reward.potions}"
                Text("T$tier 通关 · 手册×${reward.manuals}$extra · $bonus", color = AppColors.mutedText, fontSize = 12.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(
                    onClick = { vm.startBattle(coop = false, overrideMode = SortieMode.TRIAL) },
                    enabled = BuildConfig.OFFLINE_ONLY || runsLeft > 0,
                    size = ButtonDefaults.Regular,
                    colors = ButtonDefaults.buttonColors(containerColor = selEl.color, contentColor = AppColors.darkInk),
                ) { Text(if (BuildConfig.OFFLINE_ONLY) "开启 T$tier ${selEl.displayName}系试炼" else if (runsLeft > 0) "开启${selEl.displayName}系试炼 (剩 $runsLeft/2)" else "今日次数已用完") }
            }
        }
    }
}

@Composable
private fun RowScope.EndlessSplit(state: StarportViewModel.UiState, vm: StarportViewModel) {
    Column(Modifier.weight(0.44f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TacticalCard(Modifier.fillMaxWidth(), padding = 14.dp, borderColor = AppColors.factionVoid) {
            Text("∞ 无尽防线 · 极限波次生存", color = AppColors.warmWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("最高第 ${state.save.endlessBestWave} 波 · 每 ${BattleSimulation.ELITE_SPAWN_TIME_SEC.toInt()} 秒出现精英，每 ${BattleSimulation.BOSS_SPAWN_TIME_SEC.toInt()} 秒出现首领", color = AppColors.amberBright, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        TacticalCard(Modifier.fillMaxWidth(), padding = 14.dp, borderColor = AppColors.rarityColor(7)) {
            Text("♛ 波次阶梯结算奖励", color = AppColors.warmWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("终局按到达波号结算。第 ${RewardRules.ENDLESS_FIRST_WAVE} 波起送 ${RewardRules.ENDLESS_FIRST_DIAMONDS} 星钻，每满 ${RewardRules.ENDLESS_STEP_WAVES} 波再加 ${RewardRules.ENDLESS_STEP_DIAMONDS}，第 10 波共得 ${RewardRules.endlessDiamonds(10)} 星钻。", color = AppColors.hintText, fontSize = 12.sp)
        }
    }
    TacticalCard(Modifier.weight(0.56f).fillMaxHeight(), padding = 16.dp) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            PedestalShowcase(AppColors.factionVoid, 152.dp) {
                AssetImage("art/enemies/vd_boss_lord.png", null, Modifier.size(130.dp))
            }
            Text("怪物血量随波次平滑指数攀升，实战检验百爆/秒杀/传送/红核/城墙救场炮的终极构筑上限！", color = AppColors.mutedText, fontSize = 12.5.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(
                    onClick = { vm.selectTab(com.starport.defense.mr.domain.model.ConsoleTab.NETWORK); vm.selectNetworkSub(1) },
                    size = ButtonDefaults.Small,
                ) { Text("查看全球榜") }
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = { vm.startBattle(coop = false, overrideMode = SortieMode.ENDLESS) },
                    size = ButtonDefaults.Regular,
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                ) { Text("开启无尽冲层 (免费)") }
            }
        }
    }
}
