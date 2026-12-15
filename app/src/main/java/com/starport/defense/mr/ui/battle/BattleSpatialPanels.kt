package com.starport.defense.mr.ui.battle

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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.*
import com.starport.defense.mr.BuildConfig
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.SortieRoute
import com.starport.defense.mr.domain.model.BattleOverlay
import com.starport.defense.mr.domain.model.DraftOption
import com.starport.defense.mr.domain.model.ThreatHud
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.components.AssetImage
import com.starport.defense.mr.ui.components.ImmersionChip
import com.starport.defense.mr.ui.components.SmallTag
import com.starport.defense.mr.ui.components.spatialClickable
import com.starport.defense.mr.ui.theme.AppColors
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Top floating compact 2-tier status & utility capsule visible during Solo & 2P Co-op battle. */
@Composable
fun BattleTopCapsule(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val b = state.battle
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        // Tier 1: Compact Live Battle Telemetry Ribbon (~620dp wide — centered comfortably inside MR FOV!)
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Brush.verticalGradient(listOf(Color(0xEB1F2638), Color(0xF2121622))))
                .border(1.dp, Color(0x52FFFFFF), RoundedCornerShape(999.dp))
                .padding(horizontal = 13.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            AssetImage(
                "art/banners/app_icon.png",
                null,
                Modifier.size(24.dp).clip(CircleShape).border(1.2.dp, AppColors.keplerAmber, CircleShape),
            )
            Box(Modifier.size(7.dp).clip(CircleShape).background(AppColors.success))
            Text(b.stageName, style = PicoTheme.typography.titleSmall, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
            SmallTag("⏱ ${String.format("%02d:%02d", b.elapsedSec / 60, b.elapsedSec % 60)}", Color(0x660EA5E9), AppColors.warmWhite)
            SmallTag("波次 ${b.wave}/${b.maxWaves}", AppColors.pillDark, AppColors.warmWhite)
            if (b.nextMilestoneLabel.isNotBlank()) {
                SmallTag(b.nextMilestoneLabel, Color(0x66F59E0B), AppColors.amberBright)
            }
            val fieldStatus = when {
                b.nextWaveCountdown > 0 -> "下波 ${b.nextWaveCountdown}秒"
                b.queuedMinions > 0 -> "在场 ${b.activeEnemyCount} · 待出 ${b.queuedMinions}"
                else -> "在场 ${b.activeEnemyCount}"
            }
            SmallTag("$fieldStatus · 出怪 ${b.totalSpawnedMonsters}/${b.totalRunMonsters}", Color(0x55F2A93B), AppColors.warmWhite)
            if (b.isCoop) {
                SmallTag(
                    text = if (b.allyAiTakeover) "▲ 队友AI代打 (${b.allyReconnectSec}s)" else "✓ 队友 ${(b.allyHp * 100 / b.allyMaxHp.coerceAtLeast(1f)).roundToInt()}%",
                    background = if (b.allyAiTakeover) AppColors.warning else AppColors.success.copy(alpha = 0.45f),
                    foreground = if (b.allyAiTakeover) AppColors.darkInk else AppColors.warmWhite,
                    modifier = Modifier.spatialClickable { vm.toggleAllyAiDemo() },
                )
            }
        }

        // Tier 2: Compact Quick Spatial / Audio / Resistance-Codex Controls (~560dp wide, generous hit targets!)
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Brush.verticalGradient(listOf(Color(0xDD171D2C), Color(0xE80E121C))))
                .border(1.dp, Color(0x3DFFFFFF), RoundedCornerShape(999.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Button(
                onClick = { vm.nudgeTableHeight(-0.08f) },
                size = ButtonDefaults.Small,
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.pillDark, contentColor = AppColors.warmWhite),
            ) { Text("▼", fontSize = 13.5.sp, fontWeight = FontWeight.Bold) }
            Button(
                onClick = { vm.nudgeTableHeight(0.08f) },
                size = ButtonDefaults.Small,
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.pillDark, contentColor = AppColors.warmWhite),
            ) { Text("▲", fontSize = 13.5.sp, fontWeight = FontWeight.Bold) }
            Button(
                onClick = { vm.cycleTableScale() },
                size = ButtonDefaults.Small,
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.pillDark, contentColor = AppColors.warmWhite),
            ) { Text("${(state.save.tableScale * 100).roundToInt()}%", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
            Button(
                onClick = { vm.requestRecenter() },
                size = ButtonDefaults.Small,
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.pillDark, contentColor = AppColors.warmWhite),
            ) { Text("归位", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
            val locked = state.save.tableTransformLocked
            Button(
                onClick = { vm.toggleTableTransformLock() },
                size = ButtonDefaults.Small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (locked) Color(0xCC7F1D1D) else AppColors.pillDark,
                    contentColor = if (locked) Color(0xFFFDE047) else AppColors.warmWhite,
                ),
            ) { Text(if (locked) "🔒 已锁" else "🔓 锁定", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false) }
            ImmersionChip(state, vm)
            val audioOn = state.save.bgmEnabled || state.save.sfxEnabled
            Button(
                onClick = { vm.toggleAudioMute() },
                size = ButtonDefaults.Small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (audioOn) AppColors.pillDark else Color(0xCC521A24),
                    contentColor = if (audioOn) AppColors.warmWhite else Color(0xFFFCA5A5),
                ),
            ) { Text(if (audioOn) "🔊" else "🔇", fontSize = 12.5.sp, maxLines = 1, softWrap = false) }
            Button(
                onClick = { vm.setBriefInBattle(true) },
                size = ButtonDefaults.Small,
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.pillDark, contentColor = AppColors.warmWhite),
            ) { Text(if (state.briefOpenInBattle) "收起图鉴" else "抗性速查", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
        }

        if (b.threats.isNotEmpty()) {
            val slots = b.threats.size
            val width = when (slots) {
                1 -> 540.dp
                2 -> 486.dp
                else -> 330.dp
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                b.threats.forEach { target ->
                    key(target.id) {
                        val duplicate = b.threats.any { it.id != target.id && it.name == target.name }
                        ThreatBar(target, duplicate, slots >= 3, Modifier.width(width))
                    }
                }
            }
        }
    }
}

