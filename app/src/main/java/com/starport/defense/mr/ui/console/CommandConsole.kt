package com.starport.defense.mr.ui.console

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.*
import com.starport.defense.mr.BuildConfig
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.GemInventory
import com.starport.defense.mr.domain.catalog.GemSynthesis
import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.FreePacks
import com.starport.defense.mr.domain.engine.RewardRules
import com.starport.defense.mr.domain.model.AppMode
import com.starport.defense.mr.domain.model.ConsoleTab
import com.starport.defense.mr.domain.model.ControlType
import com.starport.defense.mr.domain.model.EnemySpec
import com.starport.defense.mr.domain.model.EnemyTier
import com.starport.defense.mr.domain.model.Faction
import com.starport.defense.mr.domain.model.MoveLayer
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.components.*
import com.starport.defense.mr.ui.theme.AppColors
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Retractable Planar Command Console (1240 × 650 dp) mounted behind the 3D Mixed Stage tabletop.
 * Uses native SpatialUI Material.Regular glass + Stage-safe inline confirmation/sheet overlays.
 */
@Composable
fun CommandConsole(state: StarportViewModel.UiState, vm: StarportViewModel) {
    // STRICT SECURITY GATE: During active battle, NEVER expose the lobby command console (no tabs, stage select,
    // skill upgrades, gear/gems, gacha, rewards, or settings!). Only the strictly read-only resistance brief may open!
    if (state.appMode != AppMode.LOBBY) {
        if (state.briefOpenInBattle) {
            InBattleResistanceBriefPanel(state = state, vm = vm)
        }
        return
    }
    LaunchedEffect(vm) {
        while (true) {
            vm.refreshDaily()
            delay(30_000)
        }
    }
    val pages = key(state.profile, state.save.userId) { rememberSaveableStateHolder() }
    // Gaze targets are registered independently of pointer hit testing. Only
    // compose the topmost surface, including when the active tab is restored.
    if (state.lobbyModalOpen) {
        ConsoleDialogLayer(state, vm)
        return
    }
    val readyPacks = FreePacks.availability(state.save).ready.size
    val tabTitle = when (state.activeTab) {
        ConsoleTab.SORTIE -> "出征指挥台"
        ConsoleTab.ARMORY -> "宝石与装备"
        ConsoleTab.ARSENAL -> "技能与城墙"
        ConsoleTab.VANGUARD -> "外观与佣兵"
        ConsoleTab.SUPPLY -> "补给与图鉴"
        ConsoleTab.NETWORK -> if (BuildConfig.OFFLINE_ONLY) "荣誉殿堂" else "星际救援"
    }
    Column(
        modifier = Modifier.width(1240.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Floating top spatial navigation capsule (solid frosted gradient — zero fullscreen GPU blur layer overhead!)
        Row(
            modifier = Modifier
                .height(62.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Brush.verticalGradient(listOf(Color(0xEB22283A), Color(0xF4141926))))
                .border(1.1.dp, Color(0x5EFFFFFF), RoundedCornerShape(999.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ConsoleTab.entries.forEach { tab ->
                val sel = state.activeTab == tab
                val glyph = when (tab) {
                    ConsoleTab.SORTIE -> "⚔"
                    ConsoleTab.ARMORY -> "❖"
                    ConsoleTab.ARSENAL -> "⚡"
                    ConsoleTab.VANGUARD -> "★"
                    ConsoleTab.SUPPLY -> "◆"
                    ConsoleTab.NETWORK -> "◎"
                }
                val glyphColor = when {
                    tab == ConsoleTab.ARSENAL && sel -> AppColors.elemFire
                    sel -> AppColors.amberBright
                    else -> AppColors.warmWhite.copy(alpha = 0.86f)
                }
                val badgeCount = when (tab) {
                    ConsoleTab.SORTIE -> StarportCatalog.claimableChapterChests(state.save).size
                    ConsoleTab.ARMORY -> remember(state.save.gemBag, state.save.gemPresets) { vm.mergeableGroupCount(state.save) }
                    ConsoleTab.ARSENAL -> StarportCatalog.skills.count { StarportCatalog.canUpgradeSkill(state.save, it.id) }
                    ConsoleTab.SUPPLY -> StarportCatalog.claimableTasks(state.save).size + StarportCatalog.claimableCodexIds(state.save).size + DailyForge.readyCount(state.save) + readyPacks
                    ConsoleTab.NETWORK -> StarportCatalog.claimableMilestoneStages(state.save).size
                    else -> 0
                }
                Box(
                    modifier = Modifier
                        .width(76.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(26.dp))
                        .background(if (sel) AppColors.navActiveBg else Color.Transparent)
                        .border(
                            if (sel) 1.dp else 0.dp,
                            if (sel) AppColors.keplerAmber.copy(alpha = 0.45f) else Color.Transparent,
                            RoundedCornerShape(26.dp),
                        )
                        .spatialClickable { vm.selectTab(tab) },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(glyph, color = glyphColor, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        Text(
                            tab.label,
                            color = if (sel) AppColors.warmWhite else AppColors.warmWhite.copy(alpha = 0.82f),
                            fontSize = 10.5.sp,
                            fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (sel) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 2.dp)
                                .width(22.dp)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(AppColors.keplerAmber),
                        )
                    }
                    if (badgeCount > 0) {
                        Box(Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 4.dp)) {
                            NumberBadge(number = badgeCount)
                        }
                    }
                }
            }
        }

        // Main root frosted dark-glass console window (1240×582dp -> total 650dp exact fit, 90 FPS zero-blur!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(582.dp)
                .clip(RoundedCornerShape(30.dp))
                .background(Brush.verticalGradient(listOf(Color(0xEB1C2232), Color(0xF5101522))))
                .border(1.2.dp, Color(0x58FFFFFF), RoundedCornerShape(30.dp)),
        ) {
            Column(Modifier.fillMaxSize()) {
                // Tier 1 Header (48dp): Commander Identity (left) + Claim-All & Spatial/Audio Utilities (right, 360+dp spare!)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AssetImage(
                            "art/banners/app_icon.png",
                            "星港防线",
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .border(1.4.dp, AppColors.keplerAmber.copy(alpha = 0.88f), CircleShape),
                        )
                        PowerCrest(power = state.power, level = state.save.commanderLevel) {
                            vm.openModal(StarportViewModel.ModalKind.PLAYER_STATS)
                        }
                        Box(Modifier.width(1.dp).height(18.dp).background(Color(0x30FFFFFF)))
                        Text(
                            tabTitle,
                            fontSize = 15.5.sp,
                            color = AppColors.warmWhite,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                        TelemetryChip(
                            text = if (BuildConfig.OFFLINE_ONLY) "💾 本地" else state.syncLabel,
                            borderColor = if (BuildConfig.OFFLINE_ONLY || state.onlineConnected) AppColors.success.copy(alpha = 0.45f) else Color(0x38FFFFFF),
                            dotColor = if (BuildConfig.OFFLINE_ONLY || state.onlineConnected) AppColors.success else AppColors.warning,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val totalClaimable = StarportCatalog.totalClaimableRewardCount(state.save) + readyPacks
                        if (totalClaimable > 0) {
                            Box(
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Brush.horizontalGradient(listOf(Color(0xFFF59E0B), Color(0xFFFACC15))))
                                    .border(1.2.dp, Color.White.copy(alpha = 0.88f), RoundedCornerShape(999.dp))
                                    .spatialClickable { vm.claimAllRewards() }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "🎁 一键领奖($totalClaimable)",
                                    color = AppColors.amberInk,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            Box(Modifier.padding(horizontal = 2.dp).width(1.dp).height(18.dp).background(Color(0x30FFFFFF)))
                        }
                        ImmersionChip(state, vm)
                        val audioOn = state.save.bgmEnabled || state.save.sfxEnabled
                        DarkCircleAction(
                            glyph = if (audioOn) "🔊" else "🔇",
                            onClick = { vm.toggleAudioMute() },
                            size = 34.dp,
                            containerColor = if (audioOn) AppColors.pillDark else Color(0xCC4A1622),
                            borderColor = if (audioOn) Color(0x40FFFFFF) else AppColors.danger.copy(alpha = 0.7f),
                            contentColor = if (audioOn) AppColors.warmWhite else Color(0xFFFCA5A5),
                        )
                        DarkCircleAction("▼", onClick = { vm.nudgeTableHeight(-0.08f) }, size = 34.dp)
                        DarkCircleAction("▲", onClick = { vm.nudgeTableHeight(0.08f) }, size = 34.dp)
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(AppColors.pillDark)
                                .border(1.dp, Color(0x3AFFFFFF), RoundedCornerShape(999.dp))
                                .spatialClickable { vm.requestRecenter() }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("归位", color = AppColors.warmWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                        DarkCircleAction("⚙", onClick = { vm.openModal(StarportViewModel.ModalKind.SETTINGS) }, size = 34.dp)
                    }
                }

                // Tier 2 Resource Telemetry Ribbon (34dp): Clean dedicated currency & progression stock strip (zero overflow!)
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1EFFFFFF)))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(Color(0x70090E1A))
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (BuildConfig.OFFLINE_ONLY) {
                            val clearedCnt = state.save.stageStars.size
                            val totalStars = StarportCatalog.totalCampaignStars(state.save)
                            TelemetryChip(
                                text = "★ $clearedCnt/150关 · ${totalStars}★",
                                borderColor = AppColors.keplerAmber.copy(alpha = 0.55f),
                                containerColor = Color(0x443B280D),
                                textColor = AppColors.amberBright,
                                onClick = { vm.selectTab(ConsoleTab.NETWORK); vm.selectNetworkSub(0) },
                            )
                        } else {
                            TelemetryChip(
                                text = "⚡ ${state.save.stamina}/${state.save.maxStamina} +",
                                borderColor = AppColors.keplerAmber.copy(alpha = 0.55f),
                                textColor = AppColors.amberBright,
                                onClick = { vm.buyStamina() },
                            )
                        }
                        TelemetryChip("🪙 ${String.format("%,d", state.save.gold)}")
                        TelemetryChip("💎 ${String.format("%,d", state.save.diamonds)}")
                        TelemetryChip(
                            text = "🔑 普钥 ${state.save.supplyKeys}",
                            onClick = { vm.selectTab(ConsoleTab.SUPPLY); vm.selectSupplySub(0) },
                        )
                        TelemetryChip(
                            text = "🗝 璀钥 ${state.save.brilliantKeys}",
                            borderColor = AppColors.rarityColor(5).copy(alpha = 0.45f),
                            textColor = AppColors.amberBright,
                            onClick = { vm.selectTab(ConsoleTab.SUPPLY); vm.selectSupplySub(0) },
                        )
                        TelemetryChip(
                            text = "💧 洗练水 ${state.save.potions}",
                            onClick = { vm.selectTab(ConsoleTab.ARMORY); vm.selectArmorySub(0) },
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TelemetryChip(
                            text = "📘 手册 ${state.save.manuals}",
                            onClick = { vm.selectTab(ConsoleTab.ARSENAL); vm.selectArsenalSub(0) },
                        )
                        TelemetryChip(
                            text = "📐 图纸 ${state.save.blueprints}",
                            onClick = { vm.selectTab(ConsoleTab.ARMORY); vm.selectArmorySub(1) },
                        )
                        TelemetryChip(
                            text = "🧱 城墙 ${state.save.wallMaterials}",
                            onClick = { vm.selectTab(ConsoleTab.ARSENAL); vm.selectArsenalSub(1) },
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x22FFFFFF)))

                // Active tab content body (strictly clipped inside rounded glass frame, 478dp net inner height!)
                Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).padding(horizontal = 22.dp, vertical = 10.dp)) {
                    pages.SaveableStateProvider(state.activeTab.name) {
                        when (state.activeTab) {
                            ConsoleTab.SORTIE -> SortieTab(state, vm)
                            ConsoleTab.ARMORY -> ArmoryTab(state, vm)
                            ConsoleTab.ARSENAL -> ArsenalTab(state, vm)
                            ConsoleTab.VANGUARD -> VanguardTab(state, vm)
                            ConsoleTab.SUPPLY -> SupplyTab(state, vm)
                            ConsoleTab.NETWORK -> NetworkTab(state, vm)
                        }
                    }
                }
            }

            ConsoleToast(state.toastMessage)
        }
    }
}

