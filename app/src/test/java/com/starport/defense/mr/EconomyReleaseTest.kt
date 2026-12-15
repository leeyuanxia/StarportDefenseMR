package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.*
import com.starport.defense.mr.domain.engine.RewardRules
import com.starport.defense.mr.domain.model.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random
import java.time.LocalDate
import java.time.ZoneId

class EconomyReleaseTest {
    private val starter = StarportCatalog.freshStarterSaveState(123L)

    @Test fun basicAndBrilliantHaveDifferentPoolsEvenAtPity() {
        for (brilliant in listOf(false, true)) {
            val bins = IntArray(8)
            repeat(10000) {
                val result = RewardRules.pullChest(0, 0, brilliant, gem = true) { it / 10000f }
                bins[result.rarity]++
            }
            val expected = if (brilliant) intArrayOf(0, 0, 0, 7600, 1500, 500, 300, 100)
                else intArrayOf(0, 0, 5200, 3200, 1500, 100, 0, 0)
            assertArrayEquals(expected, bins)
        }
        val ordinary = RewardRules.pullChest(99, 299, false, gem = true) { 0f }
        assertEquals(RewardRules.ChestRoll(5, 0, 299), ordinary)
        assertEquals(6, RewardRules.pullChest(0, 299, true, gem = true) { .5f }.rarity)
        assertEquals(7, RewardRules.pullChest(99, 299, true, gem = true) { 0f }.rarity)
        assertEquals(7, RewardRules.pullChest(99, 299, false) { 0f }.rarity)
        val old = starter.copy(pityLegendary = 81, pityMythic = 211)
        assertEquals(81 to 211, RewardRules.counters(old, "gem"))
        val saved = old.copy(chestPity = mapOf("gem" to (3 to 212), "skin" to (32 to 40)))
        val next = reload(saved)
        assertEquals(saved.chestPity, next.chestPity)
        assertEquals(0 to 0, RewardRules.counters(next, "gear"))
    }

    @Test fun firstClearsHaveExactBandTotalsAndLegacyCompensationDoesNotRepeat() {
        assertEquals(70_000, (1..150).sumOf(RewardRules::firstClearDiamonds))
        assertEquals(listOf(0,250,250,450,450,700,700,0),
            listOf(0,1,50,51,100,101,150,151).map(RewardRules::firstClearDiamonds))
        assertEquals(22, RewardRules.campaignForgeStones(150, true))
        assertEquals(12, RewardRules.campaignForgeStones(150, false))
        assertEquals(0, RewardRules.campaignForgeStones(90, true))
        val initial = starter.copy(forgeStones = 22, claimedFirstClearStages = (1..145).toSet())
        val json = PlayerSaveCodec.toJson(initial)
        json.remove("stageStoneRewardsV2")
        val load = PlayerSaveCodec.fromJson(json)
        assertEquals(572, load.forgeStones)
        assertEquals(572, reload(load).forgeStones)
        assertEquals(initial.diamonds, load.diamonds)
    }

    @Test fun mainAndSideRewardsScaleAndCannotAccidentallyUseTheBrilliantPool() {
        assertEquals(listOf(30, 55, 100), listOf(1,6,15).map { RewardRules.repeatDiamonds(it,3) })
        assertEquals(listOf(1, 2, 3), listOf(1,6,15).map(RewardRules::repeatStones))
        for (tier in 1..15) {
            val red = (0 until 10000).count { RewardRules.eliteGem(tier,false,it/10000f) == 6 }
            assertEquals(when { tier < 9 -> 0; tier < 12 -> 100; tier < 15 -> 200; else -> 300 },red)
            assertTrue(RewardRules.quickGem(tier,0f)<=5)
            assertTrue(RewardRules.endlessGem(tier,20,0f)<=5)
        }
        assertEquals(5, RewardRules.stageGem(145,true,.24f))
        assertEquals(4, RewardRules.stageGem(145,false,.24f))
    }

    @Test fun milestonePaysOnlyOneOfTicketsOrGunShardsAcrossReloads() {
        val s = starter.copy(stageStars = mapOf(150 to 3))
        for (id in listOf("wall_01", "wall_07", "wall_festival")) {
            assertEquals(id, s, StarportCatalog.claimMilestoneChests(s, id, 10).updatedSave)
        }
        for (id in listOf(RewardRules.TICKET_ID, "gun_koi")) {
            val result = StarportCatalog.claimMilestoneChests(s, id, 10)
            assertEquals(if (id == RewardRules.TICKET_ID) 50 else 0, result.treasureTicketGain)
            assertEquals(if (id == "gun_koi") 10 else 0, result.shardsGained)
            val restored = reload(result.updatedSave)
            assertEquals(s.treasureTickets + result.treasureTicketGain, restored.treasureTickets)
            assertEquals(result.shardsGained, restored.cosmeticShards.getOrDefault("gun_koi", 0))
            val other = if (id == RewardRules.TICKET_ID) "gun_koi" else RewardRules.TICKET_ID
            assertEquals(restored, StarportCatalog.claimMilestoneChests(restored, other, 10).updatedSave)
        }
    }

    @Test fun highTierTrialRespectsSkillNeedAndPaysWaterRegardlessOfCoreStock() {
        val save = starter.copy(stageStars=mapOf(141 to 3),commanderLevel=100,
            skillLevels=StarportCatalog.skills.associate { it.id to if (it.id == "gun") 30 else 31 },
            skillFragments=emptyMap(),cosmeticStars=mapOf("core_singularity_g1" to 5))
        assertEquals(RewardRules.Trial(32, 1), RewardRules.trial(ElementType.WIND,15))
        assertEquals(250,SkillFragmentDrops.trialCount(save,32,15))
        assertEquals(mapOf("gun" to 250),SkillFragmentDrops.roll(save,32,ElementType.WIND))
    }