@Composable
private fun ThreatBar(target: ThreatHud, duplicate: Boolean, compact: Boolean, modifier: Modifier) {
    val accent = when {
        target.enraged -> AppColors.danger
        target.isBoss -> AppColors.factionVoid
        else -> AppColors.keplerAmber
    }
    val shape = RoundedCornerShape(13.dp)
    Column(
        modifier = modifier.clip(shape)
            .background(if (target.enraged) Color(0xEC2D0B12) else Color(0xEA121622))
            .border(1.5.dp, accent, shape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        val columns = if (compact) 4 else 6
        target.phaseText?.let { phase ->
            Text(
                phase, color = Color(0xFFFFDA8A), fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false,
            )
        }
        val statuses = target.debuffs
        for (start in statuses.indices step columns) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in start until minOf(start + columns, statuses.size)) {
                    val status = statuses[i]
                    val stacks = if (status.stacks > 0) "×${status.stacks}" else ""
                    val time = status.seconds?.let { "${it}s" } ?: "∞"
                    Text(
                        "${status.kind.label}$stacks $time",
                        color = Color(status.kind.tint), fontSize = 11.5.sp, lineHeight = 15.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val tier = if (target.isBoss) "BOSS" else "精英"
            Text(
                if (duplicate) "$tier #${target.id}" else tier, color = AppColors.amberBright,
                fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false,
            )
            Text(
                target.name, modifier = Modifier.widthIn(max = if (compact) 66.dp else 128.dp),
                color = AppColors.warmWhite, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            )
            LinearProgressIndicator(
                progress = { target.hpRatio },
                modifier = Modifier.weight(1f),
                height = LinearProgressDefaults.Regular,
                colors = LinearProgressDefaults.linearProgressColors(
                    backgroundColor = Color(0x44FFFFFF), indicatorColor = accent,
                ),
            )
            Text(
                "${(target.hpRatio * 100).roundToInt().coerceAtLeast(1)}%", color = AppColors.amberBright,
                fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
            )
            if (target.isBoss) {
                val left = target.enrageSeconds
                val clock = "${left / 60}:${(left % 60).toString().padStart(2, '0')}"
                Text(
                    if (target.enraged) "狂暴·可深控" else "狂暴 $clock",
                    color = if (target.enraged) Color(0xFFFFB1B1) else AppColors.amberBright,
                    fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

/** Upper combat controls stay by the wave indicator. Wall durability lives on the table. */
@Composable
fun BattleRampartHud(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val b = state.battle
    val xpRatio = (b.xp / b.xpNeed.coerceAtLeast(1f)).coerceIn(0f, 1f)
    val greyFilter = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Brush.verticalGradient(listOf(Color(0xF21B2130), Color(0xF7101420))))
            .border(1.1.dp, Color(0x58FFFFFF), RoundedCornerShape(999.dp))
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.width(236.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        b.level < 20 -> "LV.${b.level}/20 星能经验"
                        xpRatio < 1f -> "LV.20 · ${b.xp.toInt()}/${b.xpNeed.toInt()}"
                        else -> "LV.20 MAX · 满级"
                    },
                    fontSize = 10.sp,
                    color = if (b.level >= 20) AppColors.rarityColor(7) else AppColors.mutedText,
                    fontWeight = if (b.level >= 20) FontWeight.ExtraBold else FontWeight.Normal,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (b.gunBulletPathLabel.isNotBlank()) {
                        SmallTag(
                            text = b.gunBulletPathLabel,
                            background = b.gunElement.color.copy(alpha = 0.28f),
                            foreground = AppColors.warmWhite,
                        )
                    }
                    Text("击杀 ${b.kills}", fontSize = 10.sp, color = AppColors.amberBright, fontWeight = FontWeight.Bold)
                }
            }
            LinearProgressIndicator(
                progress = { xpRatio },
                modifier = Modifier.fillMaxWidth().height(3.5.dp),
                colors = LinearProgressDefaults.linearProgressColors(
                    backgroundColor = Color(0x28FFFFFF),
                    indicatorColor = AppColors.accentBlue,
                ),
            )
        }

        // Primary Pulse Rifle 30-Round Magazine / Reload + Infinite Firepower + Burst×Volley (max 3×4) + Pierce meter!
        val infFire = b.infiniteFirepowerSec > 0.05f
        val reloading = !infFire && b.gunReloadLeft > 0.01f
        val magProgress = when {
            infFire -> (b.infiniteFirepowerSec / 7.0f).coerceIn(0f, 1f)
            reloading -> (1f - b.gunReloadLeft / b.gunReloadDuration.coerceAtLeast(0.1f)).coerceIn(0f, 1f)
            else -> (b.gunAmmo.toFloat() / b.gunMagCapacity.coerceAtLeast(1)).coerceIn(0f, 1f)
        }
        Column(
            modifier = Modifier
                .width(126.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (infFire) Color(0xCC3B1D0A) else if (reloading) Color(0xCC2B1D0A) else Color(0xB80E1422))
                .border(1.1.dp, if (infFire) AppColors.rarityColor(7) else if (reloading) AppColors.warning else Color(0x45FFFFFF), RoundedCornerShape(14.dp))
                .padding(horizontal = 9.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when {
                        infFire -> "⚡无限火力 ${String.format("%.1f", b.infiniteFirepowerSec)}s"
                        reloading -> "🔄 换弹 ${String.format("%.1f", b.gunReloadLeft)}s"
                        else -> "弹匣 ${b.gunAmmo}/${b.gunMagCapacity}"
                    },
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (infFire) AppColors.rarityColor(7) else if (reloading) AppColors.amberBright else AppColors.warmWhite,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            LinearProgressIndicator(
                progress = { magProgress },
                modifier = Modifier.fillMaxWidth().height(4.dp),
                colors = LinearProgressDefaults.linearProgressColors(
                    backgroundColor = Color(0x30FFFFFF),
                    indicatorColor = if (infFire) AppColors.rarityColor(7) else if (reloading) AppColors.warning else b.gunElement.color,
                ),
            )
            Text(
                text = "连发${b.gunBurst}×齐射${b.gunVolley} · 穿${b.gunPierce}",
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                color = AppColors.mutedText,
                maxLines = 1,
                softWrap = false,
            )
        }

        // 4 glowing pill skill medallions (or 5 if overflowed via Special 4-Pick-2!)
        val visibleSlotCount = maxOf(4, b.skillSlots.size)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for (i in 0 until visibleSlotCount) {
                val sl = b.skillSlots.getOrNull(i)
                if (sl == null) {
                    Box(
                        modifier = Modifier
                            .width(86.dp)
                            .height(44.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x660B0F19))
                            .border(1.dp, Color(0x32FFFFFF), RoundedCornerShape(999.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("+ 待学习", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = AppColors.hintText)
                    }
                } else {
                    val onCd = sl.cooldownLeft > 0.08f
                    val cdRatio = if (onCd) (sl.cooldownLeft / sl.maxCooldown.coerceAtLeast(0.5f)).coerceIn(0f, 1f) else 0f
                    val borderCol = if (onCd) Color(0xFF4B5563) else sl.color
                    val pillBg = if (onCd) Color(0xD8151820) else Color(0xE20C111C)
                    Row(
                        modifier = Modifier
                            .height(46.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(pillBg)
                            .border(if (onCd) 1.2.dp else 1.7.dp, borderCol, RoundedCornerShape(999.dp))
                            .padding(start = 5.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        // Circular skill medallion with FULL GREYSCALE + sweeping radial grey cooldown curtain!
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF070A12))
                                .border(1.2.dp, borderCol, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            AssetImage(
                                assetPath = "art/skills/${sl.skillId}.png",
                                contentDescription = sl.name,
                                modifier = Modifier.size(28.dp).clip(CircleShape),
                                colorFilter = if (onCd) greyFilter else null,
                                alpha = if (onCd) 0.50f else 1f,
                            )
                            if (onCd) {
                                Canvas(Modifier.fillMaxSize()) {
                                    // Dark grey clock-wipe veil covering remaining CD fraction
                                    drawArc(
                                        color = Color(0xB8090C14),
                                        startAngle = -90f,
                                        sweepAngle = 360f * cdRatio,
                                        useCenter = true,
                                        topLeft = Offset.Zero,
                                        size = Size(size.width, size.height),
                                    )
                                    // Crisp light-grey outer sweep rim showing exact recovery progress
                                    drawArc(
                                        color = Color(0xCC94A3B8),
                                        startAngle = -90f,
                                        sweepAngle = 360f * (1f - cdRatio),
                                        useCenter = false,
                                        topLeft = Offset(1.5f, 1.5f),
                                        size = Size(size.width - 3f, size.height - 3f),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.6f),
                                    )
                                }
                                Text(
                                    text = "${String.format("%.1f", sl.cooldownLeft)}",
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Black,
                                    color = Color(0xFFF1F5F9),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        Column {
                            Text(
                                "${sl.name} Lv.${sl.level}",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (onCd) Color(0xFF94A3B8) else AppColors.warmWhite,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                text = if (onCd) "冷却 ${String.format("%.1f", sl.cooldownLeft)}s" else "就绪",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (onCd) Color(0xFF94A3B8) else AppColors.success,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }

        // 2P Co-op tactical signals
        if (b.isCoop) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("help_left" to "◀援左", "help_right" to "援右▶", "focus_boss" to "◎集火", "nice" to "★漂亮").forEach { (id, lbl) ->
                    ButtonChip(label = { Text(lbl, fontSize = 11.sp) }, onClick = { vm.sendCoopSignal(id) })
                }
            }
        }

        // Speed / Supply Pod Quick-Open / Heavy Mech drop / Pause using native PICO SpatialUI Button (native OS eye-gaze magnetic snap!)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (b.activeSupplyPodReady) {
                Button(
                    onClick = { vm.openPendingSupplyPod() },
                    size = ButtonDefaults.Regular,
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.rarityColor(7), contentColor = AppColors.amberInk),
                ) { Text("★ 开启空投舱", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false) }
            }
            Button(
                onClick = { vm.toggleSpeed() },
                size = ButtonDefaults.Regular,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (b.speedMultiplier == 2) AppColors.segActiveBg else Color(0x48FFFFFF),
                    contentColor = if (b.speedMultiplier == 2) AppColors.darkInk else AppColors.warmWhite,
                ),
            ) { Text("${b.speedMultiplier}× 倍速", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false) }

            if (!BuildConfig.OFFLINE_ONLY) {
                val mechReady = b.mechCharge >= 100f && b.mechActiveSec <= 0f
                val mechOn = b.mechActiveSec > 0f
                Button(
                    onClick = { vm.summonMech() },
                    enabled = mechReady,
                    size = ButtonDefaults.Regular,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = when {
                            mechOn -> Color(0xFF33528A)
                            mechReady -> AppColors.keplerAmber
                            else -> Color(0x552B3D60)
                        },
                        contentColor = if (mechReady) AppColors.amberInk else AppColors.warmWhite,
                    ),
                ) {
                    Text(
                        when {
                            mechOn -> "机甲作战 ${ceil(b.mechActiveSec).toInt()}s"
                            mechReady -> "★ 空降机甲"
                            else -> "机甲 ${b.mechCharge.toInt()}%"
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            Button(
                onClick = { vm.pauseBattle() },
                size = ButtonDefaults.Regular,
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.pillDark, contentColor = AppColors.warmWhite),
            ) { Text("⏸ 暂停", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false) }
        }
    }
}

/** Compact floating pill bar sitting above the 3 physically angled curved MR draft cards. */
@Composable
fun SpatialDraftHeader(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val b = state.battle
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xE80C1220), Color(0xE8171F33), Color(0xE80C1220))))
            .border(1.2.dp, Color(0x70FFFFFF), RoundedCornerShape(999.dp))
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SmallTag("LV.${b.level} 升级", AppColors.keplerAmber, AppColors.amberInk)
        val draftModeTxt = if (b.draftMode == com.starport.defense.mr.domain.model.DraftMode.SPECIAL_4_2) {
            "空间全息四选二（还可选 ${b.draftPicksLeft} 项）"
        } else {
            "空间全息三选一"
        }
        Text("$draftModeTxt · ${b.skillSlots.size}/4 技能槽 · ${b.gunBurst}连发×${b.gunVolley}齐射 · 穿${b.gunPierce}", style = PicoTheme.typography.titleSmall, color = AppColors.warmWhite, fontWeight = FontWeight.Bold)
        if (b.isCoop) {
            SmallTag("非阻塞 · ${b.coopDraftCountdownSec}s 自动装配", AppColors.accentBlue, AppColors.warmWhite)
        }
        Button(
            onClick = { vm.refreshDraftCards(b.draftOptions) },
            enabled = b.freeRefreshLeft > 0,
            size = ButtonDefaults.Min,
        ) { Text("↺ 免费刷新 (${b.freeRefreshLeft})") }
    }
}

