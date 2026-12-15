package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.ElementType.*
import com.starport.defense.mr.domain.model.EnemySpec
import com.starport.defense.mr.domain.model.EnemyTier
import com.starport.defense.mr.domain.model.Faction
import com.starport.defense.mr.domain.model.Faction.*
import com.starport.defense.mr.domain.model.MoveLayer

/** codexId is the stable design key. id is the original save/model key where one already exists. */
internal data class SpeciesRow(
    val codexId: String, val id: String, val name: String,
    val role: String, val action: String, val counter: String,
) {
    private fun unit(
        faction: Faction,
        speed: Float,
        hp: Float,
        weak: Set<ElementType>,
        defense: String = "无特殊抗性",
        interval: Float = 1.25f,
        windup: Float = 0f,
        stop: Float = 0f,
    ): EnemySpec {
        val tier = when (codexId.first()) {
            'N' -> EnemyTier.NORMAL
            'E' -> EnemyTier.ELITE
            'B' -> EnemyTier.BOSS
            else -> error(codexId)
        }
        val layer = when {
            role == "飞行" || codexId == "B03" -> MoveLayer.FLYING
            codexId == "N33" || codexId == "E19" -> MoveLayer.BURROW
            else -> MoveLayer.GROUND
        }
        check(role != "远程" || stop > 0f) { "Missing stopping distance for $codexId" }
        return EnemySpec(
            id = id, codexId = codexId, name = name, faction = faction, tier = tier, layer = layer,
            weakElements = weak, weaknessLabel = weak.joinToString(" / ") { it.displayName },
            immuneLabel = defense, speedFactor = speed, hpFactor = hp,
            attackIntervalSec = interval, attackWindupSec = windup, rangedStopZ = stop,
            description = "$action。$counter。",
        )
    }

    // Static traits only. Conditional armor, interruptions and summons are state on each live enemy.
    // The shared movement scale applies once in the simulation, including to summoned units.
    fun spec(): EnemySpec = when (codexId) {
        "N01" -> unit(SWARM, 1.05f, .85f, setOf(FIRE))
        "N02" -> unit(SWARM, .87f, 1.03f, setOf(FIRE, PHYSICAL), "背囊受击停顿")
        "N03" -> unit(SWARM, 1.32f, .90f, setOf(FIRE, ICE), "抗轻减速")
        "N04" -> unit(SWARM, .95f, .89f, setOf(ELECTRIC, FIRE), "停步投掷", 2.55f, 1.05f, 1.22f)
        "N05" -> unit(SWARM, .76f, 1.10f, setOf(FIRE), "击退距离缩短")
        "N06" -> unit(AEGIS, 1.15f, .95f, setOf(ELECTRIC), "飞行 · 薄盾").copy(shieldRatio = .20f)
        "N07" -> unit(SWARM, 1.02f, .87f, setOf(FIRE), "易燃油膜")
        "N08" -> unit(AEGIS, .96f, .95f, setOf(ELECTRIC, ENERGY), "脉冲连击", 2.70f, .68f, 1.38f)
        "N09" -> unit(SILICA, .92f, 1.05f, setOf(FIRE, ENERGY), "免普通冻结 · 冰伤减免", stop = 1.55f)
            .copy(immuneFreeze = true, immuneIceRatio = .80f)
        "N10" -> unit(VOID, .98f, 1.02f, setOf(FIRE), "蓄电加速")
        "N11" -> unit(SILICA, .84f, 1.38f, setOf(ICE, WIND), "免火 · 免击退")
            .copy(immuneFire = true, immuneKnockback = true)
        "N12" -> unit(VOID, 1.08f, 1.15f, setOf(ENERGY, FIRE), "闪现 · 免减速")
            .copy(immuneSlow = true, immunePhysicalRatio = .30f, blinkCooldown = 6.5f)
        "N13" -> unit(AEGIS, .89f, .98f, setOf(ELECTRIC), "回旋投射", 2.65f, .80f, 1.42f)
        "N14" -> unit(AEGIS, .93f, 1.06f, setOf(ELECTRIC, ENERGY), "临时前盾")
        "N15" -> unit(AEGIS, .94f, 1.10f, setOf(ELECTRIC), "物理减伤 25% · 薄盾")
            .copy(immunePhysicalRatio = .25f, shieldRatio = .18f)
        "N16" -> unit(SILICA, .82f, 1.12f, setOf(FIRE), "冰层抵消一次普通控制")
        "N17" -> unit(SWARM, 1.12f, 1.05f, setOf(FIRE, ELECTRIC), "自爆双倍破盾")
            .copy(wallShieldBreakMul = 2f)
        "N18" -> unit(VOID, 1.02f, 1.12f, setOf(FIRE, ICE), "飞行 · 能量减伤 25%")
            .copy(immuneEnergyRatio = .25f)
        "N19" -> unit(VOID, .88f, 1.25f, setOf(PHYSICAL, ELECTRIC), "免牵引和击退 · 加速")
            .copy(immunePull = true, immuneKnockback = true)
        "N20" -> unit(AEGIS, .78f, 1.15f, setOf(ELECTRIC, ENERGY), "单次增援")
        "N21" -> unit(SILICA, 1.01f, 1.16f, setOf(WIND, ENERGY), "转向破绽")
        "N22" -> unit(SILICA, 1.06f, 1.13f, setOf(ICE, WIND), "残血短冲")
        "N23" -> unit(AEGIS, 1.08f, 1.02f, setOf(ELECTRIC, WIND), "飞行 · 俯冲")
        "N24" -> unit(AEGIS, .91f, 1.14f, setOf(FIRE, ENERGY), "受击潜地一次")
        "N25" -> unit(VOID, .92f, 1.07f, setOf(ICE, WIND), "远程吸取", 3.15f, 1.12f, 1.08f)
        "N26" -> unit(VOID, .84f, 1.02f, setOf(FIRE, ENERGY), "四秒复起一次")
        "N27" -> unit(VOID, .96f, 1.09f, setOf(WIND, ELECTRIC), "飞行 · 坠落冲击")
        "N28" -> unit(SILICA, .83f, 1.18f, setOf(ENERGY, WIND), "阵亡留掩体")
        "N29" -> unit(SWARM, .92f, 1.0f, setOf(FIRE, WIND), "阵亡群疗").copy(deathHealRatio = .08f)
        "N30" -> unit(AEGIS, .79f, 1.24f, setOf(ELECTRIC, ENERGY), "投放货箱", 2.40f, .92f)
        "N31" -> unit(SILICA, .92f, 1.08f, setOf(PHYSICAL, WIND), "净化负面")
        "N32" -> unit(SWARM, 1.11f, 1.15f, setOf(ICE, ELECTRIC), "贴墙加速")
        "N33" -> unit(SWARM, .98f, 1.18f, setOf(FIRE, ENERGY), "潜地免弹道")
        "N34" -> unit(AEGIS, .80f, 1.05f, setOf(ELECTRIC, ENERGY), "前盾 · 有盾免普通冻结")
            .copy(immuneKnockback = true, shieldRatio = .30f, frontShieldRatio = .55f)
        "N35" -> unit(SILICA, .86f, 1.25f, setOf(ENERGY, WIND), "正盾 25% · 弹道减伤 50%")
            .copy(immunePhysicalRatio = .30f, softDrProjectile = .50f, frontShieldRatio = .25f)
        "N36" -> unit(SILICA, .88f, 1.15f, setOf(PHYSICAL, ENERGY), "冰伤减免 50% · 分裂")
            .copy(immuneIceRatio = .50f, splitChildId = "si_shard", splitCount = 2)
        "N37" -> unit(AEGIS, .96f, 1.05f, setOf(ELECTRIC, WIND), "飞行 · 持续和阵亡群疗")
            .copy(healPerSecRatio = .03f, deathHealRatio = .14f, shieldRatio = .22f)
        "N38" -> unit(VOID, 1.04f, 1.20f, setOf(WIND, FIRE), "弹道闪避 50% · 免麻痹")
            .copy(immuneParalyze = true, evasionChance = .50f)
        "N39" -> unit(SWARM, 1.16f, .96f, setOf(ICE, PHYSICAL), "侧跳后短暂停顿")

        "E01" -> unit(SWARM, .56f, 4.6f, setOf(FIRE, WIND), "死亡分裂")
            .copy(splitChildId = "sw_grub", splitCount = 4)
        "E02" -> unit(SWARM, .58f, 4.4f, setOf(ICE, ELECTRIC), "双投射", 4.2f, 1.12f, 1.27f)
        "E03" -> unit(SILICA, .46f, 5.2f, setOf(ICE, ENERGY), "第二击蓄力", 3.4f, 1.14f)
        "E04" -> unit(AEGIS, .65f, 4.3f, setOf(ELECTRIC, WIND), "飞行 · 俯冲增援", 3.6f, .95f)
        "E05" -> unit(SWARM, .54f, 4.8f, setOf(FIRE), "残血油膜", 3.1f, .76f)
        "E06" -> unit(AEGIS, .52f, 4.6f, setOf(ELECTRIC, ICE), "充能加速", 4.2f, 1.05f, 1.25f)
        "E07" -> unit(SILICA, .51f, 5.1f, setOf(FIRE), "冰壳期抗冻", 3.0f, .94f)
        "E08" -> unit(AEGIS, .55f, 4.8f, setOf(ICE, ENERGY), "蓄力连击", 4.5f, 1.22f, 1.43f)
        "E09" -> unit(AEGIS, .49f, 5.3f, setOf(ICE), "过热期抗火", 3.7f, .92f)
        "E10" -> unit(SWARM, .72f, 4.5f, setOf(ICE, ELECTRIC), "换线双冲", 3.2f, .84f)
        "E11" -> unit(AEGIS, .52f, 5.6f, setOf(ELECTRIC), "免普通冻结和击退")
            .copy(immuneFreeze = true, immuneKnockback = true, immunePhysicalRatio = .40f, shieldRatio = .35f)
        "E12" -> unit(SILICA, .50f, 5.4f, setOf(ENERGY, ELECTRIC), "格挡五次 · 免击退和牵引")
            .copy(immuneKnockback = true, immunePull = true, frontShieldRatio = .35f, blockCount = 5)
        "E13" -> unit(SWARM, .53f, 4.9f, setOf(FIRE, ELECTRIC), "投放酸囊", 3.25f, .95f, 1.35f)
        "E14" -> unit(AEGIS, .57f, 5.1f, setOf(ELECTRIC, WIND), "飞行 · 护航增援", 3.6f, .91f)
        "E15" -> unit(VOID, .56f, 6f, setOf(ICE, ELECTRIC), "免疫普通控制，可深冻、恐惧")
            .copy(immuneFreeze = true, immuneParalyze = true, immuneStun = true, immuneKnockback = true,
                immunePull = true, immuneSlow = true, blinkCooldown = 8f)
        "E16" -> unit(AEGIS, .46f, 5.7f, setOf(ELECTRIC, ENERGY), "两批增援", 4.2f, 1.24f)
        "E17" -> unit(SILICA, .57f, 5.4f, setOf(WIND, ENERGY), "转向失甲", 3.5f, .90f)
        "E18" -> unit(SILICA, .48f, 5.8f, setOf(ICE, ENERGY), "半血重击", 3.8f, 1.36f)
        "E19" -> unit(AEGIS, .54f, 5.4f, setOf(FIRE, ELECTRIC), "二次破土", 3.6f, 1.02f)
        "E20" -> unit(VOID, .51f, 5.1f, setOf(WIND, ICE), "单次复苏", 3.3f, 1.10f)
        "E21" -> unit(VOID, .48f, 5.2f, setOf(FIRE, ENERGY), "残骸重组", 3.2f, .98f)
        "E22" -> unit(AEGIS, .61f, 5.1f, setOf(ELECTRIC, WIND), "飞行 · 空投货舱", 3.2f, .88f)
        "E23" -> unit(SILICA, .53f, 5.3f, setOf(PHYSICAL, FIRE), "净化负面", 3.3f, 1.15f)
        "E24" -> unit(SWARM, .64f, 5.5f, setOf(ICE), "末段冲撞免击退", 3.4f, .93f)

        "B01" -> unit(SWARM, .34f, 20f, setOf(FIRE), "重击可打断", 7.40f, .85f)
            .copy(splitChildId = "sw_hopper", splitCount = 5)
        "B02" -> unit(SWARM, .35f, 21f, setOf(ICE, WIND), "吞噬回复", 8.2f, 1.46f)
        "B03" -> unit(AEGIS, .32f, 25f, setOf(ELECTRIC, ENERGY), "飞行炮击 · 免麻痹和眩晕", 14.79f, .93f, 1.35f)
            .copy(immuneParalyze = true, immuneStun = true, softDrElemental = .20f,
                evasionChance = .20f, negativeDurReduce = .30f, shieldRatio = .35f)
        "B04" -> unit(SILICA, .30f, 24f, setOf(ENERGY, ELECTRIC), "弹道减伤 50% · 免普通冻结和推拉", 8.60f, 1.55f)
            .copy(immuneFreeze = true, immuneKnockback = true, immunePull = true,
                softDrProjectile = .50f, shieldRatio = .25f)
        "B05" -> unit(SWARM, .32f, 22f, setOf(WIND, FIRE), "周期再生", 8.8f, 1.28f)
        "B06" -> unit(AEGIS, .30f, 23f, setOf(ELECTRIC, ENERGY), "分段钻击", 12.8f, 1.62f, 1.18f)
        "B07" -> unit(VOID, .35f, 24f, setOf(PHYSICAL, ENERGY), "物理和元素抗性交替", 8.4f, 1.12f)
        "B08" -> unit(AEGIS, .31f, 24f, setOf(ICE), "过热易伤", 9.4f, 1.62f)
        "B09" -> unit(AEGIS, .40f, 22f, setOf(WIND, ENERGY), "飞行 · 抗电", 8.6f, 1.10f)
        "B10" -> unit(VOID, .30f, 29f, setOf(FIRE, ELECTRIC, ENERGY), "免疫普通控制，可深冻、恐惧", 9.20f, 1.25f)
            .copy(immuneFreeze = true, immuneParalyze = true, immuneStun = true, immuneKnockback = true,
                immunePull = true, immuneSlow = true, strippableFinalDrStacks = 5, shieldRatio = .30f)
        "B11" -> unit(VOID, .32f, 26f, setOf(ENERGY, WIND), "双核交替", 12.1f, 1.40f, 1.30f)
        "B12" -> unit(VOID, .30f, 29f, setOf(ENERGY, FIRE), "三段展甲 · 末段增援", 9.8f, 1.70f)
        else -> error("Missing combat profile for $codexId")
    }
}
