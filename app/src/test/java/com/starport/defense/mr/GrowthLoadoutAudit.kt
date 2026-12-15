package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.CollectionLoot
import com.starport.defense.mr.domain.catalog.CollectionBoxes
import com.starport.defense.mr.domain.catalog.CollectionCopies
import com.starport.defense.mr.domain.catalog.CollectionExchange
import com.starport.defense.mr.domain.catalog.TreasureDraw
import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.WeeklyActivity
import com.starport.defense.mr.domain.catalog.StarportCatalog as Catalog
import com.starport.defense.mr.domain.engine.RewardRules
import com.starport.defense.mr.domain.engine.panelAttack
import com.starport.defense.mr.domain.model.*
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.random.Random
import org.junit.Test

/**
 * Reconstruct the collectible portion of a pre-146 save. No stage 146+ rewards are assumed.
 * Keep finalProfile's gear, skills and socketed gems fixed to isolate collection growth.
 * This is a resource-backed scenario, not an estimate of the player population.
 */
object GrowthLoadoutAudit {
    private const val DAYS = 30
    private const val CLEARED = 145
    private const val DEFAULT_SEED = 20261213
    private val categories = listOf(CosmeticCategory.COMMANDER, CosmeticCategory.GUN, CosmeticCategory.CORE)
    private val items by lazy { Catalog.activeCosmetics.filter { it.category in categories || it.category == CosmeticCategory.WALL } }

    private data class Route(val band: BuildBand, val lead: ElementType, val seed: Int) {
        val skills = listOf(if (lead == ElementType.ICE) "cryo" else "singularity", "thermo", "arc")
        // Assumptions about previous clears, not extra game rules.
        val clearStars = when (band) {
            BuildBand.BEHIND -> 1
            BuildBand.AVG -> 2
            BuildBand.AHEAD -> 3
        }
        val trialWins = DAYS * clearStars / 3
        fun chestBudget(total: Int) = total * clearStars / 4
    }

    private data class Ledger(
        val save: PlayerSaveState, val milestones: Int, val weeklyClaims: Int, val trialShards: Int,
        val diamonds: Int, val keyPulls: Int, val paidPulls: Int, val rolled: Int, val spent: Int,
    )

    private fun unlock(save: PlayerSaveState): PlayerSaveState {
        var current = save
        // Finish regular generations before the corresponding prismatic item.
        for (item in items.sortedBy { it.isPrismatic }) {
            while ((current.cosmeticShards[item.id] ?: 0) >= 10 || (current.cosmeticCopies[item.id] ?: 0) > 0) {
                val next = Catalog.spendCosmeticShards(current, item.id)
                if (next === current) break
                current = next
            }
        }
        return current
    }

    /** Only record activity. Trial diamonds are accounted for once in the route's chest budget. */
    private fun fullActivityDay(save: PlayerSaveState, stage: Int, now: Long, trialWin: Boolean): PlayerSaveState {
        var current = DailyForge.patrol(DailyForge.refresh(save, now), now)
        fun finish(mode: SortieMode, wave: Int, victory: Boolean) {
            val run = DailyForge.beginBattle(current, mode, stage, now)
            val summary = BattleResultSummary(
                victory = victory, stageName = mode.name, isCoop = false, stars = if (victory) 1 else 0,
                hpPercent = if (victory) 50 else 0, kills = 75, durationSec = 120,
                reachedWave = wave, maxWaves = 10, dpsBreakdown = emptyList(),
                rewardGold = 0, rewardDiamonds = 0, rewardPotions = 0, rewardGems = 0, serverValidated = false,
            )
            current = DailyForge.finishBattle(run, run.dailyForge.battleId, summary, now)
        }
        finish(SortieMode.RESCUE, 8, false)
        finish(SortieMode.TRIAL, if (trialWin) 10 else 6, trialWin)
        check(current.dailyForge.activity == 100)
        val paid = DailyForge.claim(current, 100, now).first
        check(paid.treasureTickets - save.treasureTickets == DailyForge.cumulativeTickets(100))
        check(paid.dailyForge.todayClaimed == 100)
        check(paid.gemBag.size == save.gemBag.size + 1 && paid.gemBag.last().rarity == 5)
        return paid
    }