/**
 * Single standalone floating translucent holographic skill card mounted onto its own
 * physically angled 3D AttachmentPanel (+18° / 0° / -18° curved MR arc).
 * NO dark backdrop blur, NO fake raycast line from viewer camera!
 */
@Composable
fun SpatialDraftCardPod(
    option: DraftOption?,
    index: Int,
    focused: Boolean,
    onPreview: () -> Unit,
    onPick: () -> Unit,
) {
    if (option == null) return
    val accent = option.color
    Box(
        modifier = Modifier
            .width(248.dp)
            .padding(top = 48.dp)
            .spatialClickable { if (focused) onPick() else onPreview() },
        contentAlignment = Alignment.TopCenter,
    ) {
        // Crisp zero-blur translucent neon holographic card (eliminates 4× live Gaussian blur GPU spikes!)
        val isEvo = option.isEvolution
        val isNew = option.isNewLearn
        val cardBorder = when {
            focused -> AppColors.warmWhite
            isEvo -> AppColors.rarityColor(7)
            isNew -> AppColors.success
            else -> accent.copy(alpha = 0.85f)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(228.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            accent.copy(alpha = if (isEvo) 0.44f else if (focused) 0.34f else 0.22f),
                            Color(0xEA0E1422),
                            Color(0xF2080C16),
                        )
                    )
                )
                .border(
                    width = if (focused || isEvo) 2.2.dp else 1.5.dp,
                    color = cardBorder,
                    shape = RoundedCornerShape(24.dp),
                )
                .padding(start = 16.dp, end = 16.dp, top = 52.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val skSpec = StarportCatalog.skillMap[option.skillId]
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallTag(option.tag, accent.copy(alpha = 0.88f), AppColors.darkInk)
                    if (skSpec != null) {
                        SmallTag(
                            if (skSpec.hitsFlying) "✈全空" else "地面",
                            if (skSpec.hitsFlying) Color(0x5538BDF8) else Color(0x66D97706),
                            AppColors.warmWhite,
                        )
                        SmallTag(
                            if (skSpec.isProjectile) "弹道" else "非弹道",
                            if (skSpec.isProjectile) Color(0x55F59E0B) else Color(0x558B5CF6),
                            AppColors.warmWhite,
                        )
                    }
                }
                Text(
                    text = option.title,
                    fontSize = 18.sp,
                    color = AppColors.warmWhite,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = option.description,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = AppColors.mutedText,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x72090D16))
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text("● 预览：${option.previewLabel}", color = AppColors.warmWhite, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Button(
                onClick = onPick,
                modifier = Modifier.fillMaxWidth(),
                size = ButtonDefaults.Regular,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isNew) AppColors.success else accent,
                    contentColor = AppColors.darkInk,
                ),
            ) {
                Text(
                    when {
                        isNew -> "★ 学习技能"
                        isEvo -> "✦ 高阶词条"
                        else -> "强化装配"
                    },
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // Pop-out circular glowing skill medallion with double elemental halo ring (`17-battle-draft-3choose1.png`!)
        Box(
            modifier = Modifier
                .offset(y = (-48).dp)
                .size(96.dp)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(accent.copy(alpha = 0.48f), Color.Transparent)))
                .border(1.2.dp, accent.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Color(0xCCFFFFFF), accent.copy(alpha = 0.50f), Color(0xDD0B101B))))
                    .border(2.2.dp, if (focused) AppColors.warmWhite else accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AssetImage("art/skills/${option.skillId}.png", option.title, Modifier.size(56.dp).clip(CircleShape))
            }
        }
    }
}