    private class Ticket : Random() {
        var current = 0
        override fun nextBits(bitCount: Int): Int = 0
        override fun nextInt(until: Int): Int { require(until == 10000); return current }
    }

    @Test fun everySlotGradeAndFamilyGetsOneSharedBudget() {
        val r = Ticket()
        val percent = StarportCatalog.affixPool.filter { RefineOdds.isPercent(it.key) }
        assertEquals(10, percent.size)
        for (slot in EquipSlot.entries) for (grade in 5..7) {
            val pool = StarportCatalog.affixPool.filter { it.slot == slot && grade in it.minRarity..it.maxRarity }
            for (available in listOf(pool, pool.filterNot { it.key in setOf("teleport","instakill") || RefineOdds.isPercent(it.key) })) {
                val counts = mutableMapOf<String,Int>()
                repeat(10000) {
                    r.current = it
                    val key = RefineOdds.choose(available, r).key
                    val group = if (RefineOdds.isPercent(key)) "percent" else key
                    counts[group] = (counts[group] ?: 0) + 1
                }
                val families = mapOf("percent" to 50, "instakill" to 150, "teleport" to 100)
                for ((name, expected) in families) {
                    val exists = available.any { if (name == "percent") RefineOdds.isPercent(it.key) else it.key == name }
                    assertEquals("$slot $grade $name", if (exists) expected else 0, counts[name] ?: 0)
                }
            }
        }
    }

    @Test fun lockedAndUnlockedSocketAliasesAreBothProtectedUntilRemoved() {
        val slot = EquipSlot.HELMET
        val gem = StarportCatalog.createGemFromTemplate(StarportCatalog.affixByKey.getValue("pierce"),7,"alias",0)
        val other = StarportCatalog.createGemFromTemplate(StarportCatalog.affixByKey.getValue("hp_pct_dmg"),7,"other",0)
        val base = starter.copy(potions=20, gemPresets=listOf(mapOf(slot to listOf(gem)), mapOf(slot to listOf(other,gem.copy(colIndex=1)))))
        fun roll(s: PlayerSaveState) = StarportCatalog.applyPermanentGemRefine(s,0,slot,0,Random(174))
        val protected = base.copy(gemBag=listOf(gem.copy(locked=true)))
        assertSame(protected,roll(protected).updatedSave)
        assertSame(base,roll(base).updatedSave)
        val released = checkNotNull(GemInventory.unequipAll(base, gem))
        val next = StarportCatalog.refineOwnedGem(released.save, released.gem, rng = Random(174)).updatedSave
        assertEquals(0, next.potions)
        assertEquals(released.save.gemPresets, next.gemPresets)
        assertNotEquals(gem.affixKey, next.gemBag.single().affixKey)
        assertEquals(listOf(other), next.gemPresets.last().getValue(slot))
    }

    private fun reload(s: PlayerSaveState) = PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(s).toString()))

    @Test fun sixSlotsRequireThirtyAndFiftyFullDaysIncludingActualMaterialCosts() {
        var s = starter.copy(gold=0,blueprints=0,stageStars=mapOf(141 to 3),
            equipSlots=EquipSlot.entries.associateWith { EquipSlotState(it,90,7,11) })
        val start = LocalDate.of(2026,12,13)
        val at = mutableMapOf<Int,Int>()
        for (day in 1..50) {
            val now = start.plusDays(day.toLong()-1).atTime(12,0).atZone(ZoneId.systemDefault()).toEpochSecond()
            s = DailyForge.patrol(s,now)
            for (mode in listOf(SortieMode.ELITE, SortieMode.TRIAL)) {
                val active = DailyForge.beginBattle(s,mode,141,now)
                val w = if (mode == SortieMode.ELITE) 16 else 20
                val result = BattleResultSummary(true,"",false,3,100,200,300,w,w,emptyList(),0,0,0,0,false)
                s = DailyForge.finishBattle(active,active.dailyForge.battleId,result,now)
            }
            // One T15 elite win and one T15 trial win, no patrol or gift income counted.
            s = s.copy(gold=s.gold + (3600+141*950) + (3000+141*700),blueprints=s.blueprints + 23+12)
            val claimed = DailyForge.claim(reload(s),now=now).first
            assertEquals(100,claimed.dailyForge.activity)
            assertEquals(claimed,DailyForge.claim(claimed,now=now).first)
            s = claimed
            while (true) {
                val item = s.equipSlots.values.minBy { it.level }
                if (DailyForge.levelBlock(s,item.level)!=null) break
                if (s.gold<item.upgradeCostGold || s.blueprints<item.upgradeCostBlueprint) break
                val paid = DailyForge.spend(s,item.level) ?: break
                val slot = s.equipSlots.entries.first { it.value == item }.key
                s=paid.copy(gold=paid.gold-item.upgradeCostGold,blueprints=paid.blueprints-item.upgradeCostBlueprint,
                    equipSlots=paid.equipSlots+(slot to item.copy(level=item.level+1)))
            }
            s=reload(s)
            at[day]=s.equipSlots.values.minOf { it.level }
        }
        assertTrue(at.getValue(29)<100)
        assertEquals(100,at[30])
        assertTrue(at.getValue(49)<150)
        assertEquals(150,at[50])
        assertEquals(600,s.blueprints)
        assertEquals(200,s.dailyForge.lifetimeForgePoints)
        assertEquals(starter.treasureTickets + 50 * DailyForge.cumulativeTickets(100), s.treasureTickets)
        assertEquals(80,s.dailyForge.forgeBalance)
        assertNotNull(DailyForge.levelBlock(s,150))
    }
}
