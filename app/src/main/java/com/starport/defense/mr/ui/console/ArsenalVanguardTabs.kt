package com.starport.defense.mr.ui.console

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.*
import com.starport.defense.mr.BuildConfig
import com.starport.defense.mr.domain.catalog.CollectionBoxes
import com.starport.defense.mr.domain.catalog.CollectionCopies
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.WallCatalog
import com.starport.defense.mr.domain.catalog.WeeklyActivity
import com.starport.defense.mr.domain.catalog.StarportSkillData
import com.starport.defense.mr.domain.engine.RewardRules
import com.starport.defense.mr.domain.model.ConsoleTab
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.CosmeticItem
import com.starport.defense.mr.domain.model.PlayerSaveState
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.components.AssetImage
import com.starport.defense.mr.ui.components.FrostedPillChip
import com.starport.defense.mr.ui.components.FrostedSegmentBar
import com.starport.defense.mr.ui.components.PedestalShowcase
import com.starport.defense.mr.ui.components.SmallTag
import com.starport.defense.mr.ui.components.TacticalCard
import com.starport.defense.mr.ui.components.spatialClickable
import com.starport.defense.mr.ui.theme.AppColors

@Composable
fun ArsenalTab(state: StarportViewModel.UiState, vm: StarportViewModel) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            FrostedSegmentBar(
                options = listOf("基础技能 (14)", "星港城墙与基地防线"),
                selectedIndex = state.arsenalSub,
                onSelect = { vm.selectArsenalSub(it) },
            )
            if (state.arsenalSub == 0) {
                val unlockedActives = StarportCatalog.unlockedActiveSkills(state.save.commanderLevel)
                val nextLock = StarportCatalog.skills
                    .filter { it.id != "gun" && it.unlockLevel > state.save.commanderLevel }
                    .minByOrNull { it.unlockLevel }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallTag(
                        if (nextLock != null) "指挥官 Lv.${state.save.commanderLevel} · 已解锁 ${unlockedActives.size}/13（Lv.${nextLock.unlockLevel}解锁${nextLock.name.take(4)}）"
                        else "指挥官 Lv.${state.save.commanderLevel} · 全部 13 基础技能已解锁",
                        Color(0x44F2A93B),
                        AppColors.amberBright,
                    )
                    FrostedPillChip("全部", selected = state.skillElemFilter == null, onClick = { vm.setSkillElemFilter(null) })
                    ElementType.entries.forEach { em ->
                        FrostedPillChip(em.displayName, selected = state.skillElemFilter == em, onClick = { vm.setSkillElemFilter(em) })
                    }
                }
            }
        }

        if (state.arsenalSub == 0) {
            val filtered = StarportCatalog.skills.filter { state.skillElemFilter == null || it.element == state.skillElemFilter }
            val active = StarportCatalog.skillMap[state.selectedSkillId] ?: filtered.firstOrNull() ?: StarportCatalog.skills.first()
            val activeUnlocked = StarportCatalog.isSkillUnlocked(state.save.commanderLevel, active.id)
            val lv = state.save.skillLevels[active.id] ?: 0
            val goldCost = StarportCatalog.skillUpgradeGoldCost(lv)
            val manualCost = StarportCatalog.skillUpgradeManualCost(lv)
            val fragments = state.save.skillFragments[active.id] ?: 0
            val fragmentCost = StarportCatalog.skillUpgradeFragmentCost(lv)
            val canUpgrade = StarportCatalog.canUpgradeSkill(state.save, active.id)

            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                // 3×3 sleek circular-icon skill grid with clear meta commander-level unlock gates!
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.weight(0.46f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filtered, key = { it.id }) { sk ->
                        val sel = sk.id == active.id
                        val skUnlocked = StarportCatalog.isSkillUnlocked(state.save.commanderLevel, sk.id)
                        val skLv = state.save.skillLevels[sk.id] ?: 0
                        val stock = state.save.skillFragments[sk.id] ?: 0
                        val needed = StarportCatalog.skillUpgradeFragmentCost(skLv)
                        val ready = StarportCatalog.canUpgradeSkill(state.save, sk.id)
                        val lockGrey = if (!skUnlocked) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null
                        Column(
                            modifier = Modifier
                                .height(114.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    Brush.verticalGradient(
                                        when {
                                            sel -> listOf(sk.element.color.copy(alpha = if (skUnlocked) 0.24f else 0.14f), Color(0xE0141822))
                                            !skUnlocked -> listOf(Color(0x9610131C), Color(0xCC090B12))
                                            else -> listOf(Color(0xD81C2230), Color(0xE4121620))
                                        }
                                    )
                                )
                                .border(
                                    if (sel) 1.8.dp else 1.dp,
                                    if (sel) sk.element.color else if (skUnlocked) Color(0x28FFFFFF) else Color(0x16FFFFFF),
                                    RoundedCornerShape(16.dp),
                                )
                                .spatialClickable { vm.selectSkill(sk.id) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xEE090D16))
                                    .border(1.8.dp, if (skUnlocked) sk.element.color.copy(alpha = 0.85f) else Color(0x38FFFFFF), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                AssetImage(
                                    sk.assetPath,
                                    sk.name,
                                    Modifier.size(38.dp).clip(CircleShape),
                                    colorFilter = lockGrey,
                                    alpha = if (skUnlocked) 1f else 0.34f,
                                )
                                if (!skUnlocked) {
                                    Text("🔒", fontSize = 16.sp)
                                }
                            }
                            Text(sk.name, color = if (skUnlocked) AppColors.warmWhite else AppColors.hintText.copy(alpha = 0.65f), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                if (skUnlocked) {
                                    Text("Lv.$skLv", color = if (skLv > 0) sk.element.color else AppColors.hintText, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(
                                        if (skLv >= 31) "已满级" else "碎片 $stock/$needed",
                                        color = if (ready) AppColors.success else AppColors.mutedText,
                                        fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                } else {
                                    Text("🔒 玩家 Lv.${sk.unlockLevel}", color = AppColors.warning, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }

                // Right skill detail card calibrated to `08-arsenal-skills-15.png`
                TacticalCard(Modifier.weight(0.54f).fillMaxHeight(), padding = 18.dp) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Box(
                                    modifier = Modifier
                                        .size(66.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xEE090D16))
                                        .border(2.2.dp, active.element.color, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AssetImage(active.assetPath, active.name, Modifier.size(52.dp).clip(CircleShape))
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(active.name, fontSize = 21.sp, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                                    Text("冷却 ${active.baseCooldown}s ｜ 倍率 ${active.coeffLabel} ｜ ${active.deliveryLabel} ｜ ${active.targetLayerLabel}", color = AppColors.hintText, fontSize = 11.5.sp)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                SmallTag(
                                    active.deliveryLabel,
                                    if (active.isProjectile) Color(0xFFD97706) else Color(0xFF7C3AED),
                                    AppColors.warmWhite,
                                )
                                SmallTag(
                                    if (active.hitsFlying) "✈ 全空" else "地面技能",
                                    if (active.hitsFlying) Color(0xFF0EA5E9) else Color(0xFFD97706),
                                    AppColors.warmWhite,
                                )
                                SmallTag(
                                    if (activeUnlocked) "${active.element.displayName}系 · Lv.$lv/31" else "🔒 指挥官 Lv.${active.unlockLevel} 解锁",
                                    if (activeUnlocked) active.element.color else AppColors.warning,
                                    AppColors.darkInk,
                                )
                            }
                        }

                        Text(active.description, color = AppColors.mutedText, fontSize = 12.5.sp)
                        if (!activeUnlocked) {
                            val needGap = (active.unlockLevel - state.save.commanderLevel).coerceAtLeast(1)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0x38F59E0B))
                                    .border(1.dp, AppColors.warning, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "🔒 尚未解锁：需玩家等级达到 Lv.${active.unlockLevel}（通关或击杀提升等级，还差 $needGap 级）",
                                    color = AppColors.amberBright,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                        }

                        // Single-skill pure upgrade tree summary (ZERO super-weapon / skill-fusion system in Free Edition!)
                        // The three follow-ups to elemental conversions live in the battle draft.
                        val dagCount = StarportSkillData.entriesBySkill[active.id].orEmpty().size +
                            if (active.id == "gun") 3 else 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0x40262018))
                                .border(1.dp, AppColors.keplerAmber.copy(alpha = 0.48f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AssetImage(active.assetPath, null, Modifier.size(26.dp).clip(CircleShape))
                            SmallTag(active.deliveryLabel, Color(0x3838BDF8), AppColors.warmWhite)
                            SmallTag(active.targetLayerLabel, Color(0x384ADE80), AppColors.warmWhite)
                            Text(
                                "局内强化 $dagCount 项 · 碎片来自战斗、巡逻和每日任务",
                                color = AppColors.amberBright,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        // Lv.6..31 milestones (clean card rows with neon green border when unlocked!)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            active.milestones.chunked(4).forEach { rowMs ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    rowMs.forEach { (reqLv, label) ->
                                        val unlocked = lv >= reqLv
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (unlocked) Color(0x304ADE80) else Color(0x16FFFFFF))
                                                .border(1.dp, if (unlocked) AppColors.success else Color(0x22FFFFFF), RoundedCornerShape(10.dp))
                                                .padding(horizontal = 9.dp, vertical = 7.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text("Lv.$reqLv", fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, color = if (unlocked) AppColors.success else AppColors.warmWhite.copy(alpha = 0.78f))
                                            Text(label, fontSize = 10.sp, color = if (unlocked) AppColors.warmWhite else AppColors.hintText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }

                        // The selected skill owns this balance. Other skill shards cannot pay its cost.
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                when {
                                    !activeUnlocked -> Text("解锁后才会掉落专属碎片", color = AppColors.hintText, fontSize = 12.sp)
                                    lv >= 31 -> Text("已满级 · 剩余专属碎片 $fragments", color = AppColors.success, fontSize = 12.sp)
                                    else -> {
                                        val enough = fragments >= fragmentCost
                                        Text(
                                            "${active.name}碎片  $fragments / $fragmentCost",
                                            color = if (enough) AppColors.success else AppColors.amberBright,
                                            fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1,
                                        )
                                        LinearProgressIndicator(
                                            progress = { (fragments.toFloat() / fragmentCost.coerceAtLeast(1)).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth().height(5.dp),
                                            colors = LinearProgressDefaults.linearProgressColors(
                                                backgroundColor = Color(0x28FFFFFF),
                                                indicatorColor = if (enough) AppColors.success else AppColors.keplerAmber,
                                            ),
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Text("手册 ${state.save.manuals}/$manualCost", color = if (state.save.manuals < manualCost) AppColors.warning else AppColors.mutedText, fontSize = 11.sp)
                                            Text("星币 ${String.format("%,d", goldCost)}", color = if (state.save.gold < goldCost) AppColors.warning else AppColors.mutedText, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                            if (active.id == "gun") {
                                val resLv = state.save.gunResearchLevel
                                val resPct = StarportCatalog.gunResearchBonus(resLv) * 100f
                                Button(
                                    onClick = { vm.upgradeGunResearch() },
                                    enabled = resLv < 150,
                                    size = ButtonDefaults.Small,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xCC1E3A5F), contentColor = AppColors.shieldCyan),
                                ) {
                                    Text("研发Lv.$resLv (+${String.format("%.2f", resPct)}%)", maxLines = 1, softWrap = false)
                                }
                            }
                            Button(
                                onClick = { vm.upgradeSelectedSkill() },
                                enabled = canUpgrade,
                                size = ButtonDefaults.Regular,
                                colors = if (canUpgrade) ButtonDefaults.buttonColors(
                                    containerColor = AppColors.keplerAmber,
                                    contentColor = AppColors.amberInk,
                                ) else ButtonDefaults.buttonColors(),
                            ) {
                                Text(
                                    when {
                                        !activeUnlocked -> "🔒 Lv.${active.unlockLevel} 解锁"
                                        lv >= 31 -> "已满级"
                                        fragments < fragmentCost -> "缺 ${fragmentCost - fragments} 碎片"
                                        state.save.manuals < manualCost -> "手册不足"
                                        state.save.gold < goldCost -> "星币不足"
                                        else -> "升至 Lv.${lv + 1}"
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            val bon = StarportCatalog.computeBonuses(state.save)
            val wallHp = bon.wallMaxHp
            val goldCost = StarportCatalog.wallUpgradeGoldCost(state.save.wallLevel)
            val matCost = StarportCatalog.wallUpgradeMatCost(state.save.wallLevel)
            val wallSkin = StarportCatalog.wallSkin(state.save.wallSkinId)
            val wallStars = StarportCatalog.activeWallStars(state.save)
            val walls = wallStars.keys.map(StarportCatalog::wallSkin)
            val regular = walls.filterNot { it.isPrismatic }
            val prism = walls.firstOrNull { it.isPrismatic }
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TacticalCard(Modifier.weight(0.44f).fillMaxHeight(), padding = 14.dp) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("星港装甲城墙 · Lv.${state.save.wallLevel}/108", style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                            SmallTag("🧱 耗材 ${state.save.wallMaterials}", AppColors.keplerAmber.copy(alpha = 0.25f), AppColors.amberBright)
                        }
                        PedestalShowcase(wallSkin.accentColor, 120.dp) {
                            AssetImage(wallSkin.assetPath, "城墙3D展示", Modifier.size(112.dp))
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("防线耐久上限：${String.format("%,d", wallHp)} ｜ 免疫：${bon.wallBlocks70}(70%)+${bon.wallBlocks60}(60%)", color = AppColors.success, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            Text("固定减伤 -${bon.flatWallDr} ｜ 基地防线被动 Lv.${bon.defenseSkillLevel}/108（已解锁 ${StarportCatalog.defenseSkills.count { bon.defenseSkillLevel >= it.unlockLevel }}/12）", color = AppColors.shieldCyan, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                            Text("穿戴 · ${wallSkin.name}   ｜   炫彩 ${prism?.name ?: "未装配"}", color = AppColors.mutedText, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("普通 ${regular.size}/3   " + regular.joinToString("   ") { "${it.name} ${wallStars[it.id]}★" }, color = AppColors.amberBright, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    vm.selectTab(ConsoleTab.VANGUARD)
                                    vm.selectVanguardSub(CosmeticCategory.WALL)
                                },
                                size = ButtonDefaults.Small,
                                modifier = Modifier.weight(0.85f),
                            ) { Text("城墙皮肤", maxLines = 1, softWrap = false) }
                            Button(
                                onClick = { vm.upgradeWall() },
                                enabled = state.save.wallLevel < 108,
                                size = ButtonDefaults.Small,
                                modifier = Modifier.weight(1.25f),
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                            ) { Text(if (state.save.wallLevel < 108) "加固 (${goldCost}🪙+${matCost}🧱)" else "已满级", maxLines = 1, softWrap = false) }
                        }
                    }
                }
                Column(Modifier.weight(0.56f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    StarportCatalog.wallMechanisms.forEach { mech ->
                        val unlocked = state.save.wallLevel >= mech.unlockWallLevel
                        val curLv = state.save.wallMechLevels[mech.id] ?: 0
                        val mMat = StarportCatalog.wallMechUpgradeMatCost(curLv)
                        TacticalCard(
                            Modifier.fillMaxWidth().weight(0.76f),
                            padding = 9.dp,
                            borderColor = when {
                                curLv > 0 -> AppColors.shieldCyan
                                unlocked -> AppColors.keplerAmber.copy(alpha = 0.45f)
                                else -> AppColors.cardBorder
                            },
                        ) {
                            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(mech.name, color = if (unlocked) AppColors.warmWhite else AppColors.hintText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        SmallTag(
                                            if (!unlocked) "🔒 城墙Lv.${mech.unlockWallLevel}" else "Lv.$curLv/${mech.maxLevel}",
                                            if (curLv > 0) AppColors.shieldCyan else if (unlocked) AppColors.keplerAmber else Color(0x28FFFFFF),
                                            if (unlocked) AppColors.darkInk else AppColors.warmWhite,
                                        )
                                    }
                                    Text(mech.summary, color = AppColors.mutedText, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Button(
                                    onClick = { vm.upgradeWallMech(mech.id) },
                                    enabled = unlocked && curLv < mech.maxLevel,
                                    size = ButtonDefaults.Small,
                                    colors = if (unlocked && curLv < mech.maxLevel) ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk) else ButtonDefaults.buttonColors(),
                                ) {
                                    Text(
                                        when {
                                            !unlocked -> "未解锁"
                                            curLv >= mech.maxLevel -> "满级"
                                            curLv == 0 -> "建造 ${mMat}🧱"
                                            else -> "升级 ${mMat}🧱"
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                    // 12 Base Defense Passives (Lv.9–108 from final_unified.json) compact visual strip!
                    TacticalCard(Modifier.fillMaxWidth().weight(1.15f), padding = 9.dp) {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("基地防线 12 阶被动（Lv.9–108 · 城墙每升 9 级解锁一项）", color = AppColors.warmWhite, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                SmallTag("当前 Lv.${bon.defenseSkillLevel}", Color(0x4438BDF8), AppColors.shieldCyan)
                            }
                            StarportCatalog.defenseSkills.chunked(4).forEach { rowDs ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    rowDs.forEach { ds ->
                                        val dsOn = bon.defenseSkillLevel >= ds.unlockLevel
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (dsOn) Color(0x2E4ADE80) else Color(0x14FFFFFF))
                                                .border(1.dp, if (dsOn) AppColors.success else Color(0x20FFFFFF), RoundedCornerShape(8.dp))
                                                .padding(horizontal = 6.dp, vertical = 3.dp),
                                        ) {
                                            Text("Lv.${ds.unlockLevel} ${ds.name}", color = if (dsOn) AppColors.success else AppColors.hintText, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(ds.effect, color = if (dsOn) AppColors.warmWhite else AppColors.hintText.copy(alpha = 0.7f), fontSize = 8.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VanguardTab(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val cats = CosmeticCategory.entries.filter { !(BuildConfig.OFFLINE_ONLY && it == CosmeticCategory.MECH) }
    val activeSub = if (BuildConfig.OFFLINE_ONLY && state.vanguardSub == CosmeticCategory.MECH) CosmeticCategory.CORE else state.vanguardSub
    var skillFilter by key(activeSub.name, "filter") { rememberSaveable { mutableStateOf("ALL") } }
    var inspectedSlotKey by key(activeSub.name, "slot") { rememberSaveable { mutableStateOf<String?>(null) } }
    val allCatItems = StarportCatalog.activeCosmetics.filter { it.category == activeSub }
    val gunStars = StarportCatalog.gunSkinStars(state.save)
    val gunOwned = if (activeSub == CosmeticCategory.GUN) {
        allCatItems.filter { StarportCatalog.isCosmeticUnlocked(state.save, it.id) }
    } else emptyList()
    val items = when {
        activeSub == CosmeticCategory.GUN && skillFilter == "OWNED" -> gunOwned
        activeSub != CosmeticCategory.CORE && activeSub != CosmeticCategory.COMMANDER -> allCatItems
        skillFilter == "ALL" -> allCatItems
        skillFilter == "REG" -> allCatItems.filter { it.generation in 1..7 }
        skillFilter == "SPECIAL" -> allCatItems.filter { it.generation == 0 && !it.isPrismatic }
        skillFilter == "PRISM" -> allCatItems.filter { it.isPrismatic }
        else -> allCatItems.filter { it.coreSkillId == skillFilter }
    }.ifEmpty { allCatItems }
    val selected = items.firstOrNull { it.id == state.selectedCosmeticId } ?: items.first()
    val s = state.save
    val commander = StarportCatalog.commanderSkin(s.commanderSkinId)
    val gun = StarportCatalog.gunSkin(s.gunSkinId)
    val equippedCoreIds = s.equippedCoreGroups.flatMap { it.regularIds }.toSet() + s.equippedPrismaticCoreIds
    // A worn appearance and an effect slot are independent, even if no effects are equipped.
    val wornId = when (activeSub) {
        CosmeticCategory.COMMANDER -> s.commanderSkinId
        CosmeticCategory.CORE -> s.coreSkinId
        CosmeticCategory.WALL -> s.wallSkinId
        else -> null
    }
    val wornName = allCatItems.firstOrNull { it.id == wornId }?.name ?: "未穿戴"
    val separateAppearance = wornId != null
    val isWorn = selected.id == wornId
    val equippedSkinIds = s.equippedSkinGroups.flatMap { it.regularIds }.toSet() + s.equippedPrismaticSkinIds
    val wallStars = StarportCatalog.activeWallStars(s)
    val walls = wallStars.keys.map(StarportCatalog::wallSkin)
    val regularWalls = walls.filterNot { it.isPrismatic }
    val prismWall = walls.firstOrNull { it.isPrismatic }
    val equippedSet = setOf(s.gunSkinId, s.mercLeftId, s.mercRightId) + wallStars.keys +
        (if (BuildConfig.OFFLINE_ONLY) emptySet() else setOf(s.mechId) + s.equippedMechs) +
        equippedCoreIds + equippedSkinIds
    val isEquipped = selected.id in equippedSet
    val selStar = StarportCatalog.cosmeticStar(s, selected.id)
    val selUnlocked = selStar >= 1
    val whole = CollectionCopies.applies(selected)
    val stock = if (whole) s.cosmeticCopies else s.cosmeticShards
    val unit = if (whole) "整件" else "碎片"
    val owned = stock.getOrDefault(selected.id, 0)
    val required = if (whole) CollectionCopies.need(selStar) else StarportCatalog.shardsRequiredForNextStar(selStar)
    val blockers = StarportCatalog.prismaticBlockers(s, selected.id)
    val useCore = CollectionCopies.canSubstitute(s, selected)
    val findWhole = whole && !useCore && owned == 0 && selStar < 5
    val yellowWall = activeSub == CosmeticCategory.WALL && WallCatalog.isYellow(selected.id)
    val findSource: () -> Unit = {
        if (yellowWall) vm.openDaily(3) else vm.findTreasureItem(selected.id)
    }
    val canStarUp = selStar < 5 && (owned >= required || useCore) && blockers.isEmpty()
    var confirming by remember(selected.id, selStar, useCore, s.universalStarCores, inspectedSlotKey, skillFilter) {
        mutableStateOf(false)
    }
    val collectionAtk = StarportCatalog.computeSkinCollectionAtk(s)
    val mercCodexAtk = StarportCatalog.computeMercCodexAtk(s)

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            FrostedSegmentBar(
                options = cats.map { it.label },
                selectedIndex = cats.indexOf(activeSub).coerceAtLeast(0),
                onSelect = { vm.selectVanguardSub(cats[it]) },
            )
            val corePrismCnt = s.equippedPrismaticCoreIds.size
            val skinPrismCnt = s.equippedPrismaticSkinIds.size
            SmallTag(
                when (activeSub) {
                    CosmeticCategory.CORE -> "核心效果 ${s.equippedCoreGroups.size}/3 组（每组≤4）· 炫彩槽 $corePrismCnt/3"
                    CosmeticCategory.COMMANDER -> "皮肤效果 ${s.equippedSkinGroups.size}/3 · 炫彩 $skinPrismCnt/3 · 图鉴攻击 +$collectionAtk"
                    CosmeticCategory.GUN -> "已解锁 ${gunOwned.size}/${allCatItems.size} · 枪伤系数 +${gunStars * StarportCatalog.GUN_SKIN_PERCENT_PER_STAR}%"
                    CosmeticCategory.MERC -> "已解锁 ${allCatItems.count { StarportCatalog.isCosmeticUnlocked(s, it.id) }}/${allCatItems.size} · 佣兵专属攻击 +$mercCodexAtk"
                    CosmeticCategory.MECH -> "★ 机甲编队 ${s.equippedMechs.size}/3（限1炫彩 · 5台独立3D模型）"
                    CosmeticCategory.WALL -> {
                        val bonus = WallCatalog.collectionBonus(s)
                        "普通 ${regularWalls.size}/3 · 炫彩 ${if (prismWall == null) 0 else 1}/1  ｜  收藏基础耐久 +${bonus.durability} · 固定减伤 +${bonus.flatReduction}"
                    }
                },
                AppColors.keplerAmber.copy(alpha = 0.35f),
                AppColors.warmWhite,
            )
        }

        if (activeSub == CosmeticCategory.WALL) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(4) { index ->
                    val prism = index == 3
                    val wall = if (prism) prismWall else regularWalls.getOrNull(index)
                    val tint = if (prism) AppColors.rarityColor(7) else AppColors.shieldCyan
                    val focus = wall != null && selected.id == wall.id
                    Column(Modifier.weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (focus) AppColors.cardSelected else Color(0x880E1422))
                        .border(1.dp, if (focus) AppColors.keplerAmber else tint.copy(alpha = .32f), RoundedCornerShape(10.dp))
                        .then(if (wall == null) Modifier else Modifier.spatialClickable { vm.selectCosmetic(wall.id) })
                        .padding(horizontal = 10.dp, vertical = 5.dp)) {
                        val label = if (prism) "炫彩" else "普通 ${index + 1}"
                        Text(if (wall == null) label else "$label   ${wallStars[wall.id]}★", color = tint, fontSize = 10.sp)
                        Text(wall?.name ?: "空槽", color = if (wall != null) AppColors.warmWhite else AppColors.hintText,
                            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (activeSub == CosmeticCategory.GUN) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FrostedPillChip("全部 ${allCatItems.size}", skillFilter == "ALL", { skillFilter = "ALL" })
                FrostedPillChip("已解锁 ${gunOwned.size}", skillFilter == "OWNED", {
                    if (gunOwned.isEmpty()) {
                        vm.showToast("还没有解锁枪械皮肤")
                    } else {
                        skillFilter = "OWNED"
                        if (!selUnlocked) vm.selectCosmetic(gunOwned.first().id)
                    }
                })
                Text("收藏共 $gunStars 星 · 战力 +${gunStars * StarportCatalog.GUN_SKIN_POWER_PER_STAR} · 穿戴只换外观",
                    fontSize = 12.sp, color = AppColors.shieldCyan, maxLines = 1)
            }
        }

        // Visual 3 regular skill slots (≤4 each) + 1 standalone Prismatic slot (≤3 items):
        // Each slot shows live equipped summary AND opens full detailed effects drawer on click!
        if (activeSub == CosmeticCategory.CORE || activeSub == CosmeticCategory.COMMANDER) {
            val isCoreTab = activeSub == CosmeticCategory.CORE
            val groups = if (isCoreTab) s.equippedCoreGroups else s.equippedSkinGroups
            val prismIds = if (isCoreTab) s.equippedPrismaticCoreIds else s.equippedPrismaticSkinIds
            val label = if (isCoreTab) "核心" else "皮肤"
            val totalEquippedCount = groups.sumOf { it.regularIds.size } + prismIds.size
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                for (slotIdx in 0 until 3) {
                    val grp = groups.getOrNull(slotIdx)
                    val slotKey = "REG_$slotIdx"
                    val isSelectedSlot = inspectedSlotKey == slotKey
                    val skName = grp?.let { StarportCatalog.skillMap[it.skillId]?.name ?: it.skillId }
                    val slotItems = grp?.regularIds.orEmpty().mapNotNull { id -> StarportCatalog.cosmetics.firstOrNull { it.id == id } }
                    val summaryLine = StarportCatalog.summarizeCosmeticSlot(s, slotItems, isCoreTab)
                    Column(
                        modifier = Modifier
                            .weight(0.215f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(
                                when {
                                    isSelectedSlot -> Color(0xDD1A2A46)
                                    grp != null -> Color(0xCC131B2C)
                                    else -> Color(0x660B0F19)
                                },
                            )
                            .border(
                                width = if (isSelectedSlot) 1.6.dp else 1.dp,
                                color = when {
                                    isSelectedSlot -> AppColors.keplerAmber
                                    grp != null -> AppColors.shieldCyan.copy(alpha = 0.55f)
                                    else -> Color(0x22FFFFFF)
                                },
                                shape = RoundedCornerShape(11.dp),
                            )
                            .spatialClickable(enabled = grp != null) {
                                inspectedSlotKey = if (isSelectedSlot) null else slotKey
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (grp == null) {
                                Text("常规位${slotIdx + 1} · 空闲 (0/4)", color = AppColors.hintText, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else {
                                Text(
                                    skName ?: grp.skillId,
                                    color = if (isSelectedSlot) AppColors.amberBright else AppColors.warmWhite,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(4.dp))
                                SmallTag(
                                    if (isSelectedSlot) "详情▾" else "${grp.regularIds.size}/4 详情",
                                    if (isSelectedSlot) AppColors.keplerAmber else Color(0x4438BDF8),
                                    if (isSelectedSlot) AppColors.amberInk else AppColors.shieldCyan,
                                )
                            }
                        }
                        Text(
                            text = if (grp == null) "未装配常规$label" else summaryLine,
                            color = if (grp == null) AppColors.hintText.copy(alpha = 0.65f) else AppColors.shieldCyan,
                            fontSize = 9.2.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                val prismItems = prismIds.mapNotNull { pid -> StarportCatalog.cosmetics.firstOrNull { it.id == pid } }
                val prismSelected = inspectedSlotKey == "PRISM"
                val prismSummary = StarportCatalog.summarizeCosmeticSlot(s, prismItems, isCoreTab)
                Column(
                    modifier = Modifier
                        .weight(0.275f)
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            when {
                                prismSelected -> Color(0xDD321B4D)
                                prismIds.isNotEmpty() -> Color(0xCC241836)
                                else -> Color(0x66130E1F)
                            },
                        )
                        .border(
                            width = if (prismSelected) 1.8.dp else 1.2.dp,
                            color = if (prismSelected) AppColors.amberBright else if (prismIds.isNotEmpty()) AppColors.rarityColor(7) else AppColors.rarityColor(7).copy(alpha = 0.35f),
                            shape = RoundedCornerShape(11.dp),
                        )
                        .spatialClickable(enabled = prismItems.isNotEmpty()) {
                            inspectedSlotKey = if (prismSelected) null else "PRISM"
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "★ 独立炫彩${label}槽",
                            color = if (prismItems.isEmpty()) AppColors.hintText else AppColors.amberBright,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(4.dp))
                        SmallTag(
                            if (prismSelected) "详情▾" else "${prismIds.size}/3 详情",
                            if (prismSelected) AppColors.amberBright else if (prismIds.isNotEmpty()) AppColors.rarityColor(7) else Color(0x28FFFFFF),
                            if (prismSelected || prismIds.isNotEmpty()) AppColors.darkInk else AppColors.hintText,
                        )
                    }
                    Text(
                        text = if (prismItems.isEmpty()) "可自由装 3 个炫彩$label" else prismSummary,
                        color = if (prismItems.isEmpty()) AppColors.hintText.copy(alpha = 0.65f) else Color(0xFFFDE68A),
                        fontSize = 9.2.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val allOpen = inspectedSlotKey == "ALL_EQUIPPED"
                Column(
                    modifier = Modifier
                        .weight(0.08f)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (allOpen) AppColors.keplerAmber else Color(0xCC162033))
                        .border(1.dp, if (allOpen) AppColors.amberBright else AppColors.keplerAmber.copy(alpha = 0.55f), RoundedCornerShape(11.dp))
                        .spatialClickable(enabled = totalEquippedCount > 0) {
                            inspectedSlotKey = if (allOpen) null else "ALL_EQUIPPED"
                        }
                        .padding(horizontal = 6.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = if (allOpen) "返回" else "全部",
                        color = if (allOpen) AppColors.amberInk else AppColors.amberBright,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                    )
                    Text(
                        text = "($totalEquippedCount)详",
                        color = if (allOpen) AppColors.amberInk else AppColors.warmWhite,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
            // 14-Base-Skill + Regular/Prismatic quick filter bar
            val filterPills = listOf(
                "ALL" to "全部(${allCatItems.size})",
                "REG" to "常规1~7代",
                "SPECIAL" to "纪念",
                "PRISM" to "★炫彩",
            ) + StarportCatalog.skills.map { sk ->
                val shortLabel = when (sk.id) {
                    "gun" -> "磁轨枪"; "thermo" -> "熔爆弹"; "cryo" -> "液氮锥"; "arc" -> "雷矛"
                    "crawler" -> "碾压车"; "antimatter" -> "光刃束"; "napalm" -> "火油瓶"
                    "orbital_laser" -> "追踪束"; "singularity" -> "飓风眼"; "zero_field" -> "霜域"
                    "swarm_drone" -> "巡航机"; "quantum_orb" -> "弹跳球"; "vibro_blade" -> "月牙斩"
                    "star_barrage" -> "天火雨"; else -> sk.name.take(3)
                }
                sk.id to shortLabel
            }
            LazyRow(
                modifier = Modifier.fillMaxWidth().height(30.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(filterPills, key = { it.first }) { (key, pillLabel) ->
                    FrostedPillChip(
                        text = pillLabel,
                        selected = inspectedSlotKey == null && skillFilter == key,
                        onClick = {
                            inspectedSlotKey = null
                            skillFilter = key
                            val filteredFirst = when (key) {
                                "ALL" -> allCatItems.firstOrNull()
                                "REG" -> allCatItems.firstOrNull { it.generation in 1..7 }
                                "SPECIAL" -> allCatItems.firstOrNull { it.generation == 0 && !it.isPrismatic }
                                "PRISM" -> allCatItems.firstOrNull { it.isPrismatic }
                                else -> allCatItems.firstOrNull { it.coreSkillId == key }
                            }
                            if (filteredFirst != null) vm.selectCosmetic(filteredFirst.id)
                        },
                    )
                }
            }
        }

        if (inspectedSlotKey != null && (activeSub == CosmeticCategory.CORE || activeSub == CosmeticCategory.COMMANDER)) {
            EquippedSlotDetailDrawer(
                save = s,
                isCore = activeSub == CosmeticCategory.CORE,
                slotKey = inspectedSlotKey!!,
                onLocate = { item ->
                    skillFilter = "ALL"
                    vm.selectCosmetic(item.id)
                    inspectedSlotKey = null
                },
                onUnequip = { item ->
                    vm.equipCosmetic(item.id)
                },
                onClose = { inspectedSlotKey = null },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LazyColumn(Modifier.weight(0.42f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(items, key = { it.id }) { item ->
                    val eq = item.id in equippedSet
                    val worn = item.id == wornId
                    val sel = item.id == selected.id
                    val st = StarportCatalog.cosmeticStar(s, item.id)
                    val quantity = stock.getOrDefault(item.id, 0)
                    val need = if (whole) CollectionCopies.need(st) else StarportCatalog.shardsRequiredForNextStar(st)
                    val substitute = CollectionCopies.canSubstitute(s, item)
                    val eligible = substitute || (quantity >= need && st < 5 && StarportCatalog.prismaticBlockers(s, item.id).isEmpty())
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(15.dp))
                            .background(if (sel) AppColors.cardSelected else if (st > 0) Color(0xC00E1422) else Color(0x780B0F18))
                            .border(1.5.dp, if (sel) AppColors.keplerAmber else Color(0x22FFFFFF), RoundedCornerShape(15.dp))
                            .spatialClickable { vm.selectCosmetic(item.id) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(11.dp),
                    ) {
                        AssetImage(item.assetPath, item.name, Modifier.size(42.dp), alpha = if (st > 0) 1f else 0.55f)
                        Column(Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(item.name, color = if (st > 0) AppColors.warmWhite else AppColors.hintText, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                                if (st > 0) Text("★".repeat(st), color = AppColors.rarityColor(7), fontSize = 10.sp)
                            }
                            Text(
                                when {
                                    st >= 5 -> "满星 · ${item.bonusLabel}"
                                    substitute -> "可用晶核 · ${item.bonusLabel}"
                                    else -> "$unit $quantity/$need · ${item.bonusLabel}"
                                },
                                color = if (eligible) AppColors.success else AppColors.hintText,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (separateAppearance && st > 0) {
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                if (worn) SmallTag("局内穿戴", AppColors.shieldCyan, AppColors.darkInk)
                                SmallTag(
                                    if (eq) "效果生效" else "未装配",
                                    if (eq) AppColors.keplerAmber else Color(0x30FFFFFF),
                                    if (eq) AppColors.amberInk else AppColors.mutedText,
                                )
                            }
                        } else {
                            SmallTag(
                                when {
                                    item.id == s.gunSkinId -> "✓ 当前枪械"
                                    item.id == s.mercLeftId -> "✓ 左副官"
                                    item.id == s.mercRightId -> "✓ 右副官"
                                    eq -> "✓ 出战中"
                                    st == 0 && eligible -> "可解锁"
                                    st == 0 -> "🔒 未解锁"
                                    else -> "可装配"
                                },
                                when {
                                    eq -> AppColors.keplerAmber
                                    st == 0 && eligible -> AppColors.success
                                    st == 0 -> Color(0x28FFFFFF)
                                    else -> Color(0x38FFFFFF)
                                },
                                if (eq || (st == 0 && eligible)) AppColors.amberInk else AppColors.warmWhite,
                            )
                        }
                    }
                }
            }

            TacticalCard(Modifier.weight(0.58f).fillMaxHeight(), padding = 14.dp) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    PedestalShowcase(selected.accentColor, 146.dp) {
                        if (separateAppearance) {
                            Row(
                                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                AssetImage(selected.assetPath, selected.name, Modifier.size(126.dp), alpha = if (selUnlocked) 1f else 0.65f)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (activeSub == CosmeticCategory.WALL) 3.dp else 6.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("穿戴 · $wornName", Modifier.weight(1f), color = AppColors.shieldCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (activeSub == CosmeticCategory.WALL && CollectionCopies.missing(s, selected) > 0) {
                                            val source = if (yellowWall) "周活跃 ${WeeklyActivity.TARGET} · 随机领黄墙"
                                                else CollectionBoxes.containing(selected.id)?.let { "${it.cost} 赤晶 · 自选" } ?: "查看兑换"
                                            Text("$source  ›", Modifier.clip(RoundedCornerShape(8.dp))
                                                .background(AppColors.segTrackBg).spatialClickable { findSource() }
                                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                                color = AppColors.amberBright, fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                    if (activeSub == CosmeticCategory.WALL) {
                                        val wallLabel = if (selected.isPrismatic) {
                                            WallCatalog.prismaticRequirements.joinToString("、", prefix = "前置 · ") { StarportCatalog.wallSkin(it).name }
                                        } else "${selected.roleLabel.ifBlank { "普通城墙" }} · 最多装配三面"
                                        Text(wallLabel, color = AppColors.amberBright, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val perStar = WallCatalog.durabilityPerStar(selected.id)
                                        val current = selStar.coerceIn(0, 5)
                                        Text("每星基础耐久 +$perStar · 5★ 固定减伤 +${WallCatalog.MAX_STAR_REDUCTION}",
                                            color = AppColors.warmWhite, fontSize = 12.sp, maxLines = 1)
                                        Text(if (current == 0) "解锁即获收藏属性，无需装配"
                                            else "本墙已贡献耐久 +${perStar * current}" +
                                                if (current == 5) " · 固定减伤 +${WallCatalog.MAX_STAR_REDUCTION}" else " · 无需装配",
                                            color = AppColors.success, fontSize = 11.sp, maxLines = 1)
                                    } else if (activeSub == CosmeticCategory.COMMANDER) {
                                        Text("枪械 · ${if (s.gunSkinId.isBlank()) "基础外观" else gun.name}", color = gun.accentColor, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (activeSub != CosmeticCategory.WALL) {
                                        Text("穿戴只换外观，装配才激活效果", color = AppColors.mutedText, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("先锋宝藏 · 赤晶兑换   |   升星晶核 ×${s.universalStarCores}",
                                            color = AppColors.amberBright, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        if (isWorn) SmallTag("已穿戴", AppColors.shieldCyan, AppColors.darkInk)
                                        if (activeSub == CosmeticCategory.WALL) {
                                            SmallTag("升星晶核 ×${s.universalStarCores}", AppColors.segTrackBg, AppColors.amberBright)
                                        }
                                        SmallTag(
                                            if (activeSub == CosmeticCategory.WALL) {
                                                if (isEquipped) "技能已装配" else "技能未装配"
                                            } else if (isEquipped) "效果生效中" else "效果预览",
                                            if (isEquipped) AppColors.keplerAmber else Color(0x30FFFFFF),
                                            if (isEquipped) AppColors.amberInk else AppColors.warmWhite,
                                        )
                                    }
                                }
                            }
                        } else if (selected.category == CosmeticCategory.GUN) {
                            Row(
                                Modifier.fillMaxSize().padding(horizontal = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                            ) {
                                AssetImage(selected.assetPath, selected.name, Modifier.size(126.dp), alpha = if (selUnlocked) 1f else 0.65f)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SmallTag("沙盘当前搭配", AppColors.keplerAmber, AppColors.amberInk)
                                    Text("人物 · ${if (s.commanderSkinId.isBlank()) "基础外观" else commander.name}", color = AppColors.warmWhite, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("枪械 · ${if (s.gunSkinId.isBlank()) "基础外观" else gun.name}", color = gun.accentColor, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("本款已贡献  +${selStar * StarportCatalog.GUN_SKIN_PERCENT_PER_STAR}% 枪伤 · +${selStar * StarportCatalog.GUN_SKIN_POWER_PER_STAR} 战力",
                                        color = AppColors.shieldCyan, fontSize = 11.sp, maxLines = 1)
                                }
                            }
                        } else {
                            AssetImage(selected.assetPath, selected.name, Modifier.size(126.dp), alpha = if (selUnlocked) 1f else 0.65f)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(selected.name, style = PicoTheme.typography.titleLarge, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                                SmallTag(
                                    if (selUnlocked) "${"★".repeat(selStar)}${"☆".repeat(5 - selStar)}" else "未解锁 (0★)",
                                    if (selUnlocked) AppColors.rarityColor(5) else Color(0x30FFFFFF),
                                    if (selUnlocked) AppColors.darkInk else AppColors.warmWhite,
                                )
                            }
                            if (selected.category != CosmeticCategory.MERC && (selected.category != CosmeticCategory.WALL || selected.starDescriptions.isEmpty()))
                                Text(selected.description, color = AppColors.mutedText, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        SmallTag(
                            if (selStar >= 5) "满星 5★" else "$unit $owned/$required",
                            if (canStarUp) AppColors.success else selected.accentColor.copy(alpha = 0.35f),
                            if (canStarUp) AppColors.darkInk else AppColors.warmWhite,
                        )
                    }
                        if (selected.category == CosmeticCategory.WALL && selected.starDescriptions.isNotEmpty()) {
                        var preview by key(selected.id, selStar, selected.starDescriptions.size) {
                            rememberSaveable { mutableStateOf(selStar.coerceIn(1, selected.starDescriptions.size)) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            selected.starDescriptions.indices.forEach { i ->
                                FrostedPillChip("${i+1}★", selected = preview == i+1, onClick = { preview = i+1 })
                            }
                        }
                        LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(vertical = 6.dp)) {
                            item(key = "${selected.id}-$preview") {
                                Text(selected.description, color = AppColors.mutedText, fontSize = 11.5.sp, lineHeight = 16.sp)
                                    Text(selected.starDescriptions[preview - 1],
                                    color = if (isEquipped && preview == selStar) AppColors.success else AppColors.warmWhite,
                                    fontSize = 12.sp, lineHeight = 17.sp)
                            }
                        }
                    } else if (selected.category == CosmeticCategory.MERC) {
                        LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(vertical = 6.dp)) {
                            item(key = selected.id) {
                                Text(selected.description, color = AppColors.warmWhite, fontSize = 12.sp, lineHeight = 17.sp)
                            }
                        }
                    } else if (selected.category == CosmeticCategory.CORE) {
                        val dispStar = selStar.coerceAtLeast(1)
                        val starBonusPct = (StarportCatalog.coreStarDmgBonus(selected.coreTier, dispStar) * 100f).toInt()
                        val weightBonusPct = (StarportCatalog.coreDraftWeightBonus(selected.coreTier, dispStar) * 100f).toInt()
                        val critPct = (selected.critDmgBonusPerStar * dispStar * 100f).toInt()
                        val elemPct = (selected.elemDmgBonusPerStar * dispStar * 100f).toInt()
                        val elemTag = StarportCatalog.skillMap[selected.coreSkillId]?.element?.displayName ?: "元素"
                        val skName = StarportCatalog.skillMap[selected.coreSkillId]?.name ?: ""
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                SmallTag("暴击伤害 +$critPct%", Color(0x38F59E0B), AppColors.amberBright)
                                if (elemPct > 0) SmallTag("${elemTag}系伤害 +$elemPct%", selected.accentColor.copy(alpha = 0.28f), AppColors.warmWhite)
                                val mechBadge = when {
                                    selected.grantsInitialSkill -> "★ 初始习得【$skName】(${if (starBonusPct >= 0) "+" else ""}$starBonusPct%)"
                                    selected.grantedEntryPool.isNotEmpty() -> "★ 激活立得 [${selected.grantedEntryPool.joinToString("/")}] (+$starBonusPct%)"
                                    selected.isPrismatic -> "★ 选卡权重 +$weightBonusPct% · 终伤+${2 + dispStar / 2 + 1}%"
                                    else -> "核心增伤 +$starBonusPct%"
                                }
                                SmallTag(mechBadge, Color(0x3038BDF8), AppColors.shieldCyan)
                            }
                            if (selected.star1Desc.isNotEmpty() || selected.star3Desc.isNotEmpty() || selected.star5Desc.isNotEmpty()) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(1 to selected.star1Desc, 3 to selected.star3Desc, 5 to selected.star5Desc)
                                        .filter { it.second.isNotEmpty() }
                                        .forEach { (reqStar, desc) ->
                                            val active = isEquipped && selStar >= reqStar
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(if (active) Color(0x2E4ADE80) else Color(0x16FFFFFF))
                                                    .border(1.dp, if (active) AppColors.success else Color(0x22FFFFFF), RoundedCornerShape(9.dp))
                                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                                            ) {
                                                Text(desc, color = if (active) AppColors.warmWhite else AppColors.hintText, fontSize = 9.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                }
                            }
                        }
                    } else if (!BuildConfig.OFFLINE_ONLY && selected.category == CosmeticCategory.MECH) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("机甲芯片套装（2件/4件实装）：", color = AppColors.mutedText, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                StarportCatalog.mechChipSets.forEach { chip ->
                                    val on = s.equippedChipSet == chip.id
                                    FrostedPillChip(chip.name, selected = on, onClick = { vm.selectChipSet(chip.id) })
                                }
                            }
                            StarportCatalog.mechChipSets.firstOrNull { it.id == s.equippedChipSet }?.let { activeChip ->
                                Text("${activeChip.set2Desc} ｜ ${activeChip.set4Desc}", color = AppColors.shieldCyan, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    } else if (selected.star1Desc.isNotEmpty() || selected.star3Desc.isNotEmpty() || selected.star5Desc.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (selected.category == CosmeticCategory.GUN) {
                                Text("每日、每周活跃和先锋幻形秘藏可获得枪械皮肤碎片。荣誉殿堂每 10 关可自选 ${RewardRules.GUN_SHARDS_PER_PICK} 片。",
                                    color = AppColors.mutedText, fontSize = 11.sp, maxLines = 2)
                            }
                            if (selected.category == CosmeticCategory.COMMANDER) {
                                val dispStar = selStar.coerceAtLeast(1)
                                val skName = StarportCatalog.skillMap[selected.coreSkillId]?.name ?: "枪械"
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val starter = StarportCatalog.isStarterGift(s, selected.id) && dispStar == 1
                                    val gain = if (starter) 0 else dispStar * selected.skinAtkPerStar
                                    val label = if (isEquipped) "生效攻击" else "装配预览"
                                    SmallTag("$label +$gain", Color(0x38F59E0B), AppColors.amberBright)
                                    if (selected.skinSkillName.isNotEmpty()) {
                                        SmallTag("★ 专属幻技：${selected.skinSkillName}（$skName）", selected.accentColor.copy(alpha = 0.28f), AppColors.warmWhite)
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(1 to selected.star1Desc, 3 to selected.star3Desc, 5 to selected.star5Desc)
                                    .filter { it.second.isNotEmpty() }
                                    .forEach { (reqStar, desc) ->
                                        val active = (!separateAppearance || isEquipped) && selStar >= reqStar
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(if (active) Color(0x2E4ADE80) else Color(0x16FFFFFF))
                                                .border(1.dp, if (active) AppColors.success else Color(0x22FFFFFF), RoundedCornerShape(9.dp))
                                                .padding(horizontal = 7.dp, vertical = 5.dp),
                                        ) {
                                            Text(desc, color = if (active) AppColors.warmWhite else AppColors.hintText, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                            }
                        }
                    }
                    if (blockers.isNotEmpty()) {
                        Text("前置星级不足  " + blockers.joinToString("  ·  "), color = AppColors.amberBright,
                            fontSize = 11.sp, maxLines = 2)
                    }
                    if (confirming && useCore) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            val targetName = if (activeSub == CosmeticCategory.WALL) selected.name else selected.name.substringBefore('·')
                            Text("使用 1 颗升星晶核将${targetName}升至 ${selStar + 1}★？",
                                modifier = Modifier.weight(1f), color = AppColors.amberBright, fontSize = 12.sp, maxLines = 2)
                            Button(onClick = { confirming = false }, size = ButtonDefaults.Small) { Text("取消") }
                            Button(
                                onClick = {
                                    confirming = false
                                    vm.unlockOrStarUpCosmetic(selected.id, confirmCoreForStar = selStar)
                                },
                                size = ButtonDefaults.Small,
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                            ) { Text("确认消耗") }
                        }
                    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        if (selStar < 5) {
                            Button(
                                onClick = {
                                    when {
                                        findWhole -> findSource()
                                        useCore -> confirming = true
                                        else -> vm.unlockOrStarUpCosmetic(selected.id)
                                    }
                                },
                                enabled = canStarUp || findWhole,
                                size = ButtonDefaults.Small,
                                colors = if (canStarUp) ButtonDefaults.buttonColors(containerColor = AppColors.success, contentColor = AppColors.darkInk) else ButtonDefaults.buttonColors(),
                            ) {
                                Text(
                                    when {
                                        findWhole && yellowWall -> "前往周活跃  ›"
                                        findWhole -> "查看兑换  ›"
                                        useCore -> "晶核 ×1 升至 ${selStar + 1}★"
                                        !selUnlocked -> "${unit}解锁 ($owned/$required)"
                                        whole -> "整件 ×1 升至 ${selStar + 1}★"
                                        else -> "升至 ${selStar + 1}★ ($owned/$required)"
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        if (selected.category == CosmeticCategory.MERC) {
                            val advLv = s.mercAdvanceLevels[selected.id] ?: 0
                            Button(
                                onClick = { vm.advanceMerc(selected.id) },
                                enabled = selUnlocked && advLv < 11,
                                size = ButtonDefaults.Small,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xCC1E3A5F), contentColor = AppColors.shieldCyan),
                            ) { Text(if (advLv >= 11) "11阶满" else "进阶 $advLv/11", maxLines = 1, softWrap = false) }
                            Spacer(Modifier.width(6.dp))
                            Button(
                                onClick = { vm.equipCosmetic(selected.id, rightMercSlot = false) },
                                enabled = selUnlocked && selected.id != s.mercLeftId,
                                size = ButtonDefaults.Small,
                            ) { Text(if (selected.id == s.mercLeftId) "已在左侧" else "左副官", maxLines = 1, softWrap = false) }
                            Spacer(Modifier.width(6.dp))
                            Button(
                                onClick = { vm.equipCosmetic(selected.id, rightMercSlot = true) },
                                enabled = selUnlocked && selected.id != s.mercRightId,
                                size = ButtonDefaults.Small,
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                            ) { Text(if (selected.id == s.mercRightId) "已在右侧" else "右副官", maxLines = 1, softWrap = false) }
                        } else if (!BuildConfig.OFFLINE_ONLY && selected.category == CosmeticCategory.MECH) {
                            val inSquad = selected.id in s.equippedMechs
                            Button(
                                onClick = { vm.toggleEquipMech(selected.id) },
                                enabled = selUnlocked,
                                size = ButtonDefaults.Regular,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (inSquad) AppColors.success else AppColors.keplerAmber,
                                    contentColor = AppColors.amberInk,
                                ),
                            ) { Text(if (!selUnlocked) "🔒 先解锁" else if (inSquad) "✓ 编队出战中 (${s.equippedMechs.size}/3)" else "加入机甲编队", maxLines = 1, softWrap = false) }
                        } else if (separateAppearance) {
                            val hideCore = isWorn && selected.category == CosmeticCategory.CORE
                            Button(
                                onClick = { if (hideCore) vm.hideCoreAppearance() else vm.setDisplayCosmetic(selected.id) },
                                enabled = selUnlocked && (!isWorn || hideCore),
                                size = ButtonDefaults.Small,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xCC1E3A5F), contentColor = AppColors.shieldCyan),
                            ) {
                                Text(when {
                                    hideCore -> "隐藏核心"
                                    isWorn -> "已穿戴"
                                    else -> "局内穿戴"
                                }, maxLines = 1, softWrap = false)
                            }
                            Spacer(Modifier.width(6.dp))
                            val isWall = selected.category == CosmeticCategory.WALL
                            Button(
                                onClick = { vm.equipCosmetic(selected.id) },
                                enabled = selUnlocked,
                                size = ButtonDefaults.Small,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isEquipped) AppColors.success else AppColors.keplerAmber,
                                    contentColor = AppColors.amberInk,
                                ),
                            ) {
                                val label = when {
                                    isWall && isEquipped -> "卸下城墙"
                                    isWall -> if (selected.isPrismatic) "装配炫彩城墙" else "装配普通城墙"
                                    isEquipped -> "卸下效果"
                                    selected.isPrismatic -> "装配炫彩效果"
                                    else -> "装配效果"
                                }
                                Text(label, maxLines = 1, softWrap = false)
                            }
                        } else {
                            val isGun = selected.category == CosmeticCategory.GUN
                            Button(
                                onClick = { vm.equipCosmetic(selected.id) },
                                enabled = selUnlocked && !(isGun && isEquipped),
                                size = ButtonDefaults.Regular,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isEquipped) AppColors.success else AppColors.keplerAmber,
                                    contentColor = AppColors.amberInk,
                                ),
                            ) {
                                val label = when {
                                    !selUnlocked -> "🔒 先集碎片解锁"
                                    isGun && isEquipped -> "✓ 当前枪械皮肤"
                                    isGun -> "局内穿戴"
                                    isEquipped -> "✓ 当前已投射"
                                    else -> "装配并实时投射"
                                }
                                Text(label, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

/**
 * Scrollable SpatialUI Detail Drawer displaying EVERY equipped Core or Skin inside the clicked
 * Regular Skill Slot (1..3), Independent Prismatic Slot, or ALL slots combined, with full exact
 * current-star numerical bonuses, skill-trigger mechanics, 1★/3★/5★ milestones, and one-tap Locate / Unequip.
 */
@Composable
private fun EquippedSlotDetailDrawer(
    save: PlayerSaveState,
    isCore: Boolean,
    slotKey: String,
    onLocate: (CosmeticItem) -> Unit,
    onUnequip: (CosmeticItem) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = if (isCore) "核心" else "皮肤"
    val groups = if (isCore) save.equippedCoreGroups else save.equippedSkinGroups
    val prismIds = if (isCore) save.equippedPrismaticCoreIds else save.equippedPrismaticSkinIds

    val (drawerTitle, slotItems) = when {
        slotKey.startsWith("REG_") -> {
            val idx = slotKey.removePrefix("REG_").toIntOrNull() ?: 0
            val grp = groups.getOrNull(idx)
            val skName = grp?.let { StarportCatalog.skillMap[it.skillId]?.name ?: it.skillId } ?: "空闲"
            val list = grp?.regularIds.orEmpty().mapNotNull { id -> StarportCatalog.cosmetics.firstOrNull { it.id == id } }
            "常规技能位 ${idx + 1} · 【$skName】已装配$label (${list.size}/4)" to list
        }
        slotKey == "PRISM" -> {
            val list = prismIds.mapNotNull { id -> StarportCatalog.cosmetics.firstOrNull { it.id == id } }
            "★ 独立炫彩${label}槽 · 已装配效果 (${list.size}/3)" to list
        }
        else -> {
            val regList = groups.flatMap { grp -> grp.regularIds }.mapNotNull { id -> StarportCatalog.cosmetics.firstOrNull { it.id == id } }
            val prismList = prismIds.mapNotNull { id -> StarportCatalog.cosmetics.firstOrNull { it.id == id } }
            "📋 全部已装配${label}效果（常规 ${regList.size} + 炫彩 ${prismList.size}）" to (regList + prismList)
        }
    }
    val aggregatedSummary = StarportCatalog.summarizeCosmeticSlot(save, slotItems, isCore)

    TacticalCard(modifier = modifier, padding = 14.dp) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(drawerTitle, style = PicoTheme.typography.titleMedium, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("生效汇总：$aggregatedSummary", color = AppColors.amberBright, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = onClose,
                    size = ButtonDefaults.Small,
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                ) { Text("返回列表 ✕", maxLines = 1, softWrap = false) }
            }

            if (slotItems.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("该槽位为空，可返回列表装配$label。", color = AppColors.mutedText, fontSize = 13.sp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(slotItems, key = { "${slotKey}_${it.id}" }) { item ->
                        val detail = StarportCatalog.describeEquippedCosmetic(save, item)
                        val borderCol = if (item.isPrismatic) AppColors.rarityColor(7) else item.accentColor.copy(alpha = 0.7f)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (item.isPrismatic) Color(0xCC221536) else Color(0xCC111829))
                                .border(1.2.dp, borderCol, RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AssetImage(item.assetPath, item.name, Modifier.size(48.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(item.name, color = AppColors.warmWhite, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                                        SmallTag(detail.genLabel, if (item.isPrismatic) AppColors.rarityColor(7) else AppColors.shieldCyan.copy(alpha = 0.35f), if (item.isPrismatic) AppColors.darkInk else AppColors.shieldCyan)
                                        SmallTag("【${detail.skillName}】", Color(0x30FFFFFF), AppColors.warmWhite)
                                        SmallTag("${"★".repeat(detail.star)}${"☆".repeat(5 - detail.star)}", AppColors.rarityColor(5), AppColors.darkInk)
                                    }
                                    // Live current-star stat pills
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        items(detail.statPills) { pill ->
                                            SmallTag(pill, item.accentColor.copy(alpha = 0.28f), AppColors.amberBright)
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(onClick = { onLocate(item) }, size = ButtonDefaults.Small) {
                                        Text("查看/升星", fontSize = 11.sp, maxLines = 1, softWrap = false)
                                    }
                                    Button(
                                        onClick = { onUnequip(item) },
                                        size = ButtonDefaults.Small,
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0x55EF4444), contentColor = AppColors.warmWhite),
                                    ) { Text("卸下效果", fontSize = 11.sp, maxLines = 1, softWrap = false) }
                                }
                            }
                            Text(item.description, color = AppColors.mutedText, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (detail.milestones.isNotEmpty()) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    detail.milestones.forEach { (active, desc) ->
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (active) Color(0x2E4ADE80) else Color(0x14FFFFFF))
                                                .border(1.dp, if (active) AppColors.success else Color(0x22FFFFFF), RoundedCornerShape(8.dp))
                                                .padding(horizontal = 8.dp, vertical = 5.dp),
                                        ) {
                                            Text(
                                                text = (if (active) "✓ " else "🔒 ") + desc,
                                                color = if (active) AppColors.warmWhite else AppColors.hintText,
                                                fontSize = 10.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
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
    }
}