/** Physical Right-Grip Lock/Unlock SpatialUI pill mounted directly on the right tabletop handlebar. */
@Composable
fun GripLockPillButton(locked: Boolean, onToggle: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Button(
            onClick = onToggle,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            size = ButtonDefaults.Regular,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (locked) Color(0xF0B91C1C) else Color(0xE81C2434),
                contentColor = if (locked) Color(0xFFFDE047) else AppColors.warmWhite,
            ),
        ) {
            Text(
                text = if (locked) "🔒 已锁沙盘" else "🔓 锁定握把",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** Floating Boss Orbital Supply Airdrop multi-draw panel (fixed 760×430dp bounds + HUGE centered bottom CTA button!). */
@Composable
fun SpatialAirdropPanel(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val rewards = state.battle.airdropRewards
    val burstKey = remember(rewards) { rewards.joinToString(",") { it.id } }
    var stage by remember(burstKey) { mutableIntStateOf(0) } // 0 = pod burst shake, 1 = cards reveal
    val shakeAnim = remember(burstKey) { Animatable(0f) }
    val popAnim = remember(burstKey) { Animatable(0.65f) }
    val inf = rememberInfiniteTransition(label = "airdrop_rays")
    val rayAngle by inf.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(7500, easing = LinearEasing), RepeatMode.Restart),
        label = "airdrop_rot",
    )

    LaunchedEffect(burstKey) {
        stage = 0
        shakeAnim.snapTo(0f)
        shakeAnim.animateTo(1f, tween(420, easing = LinearEasing))
        stage = 1
        popAnim.snapTo(0.65f)
        popAnim.animateTo(1f, tween(280, easing = FastOutSlowInEasing))
    }

    val hasEvo = rewards.any { it.isEvolution || it.isNewLearn }
    val primaryGlow = if (hasEvo) Color(0xFFFACC15) else AppColors.keplerAmber

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(30.dp))
            .background(Color(0xE60D1220))
            .border(2.dp, primaryGlow.copy(alpha = 0.85f), RoundedCornerShape(30.dp))
            .padding(horizontal = 20.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Rotating golden sunburst god-rays cleanly contained inside fixed panel bounds
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.46f
            val maxR = size.width * 0.48f
            val beamCnt = 12
            val rotRad = rayAngle * (PI.toFloat() / 180f)
            for (i in 0 until beamCnt) {
                val a0 = rotRad + (i.toFloat() / beamCnt) * (PI.toFloat() * 2f)
                val a1 = a0 + 0.14f
                val path = Path().apply {
                    moveTo(cx, cy)
                    lineTo(cx + cos(a0) * maxR, cy + sin(a0) * maxR)
                    lineTo(cx + cos(a1) * maxR, cy + sin(a1) * maxR)
                    close()
                }
                drawPath(path, color = primaryGlow.copy(alpha = if (stage == 0) 0.22f else 0.12f))
            }
        }

        if (stage == 0) {
            val t = shakeAnim.value
            val amp = 14f * t
            val dx = sin(t * 42f) * amp
            val rot = cos(t * 36f) * (10f * t)
            val sc = 1f + t * 0.24f
            Column(
                modifier = Modifier.spatialClickable { stage = 1 },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SmallTag("★ 轨道空投舱解封中…", primaryGlow, AppColors.amberInk)
                AssetImage(
                    "art/props/airdrop_pod.png",
                    "空投补给舱",
                    Modifier.size(124.dp).graphicsLayer {
                        translationX = dx
                        rotationZ = rot
                        scaleX = sc
                        scaleY = sc
                    },
                )
                Text("金光充能爆发！", color = Color(0xFFFDE047), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Top centered banner
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xEB18140C))
                        .border(1.4.dp, primaryGlow, RoundedCornerShape(999.dp))
                        .padding(horizontal = 18.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SmallTag(
                        if (rewards.size >= 5) "♛ 超级五连轮盘暴击！" else if (rewards.size >= 3) "★ 三连轮盘爆发" else "★ 传说空投舱已展开",
                        primaryGlow,
                        AppColors.amberInk,
                    )
                    Text(
                        "星舰空投轮盘 · 已自动装配 ${rewards.size} 项强化",
                        style = PicoTheme.typography.titleSmall,
                        color = AppColors.warmWhite,
                        fontWeight = FontWeight.Bold,
                    )
                }

                // Middle centered reward card strip (1..5 cards cleanly inside 720dp!)
                val compact = rewards.size >= 4
                Row(
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.graphicsLayer {
                        val s = popAnim.value
                        scaleX = s
                        scaleY = s
                        alpha = s.coerceIn(0f, 1f)
                    },
                ) {
                    rewards.forEach { opt ->
                        val cardGold = opt.isEvolution || opt.isNewLearn
                        Column(
                            modifier = Modifier
                                .width(if (compact) 134.dp else 200.dp)
                                .clip(RoundedCornerShape(if (compact) 18.dp else 22.dp))
                                .background(Brush.verticalGradient(listOf((if (cardGold) primaryGlow else opt.color).copy(alpha = 0.36f), Color(0xEB0E1422))))
                                .border(2.dp, if (cardGold) primaryGlow else opt.color, RoundedCornerShape(if (compact) 18.dp else 22.dp))
                                .padding(if (compact) 10.dp else 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp),
                        ) {
                            AssetImage("art/skills/${opt.skillId}.png", opt.title, Modifier.size(if (compact) 46.dp else 56.dp))
                            SmallTag(opt.tag, opt.color, AppColors.darkInk)
                            Text(opt.title, style = PicoTheme.typography.titleSmall, color = AppColors.warmWhite, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            SmallTag("✦ 已激活", Color(0x447EE04A), AppColors.warmWhite)
                        }
                    }
                }

                // HUGE unobstructed centered bottom CTA button — effortless gaze-pinch / ray / direct poke!
                Button(
                    onClick = { vm.claimAirdrop(rewards) },
                    modifier = Modifier.width(360.dp).height(58.dp),
                    size = ButtonDefaults.Regular,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.keplerAmber,
                        contentColor = AppColors.amberInk,
                    ),
                ) {
                    Text(
                        "★ 全部收下并继续战斗",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/** Lightweight unblurred spatial plaque for Pause, inline Retreat Confirm (Stage-safe!), and DPS Result. */
@Composable
fun BattleOverlayPlaque(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val b = state.battle
    Column(
        modifier = Modifier
            .width(640.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Color(0xEE0D1322))
            .border(1.3.dp, Color(0x62FFFFFF), RoundedCornerShape(28.dp))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when (b.overlay) {
            BattleOverlay.PAUSED -> {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("防线已暂停", style = PicoTheme.typography.headlineMedium, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                    SmallTag("${b.stageName} · 波次 ${b.wave}/${b.maxWaves}", AppColors.pillDark, AppColors.warmWhite)
                }
                Text("本局已装配词条（共 ${b.selectedAffixes.size} 项）：", color = AppColors.mutedText, fontSize = 12.5.sp)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    b.selectedAffixes.takeLast(6).chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { ax -> SmallTag(ax, Color(0x30FFFFFF), AppColors.warmWhite) }
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Button(
                        onClick = { vm.requestRetreat() },
                        size = ButtonDefaults.Regular,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger, contentColor = AppColors.warmWhite),
                    ) { Text("撤退防线") }
                    if (state.activePractice) {
                        val goal = SortieRoute.goal(state.activeBattleMode)
                        Button(onClick = { vm.finishTraining() }, enabled = b.wave >= goal, size = ButtonDefaults.Small) {
                            Text(if (b.wave >= goal) "结束练习 · 基础奖" else "练习第 ${goal} 波可结算", fontSize = 12.sp)
                        }
                    }
                    Button(
                        onClick = { vm.resumeBattle() },
                        size = ButtonDefaults.Regular,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                    ) { Text("继续防守") }
                }
            }

            BattleOverlay.RETREAT_CONFIRM -> {
                SmallTag("⚠ 高风险二次确认", AppColors.danger, AppColors.warmWhite)
                Text("确认撤退防线？", style = PicoTheme.typography.headlineMedium, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                Text(
                    if (BuildConfig.OFFLINE_ONLY) "撤退将放弃本局当前波次进度（不扣任何资源），已获得的局外养成不受影响。"
                    else "撤退将立即放弃本局已消耗体力与未结算波次进度，已获得的局外养成不受影响。",
                    color = AppColors.mutedText,
                    style = PicoTheme.typography.bodyMediumMultiline,
                )
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { vm.cancelRetreat() }, size = ButtonDefaults.Regular) { Text("继续防守") }
                    Spacer(Modifier.width(12.dp))
                    Button(
                        onClick = { vm.confirmRetreat() },
                        size = ButtonDefaults.Regular,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger, contentColor = AppColors.warmWhite),
                    ) { Text("确认撤退") }
                }
            }

            BattleOverlay.RESULT -> {
                val res = b.result ?: return
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(if (res.victory) "防线守卫成功" else "防线失守", style = PicoTheme.typography.headlineLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                        Text("${res.stageName} · 剩余防线 ${res.hpPercent}% · 击杀 ${res.kills} · 用时 ${res.durationSec}s", color = AppColors.mutedText, fontSize = 12.5.sp)
                    }
                    SmallTag(
                        text = if (res.victory) "${"★".repeat(res.stars)}${"☆".repeat(3 - res.stars)} ${if (res.stars == 3) "完美三星" else "通关"}" else if (state.activePractice && vm.simulation.trainingSettlement) "练习结算" else "✕ 挑战失败",
                        background = if (res.victory) AppColors.rarityColor(7) else AppColors.danger,
                        foreground = if (res.victory) AppColors.amberInk else AppColors.warmWhite,
                    )
                }
                HorizontalDivider()
                val shares = remember(res.dpsBreakdown) { damageShares(res.dpsBreakdown) }
                val status = when {
                    BuildConfig.OFFLINE_ONLY -> "本地双备份"
                    res.serverValidated -> "已通过服务端校验"
                    else -> "已写入本地存档"
                }
                val remaining = if (shares.remaining > 0f) " · 其他 ${(shares.remaining * 100).roundToInt()}%" else ""
                Text("本局伤害占比 · 前四项$remaining · $status", color = AppColors.hintText, fontSize = 11.5.sp)
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    shares.leaders.forEach { (sid, dmg, fraction) ->
                        val label = when (sid) {
                            "mech" -> "重型机甲"
                            "merc_left" -> "左翼佣兵"
                            "merc_right" -> "右翼佣兵"
                            "wall_reflect" -> "城墙反射"
                            "wall_counter" -> "城墙反击"
                            "wall_mine" -> "城墙地雷"
                            "wall_bleed" -> "城墙流血"
                            "wall_grinder" -> "城墙绞杀"
                            else -> StarportCatalog.skillMap[sid]?.name ?: sid
                        }
                        val icon = when (sid) {
                            "mech" -> "art/heroes/${state.save.mechId}.png"
                            "merc_left" -> "art/heroes/${state.save.mercLeftId}.png"
                            "merc_right" -> "art/heroes/${state.save.mercRightId}.png"
                            else -> StarportCatalog.skillMap[sid]?.assetPath ?: "art/skills/wall.png"
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AssetImage(icon, label, Modifier.size(22.dp))
                            Text(label, Modifier.width(106.dp), color = AppColors.warmWhite, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier.weight(1f),
                                colors = LinearProgressDefaults.linearProgressColors(backgroundColor = Color(0x2EFFFFFF), indicatorColor = AppColors.keplerAmber),
                            )
                            Text("${formatDamage(dmg)} (${(fraction * 100f).roundToInt()}%)", Modifier.width(108.dp), color = AppColors.warmWhite, fontSize = 11.5.sp, textAlign = TextAlign.End)
                        }
                    }
                }
                if (res.diagnosis.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (res.victory) Color(0x284ADE80) else Color(0x32F59E0B))
                            .border(1.dp, if (res.victory) AppColors.success else AppColors.keplerAmber, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(res.diagnosis, color = AppColors.warmWhite, fontSize = 11.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                HorizontalDivider()
                val payout = state.battlePayout
                val diamonds = payout?.diamonds ?: res.rewardDiamonds
                val potions = payout?.potions ?: res.rewardPotions
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (res.rewardGold > 0) SmallTag("🪙 星币 +${res.rewardGold}", AppColors.keplerAmber, AppColors.amberInk)
                        if (diamonds > 0) SmallTag("💎 星钻 +$diamonds", AppColors.accentBlue, AppColors.warmWhite)
                        if (potions > 0) SmallTag("💧 洗练水 ×$potions", AppColors.shieldCyan, AppColors.darkInk)
                        if ((payout?.gems ?: res.rewardGems) > 0) SmallTag("❖ 宝石 ×${payout?.gems ?: res.rewardGems}", AppColors.rarityColor(4), AppColors.warmWhite)
                    }
                    if (payout != null) {
                        Text(payout.details, color = AppColors.mutedText, fontSize = 11.5.sp)
                        if (payout.skillFragments.isNotEmpty()) {
                            val earned = payout.skillFragments.entries.joinToString(" · ") { (id, count) ->
                                "${StarportCatalog.skillMap[id]?.name ?: id} +$count"
                            }
                            Text("技能碎片  $earned", color = AppColors.amberBright, fontSize = 11.5.sp, lineHeight = 15.sp)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (!res.isCoop) {
                        Button(onClick = { vm.returnHomeFromResult(); vm.openDaily() }, size = ButtonDefaults.Small) {
                            Text("每日活跃", fontSize = 12.sp)
                        }
                        Spacer(Modifier.width(8.dp))
                        if (!res.victory && !state.activePractice) {
                            Button(onClick = { vm.returnHomeFromResult(); vm.openSortie(com.starport.defense.mr.domain.model.SortieMode.TRIAL, true) }, size = ButtonDefaults.Small) {
                                Text("试炼练习", fontSize = 12.sp)
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                    }
                    Button(onClick = { vm.returnHomeFromResult() }, size = ButtonDefaults.Regular) { Text("返回指挥台") }
                    Spacer(Modifier.width(12.dp))
                    Button(
                        onClick = { vm.startBattle(res.isCoop) },
                        size = ButtonDefaults.Regular,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                    ) { Text("再来一局") }
                }
            }

            else -> Unit
        }
    }
}