    private fun Route.earn(): Ledger {
        fun id(skill: String, category: CosmeticCategory, gen: Int): String = items.single {
            it.category == category && it.coreSkillId == skill &&
                if (gen == 0) it.isPrismatic else !it.isPrismatic && it.generation == gen
        }.id
        fun box(skill: String, category: CosmeticCategory, gen: Int): String {
            val wanted = items.firstOrNull {
                it.category == category && it.coreSkillId == skill && it.generation == gen && !it.isPrismatic
            }?.id ?: id(skill, category, 3)
            return checkNotNull(CollectionBoxes.containing(wanted)).id
        }
        fun skin(skill: String, gen: Int) = box(skill, CosmeticCategory.COMMANDER, gen)
        fun core(skill: String, gen: Int) = box(skill, CosmeticCategory.CORE, gen)
        val rewardRng = Random(seed)

        // Monday 04:00 in the same local time zone as DailyForge.dayKey.
        val start = LocalDate.of(2026, 12, 14).atTime(4, 0).atZone(ZoneId.systemDefault())
        val starter = Catalog.freshStarterSaveState(start.toEpochSecond())
        // First-clear and ordinary victory diamonds, plus one key per five clears.
        var save = starter.copy(
            stageStars = (1..CLEARED).associateWith { clearStars },
            claimedFirstClearStages = (1..CLEARED).toSet(),
            diamonds = starter.diamonds + (1..CLEARED).sumOf { RewardRules.firstClearDiamonds(it) + 50 + clearStars * 15 },
            brilliantKeys = starter.brilliantKeys + CLEARED / 5,
        )
        save = Catalog.claimAllChapterChests(save, Random(seed)).updatedSave
        val picks = List(12) { RewardRules.TICKET_ID } + listOf("gun_nova", "gun_inferno")
        val milestones = Catalog.claimableMilestoneStages(save)
        check(milestones.size == picks.size)
        for ((stage, target) in milestones.zip(picks)) {
            val claim = Catalog.claimMilestoneChests(save, target, stage)
            check(claim.claimedCount == 1 && claim.shardsGained == RewardRules.milestoneUnit(target))
            check(claim.treasureTicketGain == if (target == RewardRules.TICKET_ID) RewardRules.TICKETS_PER_PICK else 0)
            save = claim.updatedSave
        }

        // 30 full-activity days between S90 and S145, one trial attempt per day.
        // Trials pay no collectible fragments. Keep the legacy CSV column at zero.
        val trialShards = 0
        val clears = save.stageStars
        val initialShards = save.cosmeticShards.values.sum()
        val initialGems = save.gemBag.size
        val weeklyRng = Random(seed xor 0x5745454B)
        var weeklyClaims = 0
        var wins = 0
        for (day in 1..DAYS) {
            val previous = 90 + (CLEARED - 90) * (day - 1) / (DAYS - 1)
            val now = start.plusDays(day - 1L).toEpochSecond()
            val win = day * trialWins / DAYS > wins
            if (win) wins++
            save = fullActivityDay(save.copy(stageStars = mapOf(previous to clearStars)), previous, now, win)
            if (WeeklyActivity.readyCount(save) > 0) {
                val before = save.treasureTickets
                val claim = WeeklyActivity.claim(save, now, weeklyRng)
                check(claim.walls.single() in CollectionBoxes.yellowWalls)
                save = claim.save
                check(save.gemBag.last().rarity == 6)
                check(save.treasureTickets == before + WeeklyActivity.TICKETS)
                check(WeeklyActivity.readyCount(save) == 0)
                weeklyClaims++
            }
        }
        save = save.copy(stageStars = clears)
        check(weeklyClaims == 4 && WeeklyActivity.progress(save) == 200)
        check(save.gemBag.size - initialGems == DAYS + weeklyClaims)
        val activityShards = save.cosmeticShards.values.sum() - initialShards
        check(activityShards == DAYS * WeeklyActivity.DAILY_GUN_FRAGMENTS + weeklyClaims * WeeklyActivity.GUN_FRAGMENTS)
        val reinforcement = EquipSlot.entries.size * (90..99).sumOf(DailyForge::upgradeCost)
        check(wins == trialWins && reinforcement == save.dailyForge.forgeBalance)
        val forge = save.dailyForge.copy(forgeBalance = save.dailyForge.forgeBalance - reinforcement)
        val diamonds = save.diamonds + wins * 65
        val banner = Catalog.gachaBanners.first { it.id == "skin" }
        val keys = chestBudget(save.brilliantKeys)
        val tens = chestBudget(diamonds) / banner.tenCost
        val singles = (chestBudget(diamonds) % banner.tenCost) / banner.singleCost
        val spentDiamonds = tens * banner.tenCost + singles * banner.singleCost
        val paid = tens * 10 + singles
        val rng = Random(seed)
        var legendary = 0
        var mythic = 0
        var rolled = 0
        // Mirror actual collection grants. Keep unspent mercenary credit separate from item stock.
        repeat(keys + paid) { index ->
            val pull = RewardRules.pullChest(legendary, mythic, index < keys) { rng.nextFloat() }
            legendary = pull.pityLegendary
            mythic = pull.pityMythic
            val draw = CollectionLoot.draw(save, pull.rarity, rng)
            save = draw.save
            rolled += draw.parts.sumOf { it.count }
        }
        save = unlock(save.copy(
            diamonds = diamonds - spentDiamonds, brilliantKeys = save.brilliantKeys - keys,
            dailyForge = forge, chestPity = save.chestPity + ("skin" to (legendary to mythic)), chestsOpened = keys + paid,
        ))

        val tickets = save.treasureTickets
        check(tickets == starter.treasureTickets + DAYS * DailyForge.cumulativeTickets(100) +
            weeklyClaims * WeeklyActivity.TICKETS + picks.count { it == RewardRules.TICKET_ID } * RewardRules.TICKETS_PER_PICK)
        var earnedCrystals = 0
        while (save.treasureTickets > 0) {
            val count = if (save.treasureTickets >= 5) 5 else 1
            val draw = checkNotNull(TreasureDraw.draw(save, count, useTickets = true, rng = rewardRng))
            earnedCrystals += draw.indices.count { it == 0 } * TreasureDraw.prizes.first().amount
            save = draw.save
        }
        check(save.redCrystals == starter.redCrystals + earnedCrystals)
        // Secure each team's fifth-generation choices first, then buy earlier random groups.
        val priorities = skills.flatMap { listOf(skin(it, 5), core(it, 5)) } +
            listOf(skin(skills.first(), 4)) + skills.map { core(it, 1) } +
            skills.map { skin(it, 1) } + skills.map { core(it, 3) } + skills.map { skin(it, 2) }
        var exchanged = 0
        do {
            val before = save.redCrystals
            for (id in priorities) {
                val opened = CollectionExchange.exchange(save, id, rewardRng) ?: continue
                exchanged += CollectionBoxes.boxes.first { it.id == id }.cost
                save = unlock(opened.save)
            }
        } while (save.redCrystals < before)
        check(save.redCrystals + exchanged == starter.redCrystals + earnedCrystals)
        check(items.none { CollectionCopies.applies(it) && it.id in save.cosmeticShards })
        val spent = items.filterNot(CollectionCopies::applies).sumOf { item ->
            val start = Catalog.cosmeticStar(starter, item.id)
            (start until Catalog.cosmeticStar(save, item.id)).sumOf(Catalog::shardsRequiredForNextStar)
        }
        val supplies = picks.sumOf(RewardRules::milestoneUnit) + activityShards + trialShards + rolled
        check(spent + save.cosmeticShards.values.sum() == supplies) { "Shard ledger does not balance" }
        return Ledger(save, milestones.size, weeklyClaims, trialShards, spentDiamonds, keys, paid, rolled, spent)
    }