@Composable
private fun BoxScope.ConsoleToast(toast: String?) {
    if (toast != null) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xE8161E30))
                .border(1.dp, AppColors.keplerAmber, RoundedCornerShape(999.dp))
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            Text(toast, color = AppColors.warmWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Only the dialog has gaze targets. The backdrop has no button or hover semantics. */
@Composable
private fun ConsoleDialogLayer(state: StarportViewModel.UiState, vm: StarportViewModel) {
    Box(Modifier.size(1240.dp, 650.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.matchParentSize()
                .background(
                    Brush.radialGradient(listOf(Color(0xF0233654), Color(0xC5091020), Color(0x90060B16))),
                    RoundedCornerShape(30.dp),
                )
                // Absorb outside taps without dismissing or exposing a full-size clickable.
                .pointerInput(Unit) { detectTapGestures(onTap = {}) },
        )
        val available = when (state.modal) {
            StarportViewModel.ModalKind.MERGE_ALL_CONFIRM -> state.pendingMerge != null
            StarportViewModel.ModalKind.REFINE_GUARD_CONFIRM -> state.refineGuardGem != null
            StarportViewModel.ModalKind.REFINE_COMPARE -> state.pendingRefine != null
            StarportViewModel.ModalKind.MONSTER_DOSSIER -> state.dossierEnemyId in StarportCatalog.enemyMap
            StarportViewModel.ModalKind.GACHA_RESULT -> state.gachaResults.isNotEmpty()
            else -> true
        }
        key(state.modal, state.pendingRefine?.rollNonce, state.gachaAnimNonce) {
            when {
                !available -> Button(onClick = vm::closeModal) { Text("关闭") }
                state.modal == StarportViewModel.ModalKind.PLAYER_STATS -> PlayerStatsPanel(state.save, vm::closeModal)
                state.modal == StarportViewModel.ModalKind.GEM_FILTER -> GemFilterDialog(state, vm)
                state.modal == StarportViewModel.ModalKind.GEM_DETAIL -> GemDetailDialog(state, vm)
                else -> ConsoleModalBody(state, vm)
            }
        }
        ConsoleToast(state.toastMessage)
    }
}

@Composable
private fun ConsoleModalBody(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val settings = state.modal == StarportViewModel.ModalKind.SETTINGS
    val scroll = if (settings) Modifier.verticalScroll(rememberScrollState()) else Modifier
    Column(
        modifier = Modifier
            .widthIn(min = 420.dp, max = 560.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(Color(0xF2151C2E))
            .border(1.4.dp, Color(0x55FFFFFF), RoundedCornerShape(26.dp))
            .padding(22.dp)
            .then(scroll),
        verticalArrangement = Arrangement.spacedBy(if (settings) 8.dp else 12.dp),
    ) {
        when (state.modal) {
            StarportViewModel.ModalKind.PATROL -> {
                val patrol = rememberPatrol(state.save, detail = true)
                val elapsed = patrol.elapsedSec
                val reward = patrol.goods
                val tier = StarportCatalog.sideModeTier(state.save)
                val quick = RewardRules.quickPatrol(tier)
                val capHours = RewardRules.PATROL_CAP_SEC / 3600
                val minMinutes = RewardRules.PATROL_MIN_SEC / 60
                Text("基地巡逻 · 离线收益", style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                Text("满 $minMinutes 分钟可领，最多累计 $capHours 小时。每 $capHours 小时仅保底一次，分次领取只补发差额。", color = AppColors.mutedText, fontSize = 12.5.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("本次巡逻时长", color = AppColors.warmWhite, fontSize = 13.sp)
                    val clock = String.format("%02d:%02d:%02d", elapsed / 3600, elapsed / 60 % 60, elapsed % 60)
                    Text("$clock / $capHours 小时", color = AppColors.amberBright, fontWeight = FontWeight.Bold)
                }
                LinearProgressIndicator(progress = { elapsed.toFloat() / RewardRules.PATROL_CAP_SEC }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallTag("星币 +${reward.gold}", AppColors.keplerAmber, AppColors.amberInk)
                    SmallTag("手册 +${reward.manuals}", AppColors.shieldCyan, AppColors.darkInk)
                    val pieces = RewardRules.skillFragmentCount(state.save, reward.manuals)
                    if (pieces > 0) SmallTag("技能碎片 +$pieces", AppColors.amberBright, AppColors.darkInk)
                    SmallTag("基建 +${reward.materials}", AppColors.success, AppColors.darkInk)
                    SmallTag("宝石 +${reward.gems}", AppColors.rarityColor(4), AppColors.warmWhite)
                }
                val quickPieces = RewardRules.skillFragmentCount(state.save, quick.manuals)
                val extra = if (quickPieces > 0) " · 技能碎片×$quickPieces" else ""
                Text("快速巡逻 T$tier · 星币 +${quick.gold} · 手册×${quick.manuals}$extra · 基建×${quick.materials} · 宝石×${quick.gems}", color = AppColors.mutedText, fontSize = 12.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(onClick = { vm.closeModal() }, size = ButtonDefaults.Small) { Text("关闭") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { vm.quickPatrol() },
                        enabled = state.save.quickPatrolLeft > 0,
                        size = ButtonDefaults.Small,
                    ) {
                        Text("快速巡逻 (剩${state.save.quickPatrolLeft})" + if (BuildConfig.OFFLINE_ONLY) "" else " 5⚡")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { vm.claimPatrol() },
                        enabled = patrol.ready,
                        size = ButtonDefaults.Small,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                    ) { Text(if (patrol.ready) "领取全部" else "满 $minMinutes 分钟可领") }
                }
            }

            StarportViewModel.ModalKind.MERGE_ALL_CONFIRM -> {
                val plan = state.pendingMerge ?: return
                val safeCount = remember(plan) { GemSynthesis.preview(state.save, spareRare = true).count }
                val labels = remember(plan) {
                    plan.protectedGems.groupingBy {
                        "${it.slot.displayName} · ${AppColors.rarityName(it.rarity)} · ${it.displayLabel} · ${it.weightLabel()}"
                    }.eachCount().entries.toList()
                }
                SmallTag("3 合 1 · 同部位同品质", AppColors.warning, AppColors.darkInk)
                Text("将消耗 ${plan.protectedGems.size} 颗稀有词条宝石", style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                Text(
                    "本轮共消耗 ${plan.inputs.size} 颗，生成 ${plan.count} 颗高一阶宝石。下列稀有词条将永久失去。已排除锁定或镶嵌的宝石。",
                    color = AppColors.mutedText, style = PicoTheme.typography.bodyMediumMultiline,
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(1),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 165.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(labels) { label ->
                        Text("${label.key}  ×${label.value}", color = AppColors.amberBright, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    Button(onClick = { vm.closeModal() }, size = ButtonDefaults.Small) { Text("取消") }
                    if (safeCount > 0) {
                        Button(onClick = { vm.confirmMergeAllGems(plan, spareRare = true) }, size = ButtonDefaults.Small) { Text("保留稀有 · 合 $safeCount 组") }
                    }
                    Button(onClick = { vm.confirmMergeAllGems(plan) }, size = ButtonDefaults.Small, colors = ButtonDefaults.buttonColors(containerColor = AppColors.warning, contentColor = AppColors.darkInk)) { Text("确认全部合成") }
                }
            }

            StarportViewModel.ModalKind.REFINE_GUARD_CONFIRM -> {
                val gem = state.refineGuardGem ?: return
                val cost = StarportCatalog.refineStoneCost(gem.rarity)
                SmallTag("${gem.slot.displayName} · ${AppColors.rarityName(gem.rarity)} · ${gem.weightLabel()}", AppColors.warning, AppColors.darkInk)
                RefineOwnershipHint(state, gem)
                Text("确认覆盖稀有词条？", style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                Text(gem.fullName, color = AppColors.amberBright, fontWeight = FontWeight.Bold, style = PicoTheme.typography.bodyMediumMultiline)
                Text(
                    "将消耗 $cost 瓶洗练水，永久替换这颗背包宝石的词条。当前剩余 ${state.save.potions} 瓶。",
                    color = AppColors.mutedText,
                    style = PicoTheme.typography.bodyMediumMultiline,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(onClick = { vm.closeRefineModal() }, size = ButtonDefaults.Small) { Text("保留词条") }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = { vm.confirmRefineGem(gem) },
                        enabled = state.save.potions >= cost && cost > 0,
                        size = ButtonDefaults.Small,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.warning, contentColor = AppColors.darkInk),
                    ) { Text("确认洗练 ($cost 💧)") }
                }
            }

            StarportViewModel.ModalKind.REFINE_COMPARE -> {
                AnimatedGemRefineReelContent(state = state, vm = vm)
            }

            StarportViewModel.ModalKind.GACHA_RESULT -> {
                AnimatedGachaOpeningContent(state = state, vm = vm)
            }

            StarportViewModel.ModalKind.MONSTER_DOSSIER -> {
                val em = StarportCatalog.enemyMap[state.dossierEnemyId] ?: return
                val claimed = em.id in state.save.claimedCodexIds
                Text("${em.name} · 战术档案", style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                PedestalShowcase(em.faction.color, 178.dp) {
                    AssetImage(em.assetPath, em.name, Modifier.size(152.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallTag(em.faction.displayName, em.faction.color, AppColors.darkInk)
                    SmallTag("${em.tier.label} · 体型 ${em.tier.sizeMultiplier}×", AppColors.rarityColor(7), AppColors.amberInk)
                    SmallTag("弱点：${em.weaknessLabel}", AppColors.success, AppColors.darkInk)
                    if (em.immuneLabel != "无") SmallTag(em.immuneLabel, AppColors.danger, AppColors.warmWhite)
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        SmallTag(
                            em.ccTierTag,
                            when {
                                em.isFullCcImmune -> AppColors.danger
                                em.isZeroCcImmune -> AppColors.success
                                else -> AppColors.warning
                            },
                            if (em.isFullCcImmune) AppColors.warmWhite else AppColors.darkInk,
                        )
                        if (em.rangedStopZ > 0f) SmallTag("◎远程停射", Color(0x5538BDF8), AppColors.warmWhite)
                        if (em.frontShieldRatio > 0f) SmallTag("🛡正盾-${(em.frontShieldRatio * 100).toInt()}%", Color(0x5560A5FA), AppColors.warmWhite)
                        if (em.deathHealRatio > 0f) SmallTag("✚阵亡爆疗", Color(0x554ADE80), AppColors.warmWhite)
                    }
                    EnemyControlTags(em)
                }
                Text(em.description, color = AppColors.mutedText, style = PicoTheme.typography.bodyMediumMultiline)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (!claimed && em.id !in state.save.encounteredEnemyIds) {
                        Text("实战遭遇后解锁奖励", color = AppColors.hintText, fontSize = 12.sp)
                    } else if (!claimed) {
                        Button(onClick = { vm.claimCodexDiamond(em.id) }, size = ButtonDefaults.Small, colors = ButtonDefaults.buttonColors(containerColor = AppColors.accentBlue, contentColor = AppColors.warmWhite)) {
                            Text("领取图鉴 💎+30")
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Button(onClick = { vm.closeModal() }, size = ButtonDefaults.Small) { Text("关闭档案") }
                }
            }

            StarportViewModel.ModalKind.LEAVE_ROOM_CONFIRM -> {
                Text("退出已就绪的协防房间？", style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                Text("你已标记准备就绪，退出后将解散或离开当前星际救援队伍。", color = AppColors.mutedText)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(onClick = { vm.closeModal() }, size = ButtonDefaults.Small) { Text("留在房间") }
                    Spacer(Modifier.width(10.dp))
                    Button(onClick = { vm.confirmLeaveRoom() }, size = ButtonDefaults.Small, colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger, contentColor = AppColors.warmWhite)) { Text("确认退出") }
                }
            }

            StarportViewModel.ModalKind.SETTINGS -> {
                var nick by remember(state.save.nickname) { mutableStateOf(state.save.nickname) }
                var url by remember(state.save.serverUrl) { mutableStateOf(state.save.serverUrl) }
                var haptics by remember(state.save.hapticsEnabled) { mutableStateOf(state.save.hapticsEnabled) }
                var bgmOn by remember(state.save.bgmEnabled) { mutableStateOf(state.save.bgmEnabled) }
                var sfxOn by remember(state.save.sfxEnabled) { mutableStateOf(state.save.sfxEnabled) }
                var bgmVol by remember(state.save.bgmVolume) { mutableFloatStateOf(state.save.bgmVolume) }
                var sfxVol by remember(state.save.sfxVolume) { mutableFloatStateOf(state.save.sfxVolume) }
                Text(if (BuildConfig.OFFLINE_ONLY) "免费单机版 · 本地双备份与音频空间设置" else "云存档与空间音频设置", style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                Text("指挥官昵称", color = AppColors.hintText, fontSize = 11.5.sp)
                TextField(value = nick, onValueChange = { nick = it }, modifier = Modifier.fillMaxWidth())
                if (!BuildConfig.OFFLINE_ONLY) {
                    Text("联机后端地址（PICO 模拟器默认 http://10.0.2.2:8787）", color = AppColors.hintText, fontSize = 11.5.sp)
                    TextField(value = url, onValueChange = { url = it }, modifier = Modifier.fillMaxWidth())
                } else {
                    Text("✓ 纯单机离线模式：零网络依赖、无体力限制，本地原子双备份自动防丢档。", color = AppColors.success, fontSize = 11.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("背景音乐 (BGM)", color = AppColors.warmWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        listOf("低" to 0.30f, "中" to 0.55f, "高" to 0.85f).forEach { (lbl, v) ->
                            val sel = kotlin.math.abs(bgmVol - v) < 0.12f
                            FrostedPillChip(lbl, selected = sel && bgmOn, onClick = {
                                bgmOn = true; bgmVol = v
                                vm.audioEngine.syncConfig(bgmOn, sfxOn, bgmVol, sfxVol)
                            })
                        }
                    }
                    Switch(checked = bgmOn, onCheckedChange = {
                        bgmOn = it
                        vm.audioEngine.syncConfig(bgmOn, sfxOn, bgmVol, sfxVol)
                    })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("战斗与界面音效 (SFX)", color = AppColors.warmWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        listOf("低" to 0.45f, "中" to 0.85f, "高" to 1.00f).forEach { (lbl, v) ->
                            val sel = kotlin.math.abs(sfxVol - v) < 0.12f
                            FrostedPillChip(lbl, selected = sel && sfxOn, onClick = {
                                sfxOn = true; sfxVol = v
                                vm.audioEngine.syncConfig(bgmOn, sfxOn, bgmVol, sfxVol)
                                vm.audioEngine.playSfx(com.starport.defense.mr.audio.StarportAudioEngine.SfxId.UI_CLICK)
                            })
                        }
                    }
                    Switch(checked = sfxOn, onCheckedChange = {
                        sfxOn = it
                        vm.audioEngine.syncConfig(bgmOn, sfxOn, bgmVol, sfxVol)
                    })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("沉浸度 ${state.immersionLevel}%", color = AppColors.shieldCyan, fontSize = 12.sp)
                    Text("透视", color = AppColors.warmWhite, fontSize = 12.sp)
                    Slider(
                        value = state.immersionLevel / 100f,
                        onValueChange = { vm.setLocalSky((it * 100).roundToInt()) },
                        modifier = Modifier.weight(1f),
                    )
                    Text("星空", color = AppColors.warmWhite, fontSize = 12.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("已锁定或任一方案已镶嵌的宝石不能洗练和合成", color = AppColors.warmWhite, fontSize = 12.sp)
                    Text("始终生效", color = AppColors.shieldCyan, fontSize = 12.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("权重低于 ${GemSynthesis.RARE_WEIGHT.toInt()} 时洗练、合成需确认。已镶嵌同款时，洗练备用免确认", color = AppColors.warmWhite, fontSize = 12.sp)
                    Text("始终生效", color = AppColors.shieldCyan, fontSize = 12.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("手柄空间触觉震动", color = AppColors.warmWhite, fontSize = 12.sp)
                    Switch(checked = haptics, onCheckedChange = { haptics = it })
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(onClick = { vm.closeModal() }, size = ButtonDefaults.Small) { Text("取消") }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = { vm.saveSettings(nick, url, true, true, haptics, bgmOn, sfxOn, bgmVol, sfxVol) },
                        size = ButtonDefaults.Small,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.accentBlue, contentColor = AppColors.warmWhite),
                    ) { Text(if (BuildConfig.OFFLINE_ONLY) "保存设置" else "保存并连接") }
                }
            }

            else -> Unit
        }
    }
}

/**
 * Multi-stage animated Supply Chest opening sequence:
 * - Stage 0 (0..820ms): Chest vibrates & charges with energy rings telegraphing peak drop rarity.
 * - Stage 1 (820..1280ms): Explosive radial light flash + rotating golden/crimson/prismatic god-rays for Yellow (5+) drops!
 * - Stage 2 (1280ms+): Staggered elastic reveal of pulled items with glowing gold/red/prismatic shimmer borders for rarity >= 5!
 */
@Composable
private fun AnimatedGachaOpeningContent(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val results = state.gachaResults
    val isMerge = state.gachaBannerId == GemSynthesis.RESULT_ID
    val nextGroups = remember(isMerge, state.save.gemBag, state.save.gemPresets) {
        if (isMerge) vm.mergeableGroupCount(state.save) else 0
    }
    val maxRarity = remember(state.gachaAnimNonce, results) { results.maxOfOrNull { it.rarity } ?: 2 }
    val isHighTier = maxRarity >= 5 // Yellow 传说(5), Red 绝世(6), Prismatic 至尊(7)!
    val banner = remember(state.gachaBannerId) {
        StarportCatalog.gachaBanners.firstOrNull { it.id == state.gachaBannerId } ?: StarportCatalog.gachaBanners.first()
    }

    var phase by remember(state.gachaAnimNonce) { mutableIntStateOf(0) } // 0=charge, 1=burst, 2=reveal
    var revealedCount by remember(state.gachaAnimNonce) { mutableIntStateOf(0) }
    val chargeAnim = remember(state.gachaAnimNonce) { Animatable(0f) }
    val flashAnim = remember(state.gachaAnimNonce) { Animatable(0f) }

    val inf = rememberInfiniteTransition(label = "gacha_fx")
    val rayAngle by inf.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(if (maxRarity >= 6) 5200 else 7200, easing = LinearEasing), RepeatMode.Restart),
        label = "gacha_ray_rot",
    )
    val shimmerPulse by inf.animateFloat(
        initialValue = 0.65f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "gacha_shimmer",
    )

    val primaryGlow = when {
        maxRarity >= 7 -> Color(0xFFFDE047)
        maxRarity == 6 -> Color(0xFFEF4444)
        maxRarity == 5 -> Color(0xFFFACC15)
        maxRarity == 4 -> Color(0xFFA855F7)
        else -> Color(0xFF38BDF8)
    }
    val secondaryGlow = when {
        maxRarity >= 7 -> Color(0xFF38BDF8)
        maxRarity == 6 -> Color(0xFFFACC15)
        maxRarity == 5 -> Color(0xFFFFF59D)
        else -> Color(0xFFFFFFFF)
    }
    val tierBannerText = when {
        maxRarity >= 7 -> "♛ 至尊耀世 · 七彩神辉 ♛"
        maxRarity == 6 -> "✦ 绝世神话 · 烈焰红光 ✦"
        maxRarity == 5 -> "★ 传说降临 · 金光璀璨 ★"
        maxRarity == 4 -> "◆ 史诗共鸣 · 紫光乍现"
        else -> "❖ 星核补给箱开启"
    }

    LaunchedEffect(state.gachaAnimNonce) {
        if (isMerge && !isHighTier) {
            phase = 2
            revealedCount = results.size
            return@LaunchedEffect
        }
        phase = 0
        revealedCount = 0
        chargeAnim.snapTo(0f)
        flashAnim.snapTo(0f)
        chargeAnim.animateTo(1f, tween(820, easing = LinearEasing))
        if (phase == 0) {
            phase = 1
            flashAnim.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
            phase = 2
            if (isMerge) {
                revealedCount = results.size
                return@LaunchedEffect
            }
            for (i in 1..results.size) {
                revealedCount = i
                delay(if (results.size > 1) 65L else 0L)
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        // Rotating high-tier sunburst god-rays & orbiting sparkles (dramatic for Yellow 5 / Red 6 / Supreme 7!)
        if (phase >= 1 || (phase == 0 && chargeAnim.value > 0.35f)) {
            Canvas(modifier = Modifier.fillMaxWidth().height(if (phase < 2) 290.dp else 320.dp)) {
                val cx = size.width * 0.5f
                val cy = size.height * (if (phase < 2) 0.50f else 0.44f)
                val maxR = maxOf(size.width, size.height) * 0.65f
                val beamCnt = if (maxRarity >= 6) 16 else if (maxRarity >= 5) 12 else 8
                val rotRad = rayAngle * (PI.toFloat() / 180f)
                val rayAlpha = when {
                    phase == 0 -> ((chargeAnim.value - 0.35f) / 0.65f).coerceIn(0f, 1f) * (if (isHighTier) 0.28f else 0.12f)
                    phase == 1 -> if (isHighTier) 0.48f else 0.22f
                    else -> if (isHighTier) 0.16f * shimmerPulse else 0.06f
                }
                for (i in 0 until beamCnt) {
                    val a0 = rotRad + (i.toFloat() / beamCnt) * (PI.toFloat() * 2f)
                    val a1 = a0 + (if (maxRarity >= 6) 0.12f else 0.15f)
                    val beamCol = when {
                        maxRarity >= 7 -> listOf(Color(0xFFFDE047), Color(0xFFF472B6), Color(0xFF38BDF8), Color(0xFFA855F7))[i % 4]
                        i % 2 == 0 -> primaryGlow
                        else -> secondaryGlow
                    }
                    val path = Path().apply {
                        moveTo(cx, cy)
                        lineTo(cx + cos(a0) * maxR, cy + sin(a0) * maxR)
                        lineTo(cx + cos(a1) * maxR, cy + sin(a1) * maxR)
                        close()
                    }
                    drawPath(path, color = beamCol.copy(alpha = rayAlpha))
                }
                // Expanding shockwave ring during charge & burst
                if (phase == 0) {
                    val t = chargeAnim.value
                    val ringR = maxR * (0.68f - t * 0.48f)
                    drawCircle(
                        color = primaryGlow.copy(alpha = 0.25f + t * 0.65f),
                        radius = ringR,
                        center = Offset(cx, cy),
                        style = Stroke(width = 3.5f + t * 6f),
                    )
                } else if (phase == 1) {
                    val f = flashAnim.value
                    drawCircle(
                        color = primaryGlow.copy(alpha = (1f - f) * 0.85f),
                        radius = maxR * (0.14f + f * 0.85f),
                        center = Offset(cx, cy),
                        style = Stroke(width = 14f * (1f - f * 0.7f)),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = (1f - f * 0.65f) * 0.92f), primaryGlow.copy(alpha = (1f - f) * 0.65f), Color.Transparent),
                            center = Offset(cx, cy),
                            radius = maxR * (0.25f + f * 0.55f),
                        ),
                        radius = maxR * (0.25f + f * 0.55f),
                        center = Offset(cx, cy),
                    )
                }
                // Orbiting golden/crimson diamond sparkles for Yellow (5+) and above!
                if (isHighTier && phase >= 1) {
                    val spCnt = if (maxRarity >= 6) 14 else 10
                    for (si in 0 until spCnt) {
                        val sa = -rotRad * 1.4f + si * (PI.toFloat() * 2f / spCnt)
                        val sr = maxR * (0.36f + (si % 3) * 0.14f)
                        val sx = cx + cos(sa) * sr
                        val sy = cy + sin(sa) * sr * 0.62f
                        val sz = (if (si % 2 == 0) 6.5f else 4.2f) * shimmerPulse
                        val spCol = if (maxRarity >= 7) listOf(Color(0xFFFDE047), Color(0xFF38BDF8), Color(0xFFF472B6))[si % 3] else if (si % 2 == 0) primaryGlow else Color.White
                        drawCircle(spCol.copy(alpha = 0.85f * shimmerPulse), radius = sz, center = Offset(sx, sy))
                    }
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (phase < 2) {
                val t = chargeAnim.value
                val shakeAmp = if (phase == 0) 18f * t * t else 0f
                val dx = sin(t * 54f) * shakeAmp
                val rotZ = cos(t * 48f) * (12f * t)
                val sc = if (phase == 0) 0.94f + t * 0.24f else 1.18f + flashAnim.value * 0.35f
                SmallTag(
                    if (phase == 0) (if (isMerge) "宝石升品中…" else "⚡ 星核宝箱充能解封中…") else tierBannerText,
                    if (phase == 0) banner.accent else primaryGlow,
                    if (maxRarity == 6 && phase == 1) AppColors.warmWhite else AppColors.darkInk,
                )
                Box(
                    modifier = Modifier.size(168.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AssetImage(
                        assetPath = if (isMerge) "art/gems/r$maxRarity.png" else banner.chestAsset,
                        contentDescription = if (isMerge) "升品宝石" else banner.name,
                        modifier = Modifier.size(134.dp).graphicsLayer {
                            translationX = dx
                            rotationZ = rotZ
                            scaleX = sc
                            scaleY = sc
                            alpha = if (phase == 1) (1f - flashAnim.value * 0.55f).coerceIn(0.3f, 1f) else 1f
                        },
                    )
                }
                Text(
                    if (isMerge) "宝石 3 合 1 · 星核共鸣" else if (phase == 0) "正在感应补给箱核心波动…" else if (isHighTier) "高品阶星核共鸣爆发！" else "补给箱已开启！",
                    color = if (isHighTier) primaryGlow else AppColors.warmWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Button(
                    onClick = { phase = 2; revealedCount = results.size },
                    size = ButtonDefaults.Small,
                ) { Text("跳过动画") }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (isHighTier) tierBannerText else "${state.gachaModalTitle}（${results.size} 件）",
                            style = PicoTheme.typography.titleLarge,
                            color = if (isHighTier) primaryGlow else AppColors.warmWhite,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        if (isHighTier) {
                            val hiCnt = results.count { it.rarity >= 5 }
                            Text("${state.gachaModalTitle} · 获得 $hiCnt 件黄色及以上奖励", color = secondaryGlow, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    SmallTag(
                        "${AppColors.rarityName(maxRarity)}最高",
                        primaryGlow,
                        if (maxRarity == 6) AppColors.warmWhite else AppColors.darkInk,
                    )
                }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(if (results.size == 1) 1 else 2),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 250.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(results) { idx, r ->
                        val shown = idx < revealedCount
                        val rc = if (r.rarity == 5) Color(0xFFFACC15) else AppColors.rarityColor(r.rarity)
                        val hi = r.rarity >= 5
                        val cardBg = when {
                            r.rarity >= 7 -> Brush.horizontalGradient(listOf(Color(0x66FDE047), Color(0x5538BDF8), Color(0x55F472B6)))
                            r.rarity == 6 -> Brush.horizontalGradient(listOf(Color(0x66EF4444), Color(0x55F59E0B)))
                            r.rarity == 5 -> Brush.horizontalGradient(listOf(Color(0x55FACC15), Color(0x40FB923C)))
                            else -> Brush.horizontalGradient(listOf(Color(0x99101624), Color(0x99101624)))
                        }
                        Row(
                            modifier = Modifier
                                .graphicsLayer {
                                    alpha = if (shown) 1f else 0f
                                    val s = if (shown) 1f else 0.72f
                                    scaleX = s
                                    scaleY = s
                                }
                                .clip(RoundedCornerShape(14.dp))
                                .background(cardBg)
                                .border(if (hi) 2.2.dp else 1.4.dp, if (hi) rc.copy(alpha = shimmerPulse) else rc, RoundedCornerShape(14.dp))
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (hi) 42.dp else 36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (hi) rc.copy(alpha = 0.25f) else Color(0x30FFFFFF))
                                    .border(1.dp, rc.copy(alpha = 0.8f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                AssetImage(r.assetPath, r.name, Modifier.size(if (hi) 34.dp else 28.dp))
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (hi) {
                                        val badge = when {
                                            r.rarity >= 7 -> "♛至尊"
                                            r.rarity == 6 -> "✦绝世"
                                            else -> "★传说"
                                        }
                                        SmallTag(badge, rc, if (r.rarity == 6) AppColors.warmWhite else AppColors.darkInk)
                                    }
                                    Text(r.name, color = if (hi) Color.White else rc, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, maxLines = 1)
                                }
                                Text(r.detail, color = if (hi) Color(0xFFFFF5D6) else AppColors.hintText, fontSize = 10.5.sp, lineHeight = 13.sp, maxLines = 2)
                            }
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (nextGroups > 0) {
                        Button(
                            onClick = { vm.requestMergeAllGems(state.gachaAnimNonce) },
                            size = ButtonDefaults.Regular,
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.accentBlue, contentColor = AppColors.warmWhite),
                        ) { Text("继续合成 ($nextGroups 组)", maxLines = 1, softWrap = false) }
                        Spacer(Modifier.width(8.dp))
                    }
                    val isDirectGacha = !isMerge && StarportCatalog.gachaBanners.any { it.name == state.gachaModalTitle }
                    if (isDirectGacha) {
                        val isBrilliantBanner = RewardRules.acceptsBrilliantKey(banner.id)
                        val keysOwned = if (isBrilliantBanner) state.save.brilliantKeys else state.save.supplyKeys
                        val keyIcon = if (isBrilliantBanner) "🗝" else "🔑"
                        if (keysOwned >= 10) {
                            Button(
                                onClick = { vm.pullGacha(banner.id, 10, useKey = true, shownNonce = state.gachaAnimNonce) },
                                size = ButtonDefaults.Regular,
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.success, contentColor = AppColors.darkInk),
                            ) { Text("$keyIcon 钥匙十连 (余$keysOwned)", maxLines = 1, softWrap = false) }
                            Spacer(Modifier.width(8.dp))
                        } else if (keysOwned > 0) {
                            Button(
                                onClick = { vm.pullGacha(banner.id, 1, useKey = true, shownNonce = state.gachaAnimNonce) },
                                size = ButtonDefaults.Regular,
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.success, contentColor = AppColors.darkInk),
                            ) { Text("$keyIcon 钥匙再开1次 (余$keysOwned)", maxLines = 1, softWrap = false) }
                            Spacer(Modifier.width(8.dp))
                        }
                        val cost = if (results.size >= 10) banner.tenCost else banner.singleCost
                        Button(
                            onClick = { vm.pullGacha(banner.id, results.size, shownNonce = state.gachaAnimNonce) },
                            enabled = state.save.diamonds >= cost,
                            size = ButtonDefaults.Regular,
                        ) { Text(if (results.size >= 10) "再抽十连 ($cost💎)" else "再抽一次 ($cost💎)", maxLines = 1, softWrap = false) }
                        Spacer(Modifier.width(8.dp))
                    }
                    Button(
                        onClick = { vm.closeModal() },
                        size = ButtonDefaults.Regular,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                    ) { Text("全部收下", maxLines = 1, softWrap = false) }
                }
            }
        }
    }
}

/**
 * Animated Slot-Machine Gem Refine Reel (SpatialUI + Canvas sunburst):
 * - Permanent irreversible commit (already saved before spin starts -> zero rollback!).
 * - Plays a decelerating 3-row tumbler reel spin across real slot-matched candidate affixes.
 * - Allows continuous in-place re-refining while the balance covers the recorded roll cost.
 */
@Composable
private fun AnimatedGemRefineReelContent(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val pr = state.pendingRefine ?: return
    val rarity = pr.committedGem.rarity
    val rarColor = AppColors.rarityColor(rarity)
    val rarName = AppColors.rarityName(rarity)
    val samples = remember(pr.rollNonce) {
        if (pr.reelSamples.size >= 3) pr.reelSamples else listOf(pr.oldGem.fullName, pr.newFullName)
    }

    var isRolling by remember(pr.rollNonce) { mutableStateOf(true) }
    var reelIdx by remember(pr.rollNonce) { mutableStateOf(0) }

    val slideOffsetY = remember(pr.rollNonce) { Animatable(0f) }
    val lockFlash = remember(pr.rollNonce) { Animatable(0f) }
    val lockPopScale = remember(pr.rollNonce) { Animatable(1f) }
    val inf = rememberInfiniteTransition(label = "refine_reel_glow")
    val glowPulse by inf.animateFloat(
        initialValue = 0.65f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(720, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "refine_pulse",
    )
    val sweepAngle by inf.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "refine_rays",
    )

    val isJackpot = remember(pr.committedGem) { GemSynthesis.requiresConfirmation(pr.committedGem) }
    val rolledWeight = remember(pr.committedGem) { pr.committedGem.weightLabel() }
    val tierBg = if (isJackpot) AppColors.amberBright else AppColors.accentBlue
    val tierInk = if (isJackpot) AppColors.amberInk else AppColors.warmWhite

    LaunchedEffect(pr.rollNonce) {
        isRolling = true
        reelIdx = 0
        lockFlash.snapTo(0f)
        lockPopScale.snapTo(1f)
        val totalSteps = (samples.size - 1).coerceAtLeast(1)
        val stepDelays = listOf(42L, 45L, 50L, 56L, 64L, 74L, 86L, 100L, 118L, 140L, 166L, 196L, 230L, 265L)
        for (step in 1..totalSteps) {
            if (!isRolling) break
            val durMs = stepDelays[(step - 1).coerceAtMost(stepDelays.lastIndex)]
            reelIdx = step
            slideOffsetY.snapTo(26f)
            slideOffsetY.animateTo(0f, tween(durationMillis = (durMs * 0.78f).toInt().coerceAtLeast(28), easing = FastOutSlowInEasing))
            delay((durMs * 0.22f).toLong().coerceAtLeast(8L))
        }
        reelIdx = samples.lastIndex
        slideOffsetY.snapTo(0f)
        isRolling = false
        lockPopScale.snapTo(1.12f)
        lockFlash.snapTo(1f)
        lockPopScale.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
        lockFlash.animateTo(0f, tween(520, easing = FastOutSlowInEasing))
    }

    val centerText = samples[reelIdx.coerceIn(0, samples.lastIndex)]
    val prevText = samples[(reelIdx - 1 + samples.size) % samples.size]
    val nextText = samples[(reelIdx + 1) % samples.size]
    val spinProgress = (reelIdx.toFloat() / (samples.size - 1).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    val stonesLeft = state.save.potions
    val locked = remember(state.save.gemBag, state.save.gemPresets, pr.committedGem.uid) {
        pr.committedGem.uid in GemSynthesis.lockedIds(state.save)
    }
    val equipped = remember(state.save.gemPresets, pr.committedGem.uid) {
        GemInventory.isEquipped(state.save, pr.committedGem.uid)
    }
    val needsConfirmation = remember(state.save.gemPresets, pr.committedGem) {
        GemInventory.needsRefineConfirmation(state.save, pr.committedGem)
    }
    val canContinue = stonesLeft >= pr.stoneCost && !locked && !equipped

    // Header row: Gem info + Roll counter + Live Refine Stone balance
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(rarColor.copy(alpha = 0.22f))
                    .border(1.4.dp, rarColor, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                AssetImage(pr.committedGem.assetPath, pr.newShortLabel, Modifier.size(34.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("背包宝石洗练", style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                    SmallTag("${rarName}·${pr.slot.displayName}", rarColor, if (rarity == 6) AppColors.warmWhite else AppColors.darkInk)
                }
                Text(
                    "第 ${pr.rollCount} 次洗练 · 单次消耗 ${pr.stoneCost} 洗练水 · 洗练即生效不可回退",
                    color = AppColors.hintText,
                    fontSize = 11.sp,
                )
            }
        }
        SmallTag("💧 余 $stonesLeft", if (canContinue) AppColors.keplerAmber else Color(0x55EF4444), if (canContinue) AppColors.amberInk else AppColors.warmWhite)
    }

    // 3-Row Mechanical Slot-Machine Rolling Reel Window
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xD80A0F1E))
            .border(
                width = if (!isRolling && isJackpot) 2.2.dp else 1.5.dp,
                color = if (isRolling) rarColor.copy(alpha = 0.55f + 0.45f * glowPulse) else if (isJackpot) tierBg else rarColor,
                shape = RoundedCornerShape(18.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        // Animated energy rays & lock-in shockwave burst behind the reel
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val maxR = maxOf(size.width, size.height) * 0.60f
            val rayCol = if (!isRolling && isJackpot) tierBg else rarColor
            val rayAlpha = when {
                isRolling -> 0.14f * glowPulse
                isJackpot -> 0.20f * glowPulse
                else -> 0.08f
            }
            val rotRad = sweepAngle * (PI.toFloat() / 180f)
            val beamCnt = if (isJackpot) 14 else 10
            for (i in 0 until beamCnt) {
                val a0 = rotRad + (i.toFloat() / beamCnt) * (PI.toFloat() * 2f)
                val a1 = a0 + 0.14f
                val path = Path().apply {
                    moveTo(cx, cy)
                    lineTo(cx + cos(a0) * maxR, cy + sin(a0) * maxR)
                    lineTo(cx + cos(a1) * maxR, cy + sin(a1) * maxR)
                    close()
                }
                drawPath(path, color = rayCol.copy(alpha = rayAlpha))
            }
            if (lockFlash.value > 0.01f) {
                val f = lockFlash.value
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = f * 0.72f), rayCol.copy(alpha = f * 0.45f), Color.Transparent),
                        center = Offset(cx, cy),
                        radius = maxR * (0.25f + (1f - f) * 0.85f),
                    ),
                    radius = maxR * (0.25f + (1f - f) * 0.85f),
                    center = Offset(cx, cy),
                )
                drawCircle(
                    color = rayCol.copy(alpha = f * 0.90f),
                    radius = maxR * (0.18f + (1f - f) * 0.82f),
                    center = Offset(cx, cy),
                    style = Stroke(width = 8f * f),
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top faded preview row
            Text(
                text = prevText,
                color = AppColors.mutedText.copy(alpha = if (isRolling) 0.42f else 0.22f),
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().graphicsLayer {
                    translationY = slideOffsetY.value * 0.45f
                },
            )

            // Center Active Tumbler Window
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isRolling) rarColor.copy(alpha = 0.16f)
                        else (if (isJackpot) tierBg else rarColor).copy(alpha = 0.24f),
                    )
                    .border(
                        width = 1.6.dp,
                        color = if (isRolling) rarColor else if (isJackpot) tierBg else AppColors.amberBright,
                        shape = RoundedCornerShape(14.dp),
                    )
                    .graphicsLayer {
                        scaleX = lockPopScale.value
                        scaleY = lockPopScale.value
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("▶", color = if (isRolling) rarColor else AppColors.amberBright, fontSize = 13.sp, fontWeight = FontWeight.Black)
                    Column(
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (!isRolling) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                SmallTag(
                                    if (isJackpot) "★ 稀有词条" else "✓ 洗练完成",
                                    tierBg,
                                    tierInk,
                                )
                                SmallTag(rolledWeight, Color(0x44FFFFFF), AppColors.warmWhite)
                            }
                        }
                        Text(
                            text = centerText,
                            color = if (isRolling) AppColors.warmWhite else AppColors.amberBright,
                            fontSize = if (isRolling) 13.5.sp else 14.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.graphicsLayer {
                                translationY = slideOffsetY.value
                            },
                        )
                    }
                    Text("◀", color = if (isRolling) rarColor else AppColors.amberBright, fontSize = 13.sp, fontWeight = FontWeight.Black)
                }
            }

            // Bottom faded preview row
            Text(
                text = nextText,
                color = AppColors.mutedText.copy(alpha = if (isRolling) 0.42f else 0.22f),
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().graphicsLayer {
                    translationY = slideOffsetY.value * 0.45f
                },
            )
        }
    }

    // Only reveal ownership after the result lands, including when the spin is skipped.
    if (!isRolling) RefineOwnershipHint(state, pr.committedGem, result = true)

    // Status bar & read-only previous affix log (STRICTLY NO revert/rollback button!)
    if (isRolling) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("⚡ 星核词条高速洗练滚动中…", color = rarColor, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                Text("${(spinProgress * 100).toInt()}%", color = AppColors.amberBright, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            }
            LinearProgressIndicator(progress = { spinProgress }, modifier = Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0x33FFFFFF))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "原词条（已永久覆写不可回退）：${pr.oldGem.fullName}",
                color = AppColors.mutedText,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }

    // Skip during the animation, then continue at the same rarity or finish.
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isRolling) Arrangement.Start else Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isRolling) {
            Button(
                onClick = {
                    isRolling = false
                    reelIdx = samples.lastIndex
                },
                size = ButtonDefaults.Small,
            ) { Text("跳过滚动") }
        } else {
            Button(
                onClick = { vm.closeRefineModal() },
                size = ButtonDefaults.Small,
            ) { Text("完成") }
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = { vm.continueRefineRoll(pr) },
                enabled = canContinue,
                size = ButtonDefaults.Small,
                colors = when {
                    !canContinue -> ButtonDefaults.buttonColors()
                    else -> ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk)
                },
            ) {
                Text(
                    text = when {
                        equipped -> "请先全方案卸下"
                        locked -> "已锁定"
                        !canContinue -> "洗练水不足 (需${pr.stoneCost}/余$stonesLeft)"
                        needsConfirmation -> "继续洗练 · 需确认 (${pr.stoneCost} 💧)"
                        else -> "继续洗练 (${pr.stoneCost} 💧)"
                    },
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * Strictly READ-ONLY in-battle Resistance & Enemy Dossier Quick-Reference Panel.
 * Rendered ONLY when `appMode != LOBBY && briefOpenInBattle == true`.
 * Zero lobby navigation tabs, zero stage selection, zero skill/gear/gem upgrades, zero gacha, zero reward claims!
 */
@Composable
private fun InBattleResistanceBriefPanel(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val stage = vm.simulation.stage
    var viewMode by remember(stage.id) { mutableIntStateOf(0) }
    var factionFilter by remember { mutableStateOf<Faction?>(null) }
    var inspectedEnemyId by remember { mutableStateOf<String?>(null) }

    val detailSpec = inspectedEnemyId?.let { StarportCatalog.enemyMap[it] }
    val briefState = rememberSaveableStateHolder()
    Box(
        modifier = Modifier
            .width(1240.dp)
            .height(620.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(Brush.verticalGradient(listOf(Color(0xF2151C2C), Color(0xFA0C111D))))
            .border(1.4.dp, AppColors.shieldCyan.copy(alpha = 0.65f), RoundedCornerShape(30.dp)),
    ) {
        if (detailSpec == null) {
            briefState.SaveableStateProvider("brief") {
                Column(Modifier.fillMaxSize()) {
                    // Read-Only Tactical Header Bar (ZERO lobby tabs, ZERO resource/gacha/settings shortcuts!)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .padding(horizontal = 22.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SmallTag("📖 战斗中只读速查", AppColors.shieldCyan, AppColors.darkInk)
                            Text(
                                "${stage.name} · 敌军抗性与弱点速查",
                                style = PicoTheme.typography.titleMedium,
                                color = AppColors.warmWhite,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                            SmallTag("克制推荐：${stage.weakSummary}", AppColors.success.copy(alpha = 0.28f), AppColors.success)
                            if (stage.immuneSummary != "无") {
                                SmallTag("抗性警示：${stage.immuneSummary}", AppColors.danger.copy(alpha = 0.30f), Color(0xFFFCA5A5))
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FrostedSegmentBar(
                                options = listOf("本关敌军 (${stage.fullLineup.size})", "全部图鉴 (${StarportCatalog.enemies.size})"),
                                selectedIndex = viewMode,
                                onSelect = {
                                    viewMode = it
                                    inspectedEnemyId = null
                                },
                            )
                            Button(
                                onClick = { vm.setBriefInBattle(false) },
                                size = ButtonDefaults.Small,
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                            ) {
                                Text("✕ 返回战场", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    HorizontalDivider()

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 22.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (viewMode == 0) {
                            // Current Stage's EXACT 5 Enemies (3 Normal + 1 Elite + 1 Boss) side-by-side — zero scroll!
                            val stageEnemies = stage.fullLineup.mapNotNull { StarportCatalog.enemyMap[it] }
                            Row(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                stageEnemies.forEach { em ->
                                    InBattleEnemyCard(
                                        em = em,
                                        modifier = Modifier.weight(1f).fillMaxHeight(),
                                        onInspect = { inspectedEnemyId = em.id },
                                    )
                                }
                            }
                            // Bottom Tactical Counter & Mutator Strip
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xBB101727))
                                    .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(14.dp))
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    SmallTag("战术建议", AppColors.keplerAmber, AppColors.amberInk)
                                    Text(stage.counterHint.ifBlank { "针对弱点属性选技，精英与首领需用控制技能打断攻墙" }, color = AppColors.warmWhite, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    stage.visibleMutators(vm.simulation.modeConfig.mode, vm.simulation.isCoop).forEach { mut ->
                                        SmallTag("${mut.label} ${mut.shortTag}", Color(0x55EF4444), Color(0xFFFCA5A5))
                                    }
                                    SmallTag("首领狂暴后仍可深冻、恐惧", Color(0x44F59E0B), AppColors.amberBright)
                                }
                            }
                        } else {
                            // Full 24-Monster Read-Only Codex Reference (ZERO diamond claim buttons!)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                FrostedPillChip("全部 (24)", selected = factionFilter == null, onClick = { factionFilter = null })
                                Faction.entries.forEach { f ->
                                    FrostedPillChip(f.displayName, selected = factionFilter == f, onClick = { factionFilter = f })
                                }
                                Spacer(Modifier.weight(1f))
                                Text("点击任意怪物可查看完整 6 维控制免疫与抗性明细（战斗中仅支持查阅）", color = AppColors.hintText, fontSize = 11.sp)
                            }
                            val filtered = StarportCatalog.enemies.filter { factionFilter == null || it.faction == factionFilter }
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(4),
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                verticalArrangement = Arrangement.spacedBy(9.dp),
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                items(filtered, key = { it.id }) { em ->
                                    val fc = em.faction.color
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(Color(0xC80E1422))
                                            .border(1.1.dp, fc.copy(alpha = 0.50f), RoundedCornerShape(14.dp))
                                            .spatialClickable { inspectedEnemyId = em.id }
                                            .padding(8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(64.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Brush.radialGradient(listOf(fc.copy(alpha = 0.28f), Color(0xEE080B14)))),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            AssetImage(em.assetPath, em.name, Modifier.size(54.dp))
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(em.name, color = AppColors.warmWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                SmallTag(
                                                    em.tier.label,
                                                    if (em.tier == EnemyTier.BOSS) AppColors.rarityColor(7) else if (em.tier == EnemyTier.ELITE) AppColors.rarityColor(5) else AppColors.pillDark,
                                                    if (em.tier == EnemyTier.NORMAL) AppColors.warmWhite else AppColors.darkInk,
                                                )
                                            }
                                            Text("弱点：${em.weaknessLabel}", color = AppColors.success, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("抗性：${em.immuneLabel}", color = if (em.immuneLabel == "无") AppColors.hintText else Color(0xFFFCA5A5), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                SmallTag(
                                                    when (em.layer) {
                                                        MoveLayer.FLYING -> "✈飞行"
                                                        MoveLayer.BURROW -> "潜地"
                                                        MoveLayer.GROUND -> "地面"
                                                    },
                                                    if (em.layer == MoveLayer.FLYING) Color(0xCC0284C7) else Color(0xAA334155),
                                                    AppColors.warmWhite,
                                                )
                                                SmallTag(
                                                    em.ccTierTag,
                                                    if (em.isFullCcImmune) Color(0xCCDC2626) else if (em.isZeroCcImmune) Color(0xCC16A34A) else Color(0xCCD97706),
                                                    AppColors.warmWhite,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xAA060A12))
                    .pointerInput(Unit) { detectTapGestures(onTap = {}) },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .width(620.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Brush.verticalGradient(listOf(Color(0xF61B2336), Color(0xFA101624))))
                        .border(1.4.dp, detailSpec.faction.color.copy(alpha = 0.75f), RoundedCornerShape(24.dp))
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${detailSpec.name} · 抗性与免控速查", modifier = Modifier.weight(1f), style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                        Button(onClick = { inspectedEnemyId = null }, size = ButtonDefaults.Small) { Text("关闭") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        PedestalShowcase(detailSpec.faction.color, 132.dp) {
                            AssetImage(detailSpec.assetPath, detailSpec.name, Modifier.size(110.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SmallTag(detailSpec.faction.displayName, detailSpec.faction.color, AppColors.darkInk)
                                SmallTag(detailSpec.tier.label, AppColors.rarityColor(if (detailSpec.tier == EnemyTier.BOSS) 7 else 5), AppColors.darkInk)
                                SmallTag(
                                    when (detailSpec.layer) {
                                        MoveLayer.FLYING -> "✈ 飞行免地面技"
                                        MoveLayer.BURROW -> "潜地近墙破土"
                                        MoveLayer.GROUND -> "地面单位"
                                    },
                                    Color(0x5538BDF8),
                                    AppColors.warmWhite,
                                )
                            }
                            Text("弱点属性：${detailSpec.weaknessLabel}", color = AppColors.success, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text("免疫/抗性：${detailSpec.immuneLabel}", color = if (detailSpec.immuneLabel == "无") AppColors.hintText else Color(0xFFFCA5A5), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(detailSpec.description, color = AppColors.mutedText, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                    }
                    EnemyControlTags(detailSpec, showTier = true)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EnemyControlTags(spec: EnemySpec, showTier: Boolean = false) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showTier) {
            SmallTag(
                spec.ccTierTag,
                if (spec.isFullCcImmune) AppColors.danger else if (spec.isZeroCcImmune) AppColors.success else AppColors.warning,
                if (spec.isFullCcImmune) AppColors.warmWhite else AppColors.darkInk,
            )
        }
        ControlType.entries.forEach { cc ->
            val immune = spec.isImmuneTo(cc)
            SmallTag(
                if (immune) "✕免${cc.label}" else "✓${cc.label}",
                if (immune) Color(0x55EF4444) else if (cc.isDeep) Color(0x5538BDF8) else Color(0x444ADE80),
                if (immune) Color(0xFFFCA5A5) else if (cc.isDeep) Color(0xFFE0F2FE) else Color(0xFFBBF7D0),
            )
        }
    }
}

@Composable
private fun InBattleEnemyCard(em: EnemySpec, modifier: Modifier, onInspect: () -> Unit) {
    val fc = em.faction.color
    val borderCol = when (em.tier) {
        EnemyTier.BOSS -> AppColors.rarityColor(7)
        EnemyTier.ELITE -> AppColors.rarityColor(5)
        EnemyTier.NORMAL -> fc.copy(alpha = 0.50f)
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xCC0E1524))
            .border(1.4.dp, borderCol, RoundedCornerShape(18.dp))
            .spatialClickable(onClick = onInspect)
            .padding(11.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SmallTag(
                    em.tier.label,
                    if (em.tier == EnemyTier.BOSS) AppColors.rarityColor(7) else if (em.tier == EnemyTier.ELITE) AppColors.rarityColor(5) else AppColors.pillDark,
                    if (em.tier == EnemyTier.NORMAL) AppColors.warmWhite else AppColors.darkInk,
                )
                SmallTag(
                    when (em.layer) {
                        MoveLayer.FLYING -> "✈飞行"
                        MoveLayer.BURROW -> "潜地"
                        MoveLayer.GROUND -> "地面"
                    },
                    if (em.layer == MoveLayer.FLYING) Color(0xCC0284C7) else Color(0xAA334155),
                    AppColors.warmWhite,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(Brush.radialGradient(listOf(fc.copy(alpha = 0.30f), Color(0xEE070A12)))),
                contentAlignment = Alignment.Center,
            ) {
                AssetImage(em.assetPath, em.name, Modifier.size(if (em.tier == EnemyTier.BOSS) 98.dp else if (em.tier == EnemyTier.ELITE) 88.dp else 76.dp))
            }
            Text(em.name, color = AppColors.warmWhite, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("弱点：${em.weaknessLabel}", color = AppColors.success, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "抗性：${em.immuneLabel}",
                color = if (em.immuneLabel == "无") AppColors.hintText else Color(0xFFFCA5A5),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            SmallTag(
                em.ccTierTag,
                if (em.isFullCcImmune) Color(0xCCDC2626) else if (em.isZeroCcImmune) Color(0xCC16A34A) else Color(0xCCD97706),
                AppColors.warmWhite,
            )
            // Compact control summary
            val immuneCcs = ControlType.entries.filter { em.isImmuneTo(it) }
            val ccText = when {
                em.isFullCcImmune -> "免疫普通控制，可深冻、恐惧"
                immuneCcs.isEmpty() -> "✓ 所有控制均有效"
                else -> "免疫：${immuneCcs.joinToString("/") { it.label }}"
            }
            Text(ccText, color = if (immuneCcs.isEmpty()) Color(0xFFBBF7D0) else Color(0xFFFCA5A5), fontSize = 10.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(em.description, color = AppColors.mutedText, fontSize = 10.sp, lineHeight = 13.5.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}
