package com.starport.defense.mr.ui.console

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text
import com.starport.defense.mr.domain.catalog.FreePacks
import com.starport.defense.mr.domain.model.FreePack
import com.starport.defense.mr.ui.components.AssetImage
import com.starport.defense.mr.ui.components.PedestalShowcase
import com.starport.defense.mr.ui.components.SmallTag
import com.starport.defense.mr.ui.components.TacticalCard
import com.starport.defense.mr.ui.theme.AppColors

@Composable
internal fun FreePacksPanel(
    status: FreePacks.Availability,
    onClaim: (FreePack) -> Unit,
    modifier: Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            if (status.clockBehind) "设备日期早于存档记录，请校准本地时间后再领取。"
            else "每种礼包每期可免费领取一次，按设备本地时间刷新。未领取的礼包不会累积。",
            color = if (status.clockBehind) AppColors.warning else AppColors.hintText,
            fontSize = 13.sp,
        )
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            FreePack.entries.forEach { pack ->
                val (accent, art) = when (pack) {
                    FreePack.DAILY -> AppColors.elemIce to "art/chests/gear.png"
                    FreePack.WEEKLY -> AppColors.elemElectric to "art/chests/gem.png"
                    FreePack.MONTHLY -> AppColors.amberBright to "art/chests/skin.png"
                }
                val ready = pack in status.ready
                TacticalCard(Modifier.weight(1f).fillMaxHeight(), padding = 18.dp, borderColor = accent.copy(alpha = 0.5f)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(pack.title, modifier = Modifier.weight(1f), color = AppColors.warmWhite, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        SmallTag("${pack.resets} 04:00 刷新", accent.copy(alpha = 0.14f), accent)
                    }
                    Spacer(Modifier.height(12.dp))
                    PedestalShowcase(accent, 122.dp) {
                        AssetImage(art, pack.title, Modifier.size(106.dp), alpha = if (ready) 1f else 0.52f)
                    }
                    Column(
                        Modifier.weight(1f).padding(horizontal = 8.dp),
                        verticalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        PackAmount("星钻", pack.diamonds, accent)
                        PackAmount("洗练水", pack.potions, accent)
                        PackAmount("锻造石", pack.forgeStones, accent)
                    }
                    Button(
                        onClick = { onClaim(pack) },
                        enabled = ready,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = AppColors.darkInk),
                    ) {
                        Text(when {
                            status.clockBehind -> "请检查设备日期"
                            ready -> "免费领取"
                            else -> "本期已领取"
                        }, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PackAmount(label: String, amount: Int, color: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 14.sp, color = AppColors.warmWhite)
        Text("× $amount", fontSize = 15.sp, color = color, fontWeight = FontWeight.Bold)
    }
}