    private fun Route.equip(stage: Int, ledger: Ledger): PlayerSaveState {
        require(stage in 146..150)
        val inventory = ledger.save
        val owned = items.filter { Catalog.isCosmeticUnlocked(inventory, it.id) }
        fun groups(category: CosmeticCategory) = (skills + owned.map { it.coreSkillId }).distinct().mapNotNull { skill ->
            if (skill.isNullOrBlank()) return@mapNotNull null
            val ids = owned.filter {
                it.category == category && !it.isPrismatic && it.coreSkillId == skill && it.generation > 0
            }.sortedBy { it.generation }.take(Catalog.MAX_REGULAR_PER_SKILL).map { it.id }
            if (ids.isEmpty()) null else SkillCosmeticSlotGroup(skill, ids)
        }.take(Catalog.MAX_COSMETIC_SKILL_KINDS)
        fun prisms(category: CosmeticCategory) = skills.mapNotNull { skill ->
            owned.firstOrNull { it.category == category && it.isPrismatic && it.coreSkillId == skill }?.id
        }
        val cores = groups(CosmeticCategory.CORE)
        val skins = groups(CosmeticCategory.COMMANDER)
        // Auto-fill only from earned wall drops. Keep the free starter until better walls actually drop.
        val walls = owned.filter { it.category == CosmeticCategory.WALL }
        val activeWallIds = walls.filterNot { it.isPrismatic }.sortedByDescending { Catalog.cosmeticStar(inventory,it.id) }
            .take(Catalog.MAX_REGULAR_WALLS).map { it.id } +
            walls.filter { it.isPrismatic }.take(Catalog.MAX_PRISMATIC_WALLS).map { it.id }
        val candidate = finalProfile(stage, band).copy(
            activeWallId = activeWallIds.first(), additionalWallIds = activeWallIds.drop(1),
            selectedStageId = stage,
            stageStars = (1 until stage).associateWith { clearStars },
            claimedMilestoneChests = inventory.claimedMilestoneChests,
            claimedFirstClearStages = inventory.claimedFirstClearStages,
            claimedChapterChests = inventory.claimedChapterChests,
            dailyForge = inventory.dailyForge, cosmeticShards = inventory.cosmeticShards,
            cosmeticCopies = inventory.cosmeticCopies, universalStarCores = inventory.universalStarCores,
            redCrystals = inventory.redCrystals, treasureTickets = inventory.treasureTickets,
            treasurePity = inventory.treasurePity,
            gunSkinId = inventory.gunSkinId, wallSkinId = inventory.wallSkinId,
            cosmeticStars = inventory.cosmeticStars, commanderSkinId = skins.first().regularIds.first(),
            coreSkinId = cores.first().regularIds.first(),
            equippedCoreGroups = cores, equippedPrismaticCoreIds = prisms(CosmeticCategory.CORE),
            equippedSkinGroups = skins, equippedPrismaticSkinIds = prisms(CosmeticCategory.COMMANDER),
        )
        val save = Catalog.restoreCosmeticLoadout(candidate, false)
        check(save == candidate)
        val stats = Catalog.computeBonuses(save)
        check(stats.initialLearnedSkillsFromCores == cores.filter { group ->
            items.any { it.id in group.regularIds && it.grantsInitialSkill }
        }.map { it.skillId })
        check(stats.equippedCoreStars.keys == (cores.flatMap { it.regularIds } + save.equippedPrismaticCoreIds).toSet())
        check(stats.equippedSkinStars.keys == (skins.flatMap { it.regularIds } + save.equippedPrismaticSkinIds).toSet())
        return save
    }

