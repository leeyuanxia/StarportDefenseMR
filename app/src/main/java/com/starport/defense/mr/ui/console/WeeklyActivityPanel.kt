package com.starport.defense.mr.ui.console

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text
import com.starport.defense.mr.domain.catalog.CollectionBoxes
import com.starport.defense.mr.domain.catalog.CollectionCopies
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.WeeklyActivity
import com.starport.defense.mr.domain.model.PlayerSaveState
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.components.AssetImage
import com.starport.defense.mr.ui.components.SmallTag
import com.starport.defense.mr.ui.components.TacticalCard
import com.starport.defense.mr.ui.theme.AppColors
import java.util.Locale

private val rewardShape = RoundedCornerShape(12.dp)

@Composable
internal fun WeeklyActivityPanel(
    state: StarportViewModel.UiState,
    vm: StarportViewModel,
    modifier: Modifier = Modifier,
) {
    val save = state.save
    val progress = WeeklyActivity.progress(save)
    val target = WeeklyActivity.TARGET
    val claimed = WeeklyActivity.claimed(save)
    val ready = WeeklyActivity.readyCount(save)
    val remaining = (target - progress).coerceAtLeast(0)
    val week = WeeklyActivity.weekOf(save.dailyForge.dayKey)
    val pending = save.dailyForge.pendingWeeks
    val prior = pending.keys.count { it < week }
    val tier = pending[week] ?: StarportCatalog.sideModeTier(save)
    val rarity = WeeklyActivity.gemRarity(tier, true)

    Row(modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        TacticalCard(Modifier.weight(0.46f).fillMaxHeight(), padding = 16.dp) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("本周活跃", Modifier.weight(1f), color = AppColors.warmWhite, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                Text("本地每周一 04:00 刷新", color = AppColors.hintText, fontSize = 13.sp)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$progress / $target", Modifier.weight(1f), fontSize = 27.sp,
                    color = AppColors.amberBright, fontWeight = FontWeight.ExtraBold)
                val status = when {
                    claimed -> "本周已领"
                    remaining == 0 -> "本周已达标"
                    else -> "还差 $remaining 活跃"
                }
                SmallTag(status, if (remaining == 0) AppColors.success else AppColors.shieldCyan)
            }
            Box(Modifier.fillMaxWidth().height(9.dp).clip(rewardShape).background(AppColors.segTrackBg)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((progress.toFloat() / target).coerceIn(0f, 1f))
                    .background(AppColors.keplerAmber))
            }
            Spacer(Modifier.height(10.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("每日活跃计入本周，满 $target 可领一次以下全部奖励。", color = AppColors.mutedText, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WeeklyPrize("先锋宝藏券", "${WeeklyActivity.TICKETS} 张", AppColors.shieldCyan)
                    WeeklyPrize("随机黄色城墙", "1 件", AppColors.amberBright)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WeeklyPrize("随机枪械碎片", "${WeeklyActivity.GUN_FRAGMENTS} 片", AppColors.elemWind)
                    WeeklyPrize("随机宝石 · T$tier", "${AppColors.rarityName(rarity)} ×1", AppColors.rarityColor(rarity))
                }
                Text("周宝石比每日宝石高一档。枪械全部集齐后，碎片转为等量洗练水。",
                    color = AppColors.mutedText, fontSize = 12.sp)
                if (prior > 0) {
                    Text("往周还有 $prior 份达标奖励，按各周达标时的阶位一并领取。", color = AppColors.amberBright, fontSize = 13.sp)
                }
                val legacy = save.dailyForge.legacyRounds
                if (legacy > 0) {
                    Text("旧版补领 $legacy 份，每份含 100 张宝藏券及 1 颗周奖励品级宝石。", color = AppColors.amberBright, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { vm.openDaily(2) }, modifier = Modifier.weight(1f).height(48.dp)) {
                    Text("前往每日活跃", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { vm.claimWeeklyActivity() },
                    enabled = ready > 0,
                    modifier = Modifier.weight(1.35f).height(48.dp),
                    colors = if (ready > 0) ButtonDefaults.buttonColors(
                        containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk,
                    ) else ButtonDefaults.buttonColors(),
                ) {
                    Text(when {
                        ready > 0 -> "一键领取 · $ready 项"
                        claimed -> "本周已领取"
                        else -> "本周未达标"
                    }, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        YellowWallPool(save, Modifier.weight(0.54f).fillMaxHeight())
    }
}

@Composable
private fun RowScope.WeeklyPrize(title: String, amount: String, tint: Color) {
    Column(Modifier.weight(1f).background(tint.copy(alpha = 0.11f), rewardShape)
        .border(1.dp, tint.copy(alpha = 0.32f), rewardShape).padding(horizontal = 13.dp, vertical = 8.dp)) {
        Text(title, color = AppColors.mutedText, fontSize = 12.sp)
        Text(amount, color = AppColors.warmWhite, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun YellowWallPool(save: PlayerSaveState, modifier: Modifier) {
    val pool = CollectionBoxes.yellowWalls
    val chance = String.format(Locale.ROOT, "%.2f%%", 100.0 / pool.size)
    TacticalCard(modifier, padding = 16.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("黄色城墙奖池", Modifier.weight(1f), color = AppColors.amberBright,
                fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text("每款概率 1/${pool.size}    ·    通用升星晶核 ${save.universalStarCores}",
                color = AppColors.hintText, fontSize = 12.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text("每份周奖随机获得 1 件，初始城墙和已满星城墙均参与抽取。", color = AppColors.mutedText, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            pool.chunked(3).forEach { walls ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    walls.forEach { wall ->
                        val stars = StarportCatalog.cosmeticStar(save, wall.id)
                        val copies = save.cosmeticCopies.getOrDefault(wall.id, 0)
                        val full = CollectionCopies.missing(save, wall) == 0
                        val status = when {
                            stars >= 5 -> "5★ 满星"
                            stars > 0 -> "$stars★  库存 $copies"
                            else -> "未解锁"
                        }
                        Row(Modifier.weight(1f).fillMaxHeight().background(Color(0x14FFFFFF), rewardShape)
                            .border(1.dp, AppColors.amberBright.copy(alpha = .24f), rewardShape)
                            .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AssetImage(wall.assetPath, wall.name, Modifier.size(54.dp))
                            Column(Modifier.weight(1f).padding(start = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(wall.name, color = AppColors.warmWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(status, fontSize = 12.sp, color = AppColors.mutedText)
                                Text(if (full) "$chance · 转晶核" else chance, fontSize = 11.sp,
                                    color = if (full) AppColors.shieldCyan else AppColors.amberBright, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    repeat(3 - walls.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("首次获得即解锁 1 星，重复整件可用于升星。集齐满星所需件数后，每多 1 件转为 1 个通用升星晶核。",
            color = AppColors.mutedText, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