    private fun route(band: String, team: String, seed: Int) =
        Route(BuildBand.valueOf(band.uppercase(Locale.ROOT)), ElementType.valueOf(team.uppercase(Locale.ROOT)), seed)
            .also { require(it.lead == ElementType.ICE || it.lead == ElementType.WIND) }

    @JvmStatic @JvmOverloads
    fun profile(stage: Int, band: String, team: String = "ICE", seed: Int = DEFAULT_SEED): PlayerSaveState =
        route(band, team, seed).run { equip(stage, earn()) }

    @JvmStatic fun header() = "stage,band,team,chestSeed,clearStars,days,trialWins,trialFragments,milestones,weeklyClaims," +
        "diamondsUsed,keysUsed,paidPulls,rolledFragments,spentFragments,remainingFragments,skins,skinStars," +
        "guns,gunStars,cores,coreStars,gunBonus,panelAttack,initialSkills,activeSkins,activeCores,ownedSkins,ownedGuns,ownedCores,activeWalls,mercLeft,mercRight"

    @JvmStatic @JvmOverloads
    fun snapshot(stage: Int, band: String, team: String = "ICE", seed: Int = DEFAULT_SEED): String {
        val route = route(band, team, seed)
        val ledger = route.run { earn() }
        val save = route.run { equip(stage, ledger) }
        val stats = Catalog.computeBonuses(save)
        val owned = categories.map { category -> items.filter { it.category == category && Catalog.isCosmeticUnlocked(save, it.id) } }
        fun show(ids: Collection<String>) = ids.joinToString("|") { "$it=${Catalog.cosmeticStar(save, it)}" }
        return buildList<Any> {
            addAll(listOf(stage, route.band, route.lead, seed, route.clearStars, DAYS, route.trialWins, ledger.trialShards,
                ledger.milestones, ledger.weeklyClaims, ledger.diamonds, ledger.keyPulls, ledger.paidPulls, ledger.rolled,
                ledger.spent, save.cosmeticShards.values.sum()))
            for (group in owned) {
                add(group.size)
                add(group.sumOf { Catalog.cosmeticStar(save, it.id) })
            }
            add(stats.gunCollectionDmgBonus)
            add("%.2f".format(Locale.ROOT, stats.panelAttack()))
            add(stats.initialLearnedSkillsFromCores.joinToString("|"))
            add(show(stats.equippedSkinStars.keys))
            add(show(stats.equippedCoreStars.keys))
            for (group in owned) add(show(group.map { it.id }))
            add(show(Catalog.activeWallStars(save).keys))
            add(save.mercLeftId)
            add(save.mercRightId)
        }.joinToString(",")
    }

    @JvmStatic fun main(args: Array<String>) {
        println(header())
        for (team in listOf("ICE", "WIND")) for (band in BuildBand.entries) for (stage in 146..150) {
            println(snapshot(stage, band.name, team, args.firstOrNull()?.toInt() ?: DEFAULT_SEED))
        }
    }
}

class GrowthLoadoutTest {
    @Test fun spendingSlotsAndBattleInputsRemainConsistent() {
        for (team in listOf("ICE", "WIND")) for (band in BuildBand.entries) {
            val save = GrowthLoadoutAudit.profile(146, band.name, team)
            val ref = finalProfile(146, band)
            check(save.equipSlots == ref.equipSlots && save.gemPresets == ref.gemPresets)
            check(save.skillLevels == ref.skillLevels && save.wallLevel == ref.wallLevel)
            val stats = Catalog.computeBonuses(save)
            check(stats.equippedCoreStars.size >= 3 && stats.equippedSkinStars.size >= 3)
            check(stats.gunCollectionDmgBonus == Catalog.computeGunSkinCollectionBonus(save))
            val sim = StarportSimulationTest.CampaignFixture.runHeadlessStage(146, save, 8374L, 1)
            check(sim.activeSkills == stats.initialLearnedSkillsFromCores)
        }
    }
}
