package com.starport.defense.mr

import com.starport.defense.mr.domain.engine.CampaignHp
import com.starport.defense.mr.domain.engine.GearForging
import com.starport.defense.mr.domain.engine.panelAttack
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.StarportGemData
import com.starport.defense.mr.domain.catalog.StarportSkillData
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.model.*
import org.junit.Assert.*
import org.junit.Test

/**
 * JVM unit tests verifying core gameplay math and ALL 5 user development requirements:
 * 1. Variable normal, elite and boss encounters on all 150 campaign stages.
 * 2. Strict 3D size hierarchy: Boss (2.90x) > Elite (1.92x) > Normal (1.00x).
 * 3. ~3x longer battlefield depth (ARENA_DEPTH = 3.0f) & deliberately slow march speed.
 * 4. Escalating monster count per wave & commander sci-fi rifle aiming/recoil/muzzle flash.
 * 5. Complete combat loop: skills, gem procs (Boss immune to instant-kill/teleport),
 *    3-choose-1 draft, Boss airdrop, heavy mech summon, and 2P co-op non-blocking draft.
 */
class StarportSimulationTest {

    @Test
    fun catalogHas75EnemiesAcross4FactionsAnd14BaseSkills() {
        assertEquals(75, StarportCatalog.enemies.size)
        val byFaction = mapOf(
            Faction.SWARM to listOf(11, 6, 3), Faction.SILICA to listOf(9, 6, 1),
            Faction.AEGIS to listOf(11, 9, 4), Faction.VOID to listOf(8, 3, 4),
        )
        Faction.entries.forEach { faction ->
            val group = StarportCatalog.enemies.filter { it.faction == faction }
            val counts = EnemyTier.entries.map { tier -> group.count { it.tier == tier } }
            assertEquals("Faction ${faction.id}", byFaction.getValue(faction), counts)
        }
        // Rule 7 + User instruction: STRICTLY 14 base skills (1 gun + 13 permanent base active skills; NO super weapons, NO seasonal skills!)
        assertEquals(14, StarportCatalog.skills.size)
        assertTrue(StarportCatalog.skillMap.containsKey("gun"))
        assertFalse(StarportCatalog.skillMap.containsKey("frost_meteor"))
    }

    @Test
    fun everyStageFrom1To150HasItsSpecifiedMixOfNormalsElitesAndBosses() {
        assertEquals(150, StarportCatalog.stages.size)
        val dual = setOf(50, 75, 85, 90, 95, 100, 110, 120, 130, 140, 150)
        for (stageId in 1..150) {
            val stage = StarportCatalog.stageMap[stageId]
            assertNotNull("Stage $stageId missing", stage)
            stage!!
            assertEquals("Stage $stageId must have fixed 20 waves", 20, stage.waves)
            val normalCount = when (stageId) { in 1..3 -> 2; 88 -> 4; else -> 3 }
            val eliteCount = when {
                stageId <= 2 || stageId == 88 -> 0
                stageId in 16..49 && stageId % 5 != 0 -> 2
                else -> 1
            }
            val bossCount = when {
                stageId in dual -> 2
                stageId >= 50 || stageId % 5 == 0 -> 1
                else -> 0
            }
            assertEquals("Stage $stageId minion count", normalCount, stage.minions.size)
            assertEquals("Stage $stageId elite count", eliteCount, stage.eliteIds.size)
            assertEquals("Stage $stageId boss count", bossCount, stage.bossIds.size)
            stage.minions.forEach { mid ->
                val spec = StarportCatalog.enemyMap[mid]
                assertNotNull("Unknown minion $mid on stage $stageId", spec)
                assertEquals("Minion $mid tier mismatch on stage $stageId", EnemyTier.NORMAL, spec!!.tier)
            }
            stage.eliteIds.forEach { assertEquals(EnemyTier.ELITE, StarportCatalog.enemyMap.getValue(it).tier) }
            stage.bossIds.forEach { assertEquals(EnemyTier.BOSS, StarportCatalog.enemyMap.getValue(it).tier) }
            assertEquals(normalCount + eliteCount + bossCount, stage.fullLineup.distinct().size)
            assertEquals(bossCount == 2, StageMutator.DUAL_BOSS in stage.mutators)
        }
    }

    @Test
    fun enemyTierSizeHierarchyMakesElitesAndBossesProminentlyLarger() {
        assertEquals(1.00f, EnemyTier.NORMAL.sizeMultiplier, 0.001f)
        assertTrue(EnemyTier.ELITE.sizeMultiplier >= 1.80f)
        assertTrue(EnemyTier.BOSS.sizeMultiplier >= 2.75f)
        assertTrue(EnemyTier.BOSS.heightMeters > EnemyTier.ELITE.heightMeters)
        assertTrue(EnemyTier.ELITE.heightMeters > EnemyTier.NORMAL.heightMeters)
    }

    @Test
    fun battlefieldDepthIsTripledAndMarchPaceIsSlow() {
        assertEquals(3.0f, BattleSimulation.ARENA_DEPTH, 0.001f)
        val distance = BattleSimulation.SPAWN_Z - BattleSimulation.WALL_Z
        assertTrue("Expected traverse distance > 2.5 logical units", distance > 2.5f)
        val normalTraverseSec = distance / BattleSimulation.BASE_MARCH_SPEED
        assertTrue("Expected slow traverse >= 22s, got $normalTraverseSec", normalTraverseSec >= 22f)
    }

    @Test
    fun waveMinionCountsStrictlyEscalateWithWaveNumber() {
        assertEquals(20, BattleSimulation.WAVE_MONSTER_COUNTS_20.size)
        assertEquals("20-wave monster table must sum to EXACTLY 1,000!", 1000, BattleSimulation.WAVE_MONSTER_COUNTS_20.sum())
        val sim = BattleSimulation(seed = 42L)
        sim.start(StarportCatalog.stageMap.getValue(1), CombatBonuses(atkFlat = 50), mapOf("gun" to 1), coop = false, customSeed = 42L)
        assertEquals(20, sim.maxWaves)
        assertEquals("Solo 20-wave campaign total monsters must equal EXACTLY 1,000!", 1000, sim.totalRunMonsters)
        val firstHalf = (1..10).sumOf { sim.waveMinionCount(it, coop = false) }
        val secondHalf = (11..20).sumOf { sim.waveMinionCount(it, coop = false) }
        assertEquals(1000, firstHalf + secondHalf)
        assertTrue("Second half ($secondHalf) must heavily surge (> 3× first half $firstHalf)", secondHalf > firstHalf * 3)
        for (w in 1..29) {
            val curSolo = sim.waveMinionCount(w, coop = false)
            val nextSolo = sim.waveMinionCount(w + 1, coop = false)
            assertTrue("Solo wave ${w + 1} ($nextSolo) must exceed wave $w ($curSolo)", nextSolo > curSolo)

            val curCoop = sim.waveMinionCount(w, coop = true)
            assertTrue("Co-op wave $w ($curCoop) must exceed solo ($curSolo)", curCoop > curSolo)
        }
    }

    @Test
    fun freshStarterSaveHasOneGunStarAndVeteranDemoIsFull() {
        val fresh = StarportCatalog.defaultSaveState(nowEpochSec = 1_796_700_000L)
        assertEquals(1, fresh.commanderLevel)
        assertEquals(1, fresh.selectedStageId)
        assertEquals(0, fresh.wallLevel)
        assertTrue(fresh.wallTechs.isEmpty())
        assertTrue(fresh.stageStars.isEmpty())
        assertEquals(3, fresh.gemPresets.size)
        fresh.gemPresets.forEach { preset ->
            assertEquals(6, preset.size)
            EquipSlot.entries.forEach { slot ->
                assertEquals("Fresh starter slot $slot must be empty", 0, preset[slot]?.size)
            }
        }
        assertEquals("The only starter score is the 1-star appearance", 10, StarportCatalog.computePower(fresh))

        val freshBonuses = StarportCatalog.computeBonuses(fresh)
        assertTrue("Base rookie atk should allow clearing stage 1, got ${freshBonuses.atkFlat}", freshBonuses.atkFlat >= 50)
        assertTrue("Base rookie wall HP >= 1200, got ${freshBonuses.wallMaxHp}", freshBonuses.wallMaxHp >= 1200)

        // Veteran demo account remains available via Settings 1-click switcher
        val vet = StarportCatalog.demoVeteranSaveState(nowEpochSec = 1_796_700_000L)
        assertEquals(3, vet.gemPresets.size)
        vet.gemPresets.forEach { preset ->
            assertEquals(6, preset.size)
            EquipSlot.entries.forEach { slot -> assertEquals(5, preset[slot]?.size) }
        }
        val vetPower = StarportCatalog.computePower(vet)
        assertTrue("Veteran demo power should exceed 20,000, got $vetPower", vetPower > 20_000)
        val vetBonuses = StarportCatalog.computeBonuses(vet)
        assertTrue(vetBonuses.atkFlat > 320)
        assertTrue(vetBonuses.wallMaxHp > 3200)
        assertTrue(vetBonuses.critRate in 0.16f..0.85f)
    }

    @Test
    fun soloBattleFiresCommanderRifleDraftsAirdropsAndSummonsMech() {
        val save = StarportCatalog.defaultSaveState(1_796_700_000L)
        val bonuses = StarportCatalog.computeBonuses(save)
        val stage = StarportCatalog.stageMap.getValue(7)
        val sim = BattleSimulation(seed = 1337L)
        sim.start(stage, bonuses, save.skillLevels, coop = false, customSeed = 1337L)

        assertTrue(sim.running)
        assertEquals(1, sim.wave)
        assertTrue(sim.enemies.isNotEmpty())
        // Opening spawns must belong to stage 7's lineup.
        val allowed = stage.fullLineup.toSet()
        assertTrue(sim.enemies.all { it.spec.id in allowed })

        // Step 6 seconds at 30 Hz and confirm rifle fires and deals damage
        var sawMuzzleOrRecoil = false
        repeat(180) {
            sim.step(1f / 30f)
            if (sim.commanderRecoil > 0f || sim.muzzleFlash > 0f) sawMuzzleOrRecoil = true
            if (sim.overlay == BattleOverlay.DRAFT) sim.pickDraft(0)
        }
        assertTrue("Commander sci-fi rifle should fire & trigger recoil/muzzle flash", sawMuzzleOrRecoil)
        assertTrue("Rifle should accumulate DPS", (sim.dpsMap["gun"] ?: 0f) > 0f)

        // Verify 3-choose-1 draft pauses solo battle, refreshes once, and resumes on pick
        sim.openDraft(forceShowcase = true)
        assertEquals(BattleOverlay.DRAFT, sim.overlay)
        assertTrue(sim.paused)
        assertEquals(3, sim.draftOptions.size)
        val beforeRefresh = sim.freeRefreshLeft
        assertTrue(sim.refreshDraft())
        assertEquals(beforeRefresh - 1, sim.freeRefreshLeft)
        sim.pickDraft(1)
        assertEquals(BattleOverlay.NONE, sim.overlay)
        assertFalse(sim.paused)

        // Verify orbital airdrop pod flow
        sim.openAirdrop(3)
        assertEquals(BattleOverlay.AIRDROP, sim.overlay)
        assertTrue(sim.airdropPodActive)
        assertEquals(3, sim.airdropRewards.size)
        sim.claimAirdrop()
        assertFalse(sim.airdropPodActive)
        assertEquals(BattleOverlay.NONE, sim.overlay)

        // Verify heavy mech summon is disabled in Free Trial Edition (OFFLINE_ONLY), enabled in online edition
        sim.chargeMechFull()
        if (BuildConfig.OFFLINE_ONLY) {
            assertFalse("Free Trial edition must completely disable Mech summoning!", sim.summonMech())
            assertEquals(0f, sim.mechActiveSec, 0.001f)
        } else {
            assertTrue(sim.summonMech())
            assertTrue(sim.mechActiveSec >= 19.5f)
        }

        // Verify finish builds clean summary
        var callbackSummary: BattleResultSummary? = null
        sim.onBattleFinished = { callbackSummary = it }
        sim.finish(victory = true)
        assertNotNull(callbackSummary)
        assertEquals(BattleOverlay.RESULT, sim.overlay)
        assertTrue(callbackSummary!!.stars in 1..3)
    }

    @Test
    fun coopDraftDoesNotPauseBattleAndAutoPicksAfterCountdown() {
        val save = StarportCatalog.defaultSaveState(1_796_700_000L)
        val bonuses = StarportCatalog.computeBonuses(save)
        val stage = StarportCatalog.stageMap.getValue(7)
        val sim = BattleSimulation(seed = 2026L)
        sim.start(stage, bonuses, save.skillLevels, coop = true, customSeed = 2026L)

        sim.openDraft(forceShowcase = true)
        assertEquals(BattleOverlay.DRAFT, sim.overlay)
        assertFalse("2P co-op draft must NOT hard-pause teammates", sim.paused)

        val expectedAutoTitle = sim.draftOptions[sim.hoverDraftIndex].title
        val beforeAffixes = sim.selectedAffixes.size
        val t0 = sim.elapsedSec
        repeat(210) { sim.step(0.05f) } // 10.5s simulated
        assertTrue("Co-op battle timer should keep running during draft", sim.elapsedSec > t0 + 5f)
        assertTrue(
            "Co-op draft should auto-pick hovered affix '$expectedAutoTitle' after 10s countdown",
            sim.selectedAffixes.size > beforeAffixes && expectedAutoTitle in sim.selectedAffixes,
        )
    }

    @Test
    fun bossIsImmuneToInstantKillAndTeleportProcs() {
        val stage = StarportCatalog.stageMap.getValue(5)
        val bossSpec = StarportCatalog.enemyMap.getValue(stage.bossId)
        val extremeBonuses = CombatBonuses(
            atkFlat = 50,
            critRate = 0f,
            instantKillChance = 10f, // deliberately extreme to guarantee roll if unguarded
            teleportChance = 10f,
        )
        val sim = BattleSimulation(seed = 99L)
        sim.start(stage, extremeBonuses, mapOf("gun" to 1), coop = false, customSeed = 99L)
        sim.enemies.clear()
        val boss = BattleSimulation.LiveEnemy(
            id = 9999,
            spec = bossSpec,
            x = 0f,
            z = 1.2f,
            y = 0f,
            hp = 500_000f,
            maxHp = 500_000f,
            shield = 0f,
            maxShield = 0f,
            blocksLeft = 0,
        )
        sim.enemies.add(boss)

        repeat(90) { sim.step(1f / 30f) } // 3s of bullets hitting Boss
        assertTrue("Boss must survive instant-kill procs", boss.hp > 400_000f)
        assertTrue("Boss must NOT be teleported back to SPAWN_Z", boss.z < 1.3f)
    }

    @Test
    fun stage1VanguardSurvivesOpeningAndWeaponsRespectDistinctRanges() {
        // Distinct proportional engagement range tiers: Rifle (`gun`) has the MAXIMUM 95% curved-arc range, every active skill strictly smaller!
        val ranges = mapOf(
            "gun" to 2.71f, "thermo" to 1.873f, "cryo" to 1.873f, "arc" to 2.294f,
            "crawler" to 2.456f, "antimatter" to 2.26f, "napalm" to 1f,
            "orbital_laser" to 2.132f, "singularity" to 1.66f, "zero_field" to 1.744f,
            "swarm_drone" to 2.26f, "quantum_orb" to 1.549f, "vibro_blade" to 1.646f,
            "star_barrage" to 2.41f,
        )
        for ((id, range) in ranges) {
            val absolute = BattleSimulation.engagementRangeZ(id)
            assertEquals(id, range, absolute - BattleSimulation.WALL_Z, .00001f)
            assertTrue(BattleSimulation.isWithinArcRange(0f, absolute - .001f, 0f, absolute))
            assertFalse(BattleSimulation.isWithinArcRange(0f, absolute + .001f, 0f, absolute))
        }
        StarportCatalog.skills.filter { it.id != "gun" }.forEach { sk ->
            assertTrue(
                "Active skill ${sk.id} range (${BattleSimulation.engagementRangeZ(sk.id)}) must be strictly smaller than rifle (${BattleSimulation.GUN_RANGE_Z})",
                BattleSimulation.engagementRangeZ(sk.id) < BattleSimulation.GUN_RANGE_Z,
            )
        }
        // True curved-arc range check: centerline z=2.82 IS in 95% arc, while far flank corner (x=0.88, z=2.82) is OUTSIDE the curve!
        assertTrue(BattleSimulation.isWithinArcRange(0f, 2.82f, 0f, BattleSimulation.GUN_RANGE_Z))
        assertFalse(BattleSimulation.isWithinArcRange(0.88f, 2.82f, 0f, BattleSimulation.GUN_RANGE_Z))

        val save = StarportCatalog.defaultSaveState(1_796_700_000L)
        val bonuses = StarportCatalog.computeBonuses(save)
        val stage1 = StarportCatalog.stageMap.getValue(1)
        val sim = BattleSimulation(seed = 777L)
        sim.start(stage1, bonuses, save.skillLevels, coop = false, customSeed = 777L)

        // Three opening enemies share the gate line, with independent horizontal positions.
        assertEquals(3, sim.waveTotalSpawn)
        assertEquals(3, sim.enemies.size)
        assertTrue("Every Wave 1 enemy must spawn at far rift portal edge (z >= 2.80)", sim.enemies.all { it.z >= BattleSimulation.SPAWN_Z - 0.05f })
        // Advance 4.0s so portal enemies march into the 85% rifle range (z <= 2.55) and engage!
        val seenVfx = mutableSetOf<BattleSimulation.VfxKind>()
        var sawPositiveDamagePopup = false
        repeat(120) {
            sim.step(1f / 30f)
            sim.pendingVfx.forEach { ev ->
                seenVfx.add(ev.kind)
                if ((ev.kind == BattleSimulation.VfxKind.HIT || ev.kind == BattleSimulation.VfxKind.CRIT_HIT) && ev.damage > 0) {
                    sawPositiveDamagePopup = true
                }
            }
            sim.pendingVfx.clear()
        }
        assertTrue("Stage 1 opening 3 enemies must march visibly without instant-deletion; remaining=${sim.enemies.size}", sim.enemies.size >= 1)
        assertTrue("Must emit MUZZLE VFX", BattleSimulation.VfxKind.MUZZLE in seenVfx)
        assertTrue("Must emit HIT or CRIT_HIT VFX", BattleSimulation.VfxKind.HIT in seenVfx || BattleSimulation.VfxKind.CRIT_HIT in seenVfx)
        assertTrue("HIT/CRIT_HIT VfxEvent must carry damage > 0 for 3D floating damage popups", sawPositiveDamagePopup)

        // Rifle must NOT fire at an enemy strictly outside GUN_RANGE_Z
        sim.enemies.clear()
        sim.bullets.clear()
        sim.cooldowns["gun"] = 0f
        sim.cooldowns["thermo"] = 99f
        sim.cooldowns["cryo"] = 99f
        sim.cooldowns["arc"] = 99f
        val farBug = BattleSimulation.LiveEnemy(
            id = 8888,
            spec = StarportCatalog.enemyMap.getValue("sw_grub"),
            x = 0f,
            z = BattleSimulation.GUN_RANGE_Z + 0.55f,
            y = 0f,
            hp = 10_000f,
            maxHp = 10_000f,
            shield = 0f,
            maxShield = 0f,
            blocksLeft = 0,
        )
        sim.enemies.add(farBug)
        sim.step(0.05f)
        assertTrue("Rifle must hold fire beyond GUN_RANGE_Z", sim.bullets.none { it.sourceSkill == "gun" })
    }

    @Test
    fun stageUnlockProgressionAndGun85PercentRangeAndSupportMercs() {
        // 1. Fresh account: ONLY Stage 1 unlocked; Stage 2+ locked until previous stage cleared
        val fresh = StarportCatalog.freshStarterSaveState(1_796_700_000L)
        assertTrue(StarportCatalog.isStageUnlocked(fresh, 1))
        assertFalse(StarportCatalog.isStageUnlocked(fresh, 2))
        assertFalse(StarportCatalog.isStageUnlocked(fresh, 5))
        assertEquals(1, StarportCatalog.highestUnlockedStageId(fresh))

        // Clearing Stage 1 unlocks Stage 2 while Stage 3 stays locked
        val afterStage1 = fresh.copy(stageStars = mapOf(1 to 2))
        assertTrue(StarportCatalog.isStageUnlocked(afterStage1, 1))
        assertTrue(StarportCatalog.isStageUnlocked(afterStage1, 2))
        assertFalse(StarportCatalog.isStageUnlocked(afterStage1, 3))
        assertEquals(2, StarportCatalog.highestUnlockedStageId(afterStage1))

        // 2. Commander rifle range = MAX 95% of full 3.0-depth map (2.85f curved arc) and reaches target at z = 2.80f!
        assertEquals(BattleSimulation.ARENA_DEPTH * 0.95f, BattleSimulation.GUN_RANGE_Z, 0.01f)
        val bonuses = StarportCatalog.computeBonuses(fresh)
        val stage1 = StarportCatalog.stageMap.getValue(1)
        val sim = BattleSimulation(seed = 4242L)
        sim.start(stage1, bonuses, fresh.skillLevels, coop = false, customSeed = 4242L)
        sim.enemies.clear()
        sim.bullets.clear()
        sim.cooldowns["gun"] = 0f
        sim.cooldowns["thermo"] = 99f
        sim.cooldowns["cryo"] = 99f
        sim.cooldowns["arc"] = 99f
        val target95 = BattleSimulation.LiveEnemy(
            id = 7777,
            spec = StarportCatalog.enemyMap.getValue("sw_grub"),
            x = 0f,
            z = 2.80f,
            y = 0f,
            hp = 50_000f,
            maxHp = 50_000f,
            shield = 0f,
            maxShield = 0f,
            blocksLeft = 0,
        )
        sim.enemies.add(target95)
        repeat(45) { sim.step(1f / 30f) } // 1.5s flight -> bullets must hit enemy at 95% map depth (z = 2.80)!
        assertTrue("Commander rifle must hit targets at 95% curved-arc map depth (z=2.80)", target95.hp < 50_000f)
        assertTrue("Commander rifle should be primary DPS over support mercs", (sim.dpsMap["gun"] ?: 0f) > (sim.dpsMap["cryo"] ?: 0f) * 3f)
    }

    @Test
    fun fourSkillSlotCapGunTreeMutualExclusionAndHighTierEntries() {
        val vet = StarportCatalog.demoVeteranSaveState(1_796_700_000L)
        val bonuses = StarportCatalog.computeBonuses(vet)
        val stage = StarportCatalog.stageMap.getValue(7)
        val sim = BattleSimulation(seed = 20261209L)
        sim.start(stage, bonuses, vet.skillLevels, coop = false, customSeed = 20261209L)

        // 1. Draft 22 times: activeSkills must NEVER exceed MAX_ACTIVE_SKILLS (4), and physical split vs elemental stays mutually exclusive!
        var sawHighTierCard = false
        repeat(22) {
            sim.openDraft(forceShowcase = false)
            assertEquals(BattleOverlay.DRAFT, sim.overlay)
            assertTrue("Draft must present 3 cards", sim.draftOptions.size == 3)
            if (sim.gunSplit) {
                assertTrue(
                    "Physical split must lock out elemental bullet conversions",
                    sim.draftOptions.none { it.id in (BattleSimulation.BULLET_FIRE_BRANCH_IDS + BattleSimulation.BULLET_ICE_BRANCH_IDS + BattleSimulation.BULLET_ELEC_BRANCH_IDS) },
                )
            }
            if (sim.gunElement != ElementType.PHYSICAL) {
                val forbidden = when (sim.gunElement) {
                    ElementType.FIRE -> BattleSimulation.BULLET_SPLIT_BRANCH_IDS + BattleSimulation.BULLET_ICE_BRANCH_IDS + BattleSimulation.BULLET_ELEC_BRANCH_IDS + "evo_fire_gun"
                    ElementType.ICE -> BattleSimulation.BULLET_SPLIT_BRANCH_IDS + BattleSimulation.BULLET_FIRE_BRANCH_IDS + BattleSimulation.BULLET_ELEC_BRANCH_IDS + "evo_ice_gun"
                    ElementType.ELECTRIC -> BattleSimulation.BULLET_SPLIT_BRANCH_IDS + BattleSimulation.BULLET_FIRE_BRANCH_IDS + BattleSimulation.BULLET_ICE_BRANCH_IDS + "evo_elec_gun"
                    else -> emptySet()
                }
                assertTrue(
                    "Elemental bullet (${sim.gunElement}) must lock out all other elemental bullets and physical split tree",
                    sim.draftOptions.none { it.id in forbidden },
                )
            }
            // Prefer golden high-tier cards when offered, otherwise gun upgrades or slot fills
            val pickIdx = sim.draftOptions.indexOfFirst { it.isEvolution }.takeIf { it >= 0 }
                ?: sim.draftOptions.indexOfFirst { it.id == "gun_burst_plus" || it.id == "gun_dmg" || it.id == "gun_split" }.takeIf { it >= 0 }
                ?: 0
            if (sim.draftOptions[pickIdx].isEvolution) sawHighTierCard = true
            sim.pickDraft(pickIdx)
            assertTrue(
                "Active skills (${sim.activeSkills.size}) must never exceed MAX_ACTIVE_SKILLS (4)",
                sim.activeSkills.size <= BattleSimulation.MAX_ACTIVE_SKILLS,
            )
        }
        assertEquals(BattleSimulation.MAX_ACTIVE_SKILLS, sim.activeSkills.size)
        assertTrue("Expected at least one ★ 高阶词条 golden card or burst upgrade across 22 drafts", sawHighTierCard || sim.gunBurst >= 2 || sim.gunDmgTier >= 1)
    }

    @Test
    fun eliteKillDropsPhysicalSupplyPodTapToOpenAndWallBlocksCounterAttack() {
        val stage = StarportCatalog.stageMap.getValue(3)
        val bonuses = CombatBonuses(atkFlat = 500, wallMaxHp = 3000, wallBlocks = 3)
        val sim = BattleSimulation(seed = 888L)
        sim.start(stage, bonuses, mapOf("gun" to 10), coop = false, customSeed = 888L)
        assertEquals(3, sim.wallBlocksLeft)

        // 1. Place a low-HP Elite right in front of the commander and let rifle finish it -> physical 3D supply pod drops!
        sim.enemies.clear()
        val eliteSpec = StarportCatalog.enemyMap.getValue(stage.eliteId)
        val elite = BattleSimulation.LiveEnemy(
            id = 5001,
            spec = eliteSpec,
            x = 0.12f,
            z = 1.10f,
            y = 0f,
            hp = 10f,
            maxHp = 5000f,
            shield = 0f,
            maxShield = 0f,
            blocksLeft = 0,
        )
        sim.enemies.add(elite)
        repeat(30) {
            sim.step(1f / 30f)
            if (sim.overlay == BattleOverlay.DRAFT) sim.pickDraft(0)
        }
        val pod = sim.activeSupplyPod
        assertNotNull("Killing an Elite must drop a physical 3D supply pod on the tabletop", pod)
        assertTrue("Elite supply pod must roll 1..3 roulette upgrades, got ${pod!!.rewardCount}", pod.rewardCount in 1..3)

        // Tapping right on the landed 3D pod opens the Airdrop Roulette immediately!
        assertEquals(BattleOverlay.NONE, sim.overlay)
        assertTrue(sim.tryOpenSupplyPodAt(pod.x, pod.z))
        assertNull(sim.activeSupplyPod)
        assertEquals(BattleOverlay.AIRDROP, sim.overlay)
        assertEquals(pod.rewardCount, sim.airdropRewards.size)
        sim.claimAirdrop()
        assertEquals(BattleOverlay.NONE, sim.overlay)

        // 2. Wall Immunity Block absorbs melee hit at WALL_Z with 0 HP lost & counters attacker!
        sim.enemies.clear()
        val hpBefore = sim.hp
        val attacker = BattleSimulation.LiveEnemy(
            id = 5002,
            spec = StarportCatalog.enemyMap.getValue("sw_grub"),
            x = 0f,
            z = BattleSimulation.WALL_Z,
            y = 0f,
            hp = 10_000f,
            maxHp = 10_000f,
            shield = 0f,
            maxShield = 0f,
            blocksLeft = 0,
            attackCooldown = 0.01f,
        )
        sim.enemies.add(attacker)
        sim.step(0.05f)
        assertEquals("Wall immunity block should decrement from 3 to 2", 2, sim.wallBlocksLeft)
        assertEquals("Wall HP must take 0 damage when blocked", hpBefore, sim.hp, 0.01f)
        assertTrue("Wall block must counter-shock attacker", attacker.hp < 10_000f)
    }

    @Test
    fun skillsStartEmptyMetaLevelGatedLearnBeforeUpgradeAndMaxFourSlots() {
        val fresh = StarportCatalog.freshStarterSaveState(1_796_700_000L)
        assertEquals(1, fresh.commanderLevel)
        // Meta unlock gates: Lv.1 unlocks exactly 4 starter active skills; Lv.18 unlocks all 13 base active skills!
        val lv1Unlocked = StarportCatalog.unlockedActiveSkills(1).map { it.id }.toSet()
        assertEquals(setOf("thermo", "cryo", "arc", "crawler"), lv1Unlocked)
        assertFalse(StarportCatalog.isSkillUnlocked(1, "antimatter"))
        assertTrue(StarportCatalog.isSkillUnlocked(2, "antimatter"))
        assertFalse(StarportCatalog.isSkillUnlocked(10, "star_barrage"))
        assertEquals(13, StarportCatalog.unlockedActiveSkills(18).size)

        val bonuses = StarportCatalog.computeBonuses(fresh)
        val stage1 = StarportCatalog.stageMap.getValue(1)
        val sim = BattleSimulation(seed = 2026L)
        sim.start(stage1, bonuses, fresh.skillLevels, coop = false, customSeed = 2026L, commanderLv = 1)

        // 1. Battle MUST start with ZERO active skills (only main rifle fires until player learns a skill!)
        assertTrue("Active skills must start empty (0/4), got ${sim.activeSkills}", sim.activeSkills.isEmpty())

        // 2. First draft: MUST offer at least 2 "学习 · XXX" cards from Lv.1 unlocked pool, ZERO locked skills, ZERO unlearned upgrades!
        sim.openDraft()
        assertEquals(3, sim.draftOptions.size)
        assertTrue("First draft must offer >= 2 learnable skills", sim.draftOptions.count { it.isNewLearn } >= 2)
        sim.draftOptions.forEach { opt ->
            if (opt.skillId != "gun") {
                assertTrue("Lv.1 draft must NEVER offer locked skill ${opt.skillId}", opt.skillId in lv1Unlocked)
                if (!opt.isNewLearn) {
                    assertTrue("Upgrade card ${opt.id} must NOT appear before learning ${opt.skillId}", opt.skillId in sim.activeSkills)
                }
            }
        }

        // 3. Learn all 4 Lv.1 skills, then verify subsequent drafts NEVER offer new learn cards and ONLY upgrade learned skills/gun!
        repeat(18) {
            if (sim.overlay != BattleOverlay.DRAFT) sim.openDraft()
            sim.draftOptions.forEach { opt ->
                if (opt.skillId != "gun") {
                    assertTrue("Locked skill ${opt.skillId} leaked at Lv.1", opt.skillId in lv1Unlocked)
                    if (!opt.isNewLearn) {
                        assertTrue("Upgrade ${opt.id} offered for unlearned skill ${opt.skillId}", opt.skillId in sim.activeSkills)
                    }
                }
            }
            val learnIdx = sim.draftOptions.indexOfFirst { it.isNewLearn }
            val pickIdx = if (learnIdx >= 0) learnIdx else 0
            sim.pickDraft(pickIdx)
            assertTrue("Active skills must never exceed 4", sim.activeSkills.size <= BattleSimulation.MAX_ACTIVE_SKILLS)
        }
        assertEquals(BattleSimulation.MAX_ACTIVE_SKILLS, sim.activeSkills.size)
        sim.openDraft()
        assertTrue("Once 4 slots are full, ZERO new learn cards may appear", sim.draftOptions.none { it.isNewLearn })
    }

    @Test
    fun commanderBulletsSpawnFromRaisedRifleMuzzleAndDifficultyHasRealPressure() {
        val fresh = StarportCatalog.freshStarterSaveState(1_796_700_000L)
        val bonuses = StarportCatalog.computeBonuses(fresh)
        val stage1 = StarportCatalog.stageMap.getValue(1)
        val stage2 = StarportCatalog.stageMap.getValue(2)

        val sim = BattleSimulation(seed = 555L)
        sim.start(stage1, bonuses, fresh.skillLevels, coop = false, customSeed = 555L, commanderLv = 1)
        val s1GrubHp = sim.enemies.first { it.spec.id == "sw_grub" || it.spec.tier == EnemyTier.NORMAL }.maxHp
        assertTrue("Stage 1 minion HP should require ~8 rifle shots under Rule 3 0.24 coeff (>= 90), got $s1GrubHp", s1GrubHp >= 90f)

        // Advance until first portal monster enters rifle range (z <= 2.55), then verify raised muzzle spawn & 3D downward slope!
        sim.enemies.first().z = 1.60f
        sim.bullets.clear()
        sim.cooldowns["gun"] = 0f
        sim.step(0.005f)
        val b = sim.bullets.firstOrNull { it.sourceSkill == "gun" }
        assertNotNull("Commander rifle must spawn bullet", b)
        assertTrue("Bullet must spawn at raised rifle barrel height (y >= 0.34), got ${b!!.y}", b.y >= 0.34f)
        assertTrue("Bullet must spawn right at barrel tip (z <= 0.15), got ${b.z}", b.z <= 0.15f)
        assertTrue("Bullet toward ground target must slope downward in 3D (vy < 0), got ${b.vy}", b.vy < 0f)

        // The tutorial stages share the first five-stage HP value.
        val sim2 = BattleSimulation(seed = 555L)
        sim2.start(stage2, bonuses, fresh.skillLevels, coop = false, customSeed = 555L, commanderLv = 1)
        val s2MinionHp = sim2.enemies.first { it.spec.tier == EnemyTier.NORMAL }.maxHp
        assertEquals("Stages 1 and 2 must share opening HP", s1GrubHp, s2MinionHp, 0f)
        assertTrue("Tier 2 Stage 11 scale must jump >= 2.1x above Stage 1!", BattleSimulation.stageScaleFor(11) >= BattleSimulation.stageScaleFor(1) * 2.1f)
    }

    @Test
    fun all242AuthenticBaseGemsAndRarityValuesWireIntoCombatBonuses() {
        assertEquals("Must have exact 242 authentic non-seasonal base gems from final_unified.json!", 242, StarportCatalog.affixByKey.size)
        assertTrue(StarportCatalog.affixPool.any { it.key == "wall_imm" })
        val tmplGunDmg = StarportCatalog.affixPool.first { it.key == "gun_dmg" }
        val r1 = StarportCatalog.createGemFromTemplate(tmplGunDmg, rarity = 1, uid = "g1")
        val r5 = StarportCatalog.createGemFromTemplate(tmplGunDmg, rarity = 5, uid = "g5")
        val r7 = StarportCatalog.createGemFromTemplate(tmplGunDmg, rarity = 7, uid = "g7")
        assertTrue("Rarity 5 (${r5.value}) must exceed Rarity 1 (${r1.value})", r5.value > r1.value * 3f)
        assertTrue("Rarity 7 (${r7.value}) must exceed Rarity 5 (${r5.value})", r7.value > r5.value * 1.25f)

        // Socket authentic base-game affixes across all 6 slots and verify EVERY ONE wires cleanly into CombatBonuses!
        val keys = listOf(
            "out_dmg_g", "gun_dmg", "full_hp_dmg", "status_dmg", "drone_kill_cd_p",
            "cc_ext", "kill_heal_wall", "ignore_dr", "wind_dmg", "energy_dmg", "wall_imm",
            "wall_hp_dr_h", "first5_dmg_h", "low_wall_dmg_ag", "near_wall_dmg_b", "expl_dmg_h", "phys_dmg_a",
        )
        val bySlot = EquipSlot.entries.associateWith { mutableListOf<GemItem>() }
        keys.forEachIndexed { idx, k ->
            val af = StarportCatalog.affixPool.first { it.key == k }
            val list = bySlot.getValue(af.slot)
            list.add(StarportCatalog.createGemFromTemplate(af, rarity = 6, uid = "test_$idx", colIndex = list.size))
        }
        val save = StarportCatalog.freshStarterSaveState(1_796_700_000L).copy(
            gemPresets = listOf(bySlot, bySlot, bySlot),
        )
        val b = StarportCatalog.computeBonuses(save)
        assertTrue("outputDmgBonus must be > 0", b.outputDmgBonus > 0.05f)
        assertTrue("gunDmgBonus must be > 0", b.gunDmgBonus > 0.05f)
        assertTrue("fullHpDmgBonus must be > 0", b.fullHpDmgBonus > 0.05f)
        assertTrue("statusDmgBonus must be > 0", b.statusDmgBonus > 0.05f)
        assertTrue("killCdReduce must be > 0", b.killCdReduce > 0.01f)
        assertTrue("ccDurationBonus must be > 0", b.ccDurationBonus > 0.05f)
        assertTrue("killHealWallFlat must be >= 4 (actual=${b.killHealWallFlat})", b.killHealWallFlat >= 4f)
        assertTrue("ignoreSoftDr must be >= 0.50", b.ignoreSoftDr >= 0.50f)
        assertTrue("windDmgBonus must be > 0", b.windDmgBonus > 0.05f)
        assertTrue("energyDmgBonus must be > 0", b.energyDmgBonus > 0.05f)
        assertTrue("wallBlocks from wall_imm must be >= 5", b.wallBlocks >= 5)
        assertTrue("wall_hp_dr_h must add BOTH wallMaxHp and flatWallDr", b.wallMaxHp >= 2200 && b.flatWallDr >= 10)
        assertTrue("first5WaveDmgBonus must be > 0", b.first5WaveDmgBonus > 0.50f)
        assertTrue("lowWallHpDmgBonus must be > 0", b.lowWallHpDmgBonus > 0.30f)
        assertTrue("nearWall400DmgBonus must be > 0", b.nearWall400DmgBonus > 0.25f)
        assertTrue("allExplosionDmgBonus must be > 0", b.allExplosionDmgBonus > 0.12f)
        assertTrue("physDmgBonus must be > 0", b.physDmgBonus > 0.12f)
    }

    @Test
    fun equipmentAscensionCostNeverZeroAndResonanceScalesStats() {
        val fresh = StarportCatalog.freshStarterSaveState(1_796_700_000L)
        EquipSlot.entries.forEach { slot ->
            val eq = fresh.equipSlots.getValue(slot)
            assertEquals(0, eq.rarity)
            assertEquals(1, eq.grade)
            assertTrue("Starter grade upgrade requires stones", GearForging.upgradeCost(eq) > 0)
        }
        val full20 = fresh.copy(
            equipSlots = EquipSlot.entries.associateWith { EquipSlotState(it, level = 20, rarity = 5) },
        )
        val (lvRes, rarRes) = StarportCatalog.computeGearResonance(full20)
        assertEquals(3, lvRes)
        assertEquals(3, rarRes)
        val bon = StarportCatalog.computeBonuses(full20)
        assertEquals(3, bon.gearLevelResonanceTier)
        assertEquals(3, bon.gearRarityResonanceTier)
        assertTrue("Gear resonance must boost atkPct", bon.atkPct >= 0.12f)
    }

    @Test
    fun skillLv31PiercesFireImmunityAndSkinCoreWallPassivesFire() {
        val stage = StarportCatalog.stageMap.getValue(3)
        val magmaSpec = StarportCatalog.enemyMap.getValue("si_magma")
        assertTrue(magmaSpec.immuneFire)

        // 1. Thermo Lv.10 deals 0 fire damage to fire-immune si_magma; Thermo Lv.31 pierces fire immunity!
        val baseBonuses = CombatBonuses(atkFlat = 200, critRate = 0f, wallMaxHp = 5000)
        val simLow = BattleSimulation(seed = 101L)
        simLow.start(stage, baseBonuses, mapOf("gun" to 1, "thermo" to 10), coop = false, customSeed = 101L)
        simLow.enemies.clear()
        val mLow = BattleSimulation.LiveEnemy(1, magmaSpec, 0f, 1.0f, 0f, 50_000f, 50_000f, 0f, 0f, 0)
        simLow.enemies.add(mLow)
        simLow.activeSkills.add("thermo")
        simLow.cooldowns["gun"] = 99f
        simLow.cooldowns["thermo"] = 0f
        repeat(30) { simLow.step(1f / 30f) }
        assertEquals("Thermo Lv.10 must be fully immune on si_magma", 50_000f, mLow.hp, 0.01f)

        val sim31 = BattleSimulation(seed = 101L)
        sim31.start(stage, baseBonuses, mapOf("gun" to 1, "thermo" to 31), coop = false, customSeed = 101L)
        sim31.enemies.clear()
        val m31 = BattleSimulation.LiveEnemy(2, magmaSpec, 0f, 1.0f, 0f, 50_000f, 50_000f, 0f, 0f, 0)
        sim31.enemies.add(m31)
        sim31.activeSkills.add("thermo")
        sim31.cooldowns["gun"] = 99f
        sim31.cooldowns["thermo"] = 0f
        repeat(30) { sim31.step(1f / 30f) }
        assertTrue("Thermo Lv.31 must pierce fire immunity on si_magma! hp=${m31.hp}", m31.hp < 50_000f)

        // 2. Wall Thorns + Wall Frost Skin + Wall Repulsor (60% emergency pushback) all trigger cleanly on wall hit!
        val wallBonuses = CombatBonuses(
            atkFlat = 300,
            critRate = 0f,
            wallMaxHp = 1000,
            wallThornsLv = 3,
            wallRepulsorLv = 2,
            wallSkinId = "wall_frost",
        )
        val simWall = BattleSimulation(seed = 202L)
        simWall.start(stage, wallBonuses, mapOf("gun" to 1), coop = false, customSeed = 202L, battleMode = BattleModeConfig(startingHpRatio = 0.55f))
        simWall.enemies.clear()
        simWall.cooldowns["gun"] = 99f
        val attacker = BattleSimulation.LiveEnemy(
            3, StarportCatalog.enemyMap.getValue("sw_grub"),
            x = 0f, z = BattleSimulation.WALL_Z, y = 0f,
            hp = 20_000f, maxHp = 20_000f, shield = 0f, maxShield = 0f, blocksLeft = 0, attackCooldown = 0.01f,
        )
        simWall.enemies.add(attacker)
        simWall.step(0.05f)
        assertTrue("Wall thorns + repulsor must counter-damage attacker", attacker.hp < 20_000f)
        assertTrue("Wall frost + repulsor must freeze attacker", attacker.freezeTimer > 0f)
        assertTrue("Wall repulsor below 60% HP must trigger emergency defense and keep knockback distance scaled by -70%", attacker.z <= BattleSimulation.WALL_Z + 0.85f * BattleSimulation.KNOCKBACK_DISTANCE_SCALE + 0.01f)

        // The dragon skin is driven by successful thermal projectile hits, not rifle salvos.
        val crimsonBon = CombatBonuses(atkFlat = 200, critRate = 0f, commanderSkinId = "cmd_crimson", commanderSkinStar = 3)
        val simSkin = BattleSimulation(seed = 303L)
        simSkin.start(stage, crimsonBon, mapOf("gun" to 1, "thermo" to 1), coop = false, customSeed = 303L)
        simSkin.enemies.clear()
        simSkin.cooldowns["gun"] = 999f
        val crimsonTarget = BattleSimulation.LiveEnemy(4, StarportCatalog.enemyMap.getValue("sw_grub"), 0f, 1.5f, 0f, 100_000f, 100_000f, 0f, 0f, 0)
        simSkin.enemies.add(crimsonTarget)
        repeat(12) { simSkin.applyDamage(crimsonTarget, 1f, ElementType.PHYSICAL, "gun") }
        repeat(11) { simSkin.applyDamage(crimsonTarget, 1f, ElementType.FIRE, "thermo") }
        repeat(6) { simSkin.step(.05f) }
        assertTrue(simSkin.bullets.none { it.sourceSkill == "thermo" })
        simSkin.applyDamage(crimsonTarget, 1f, ElementType.FIRE, "thermo")
        repeat(5) { simSkin.step(.05f) }
        assertEquals("3★ dragon launches three paired waves", 6, simSkin.bullets.count {
            it.element == ElementType.FIRE && it.sourceSkill == "thermo" && it.isSplitChild
        })
    }

    @Test
    fun fiveGameplayModesAndChapterStarChestsWorkIndependently() {
        val stage = StarportCatalog.stageMap.getValue(1)
        val bonuses = CombatBonuses(atkFlat = 180, critRate = 0f, wallMaxHp = 3000)

        // Elemental Trial: FIRE skill deals ~3.27x more damage in FIRE trial than ICE trial!
        fun measureThermoDps(trialElement: ElementType): Float {
            val s = BattleSimulation(seed = 404L)
            s.start(stage, bonuses, mapOf("gun" to 1, "thermo" to 5), coop = false, customSeed = 404L, battleMode = BattleModeConfig(SortieMode.TRIAL, trialElement = trialElement))
            s.enemies.clear()
            s.enemies.add(BattleSimulation.LiveEnemy(10, StarportCatalog.enemyMap.getValue("sw_grub"), 0f, 1.2f, 0f, 200_000f, 200_000f, 0f, 0f, 0))
            s.activeSkills.add("thermo")
            s.cooldowns["gun"] = 99f
            s.cooldowns["thermo"] = 0f
            repeat(30) { s.step(1f / 30f) }
            return s.dpsMap["thermo"] ?: 0f
        }
        val fireInFire = measureThermoDps(ElementType.FIRE)
        val fireInIce = measureThermoDps(ElementType.ICE)
        assertTrue("FIRE trial ($fireInFire) must deal > 2.5× damage of ICE trial ($fireInIce)", fireInFire > fireInIce * 2.5f)

        // Elite (16 waves), Fog Maze (10 waves + relic + HP inheritance), Endless (999 waves)
        val simElite = BattleSimulation(seed = 505L)
        simElite.start(stage, bonuses, mapOf("gun" to 1), coop = false, battleMode = BattleModeConfig(SortieMode.ELITE))
        assertEquals(16, simElite.maxWaves)

        val simMaze = BattleSimulation(seed = 506L)
        simMaze.start(stage, bonuses, mapOf("gun" to 1), coop = false, battleMode = BattleModeConfig(SortieMode.FOG_MAZE, startingHpRatio = 0.65f, mazeRelicAtkBonus = 0.36f))
        assertEquals(10, simMaze.maxWaves)
        assertEquals(3000f * 0.65f, simMaze.hp, 2f)

        val simEndless = BattleSimulation(seed = 507L)
        simEndless.start(stage, bonuses, mapOf("gun" to 1), coop = false, battleMode = BattleModeConfig(SortieMode.ENDLESS))
        assertEquals(999, simEndless.maxWaves)

        // Chapter stars helper across Stages 1..5
        val saveCh1 = StarportCatalog.freshStarterSaveState(1_796_700_000L).copy(
            stageStars = mapOf(1 to 3, 2 to 3, 3 to 3, 4 to 3, 5 to 3),
        )
        assertEquals(15, StarportCatalog.chapterStars(saveCh1, 1))
        assertEquals(0, StarportCatalog.chapterStars(saveCh1, 2))
    }

    @Test
    fun cosmeticShardsAndCollectionAtkExcludeGunSkins() {
        val fresh = StarportCatalog.freshStarterSaveState(1_796_700_000L)
        assertEquals(0, StarportCatalog.computeSkinCollectionAtk(fresh))
        assertEquals(10, StarportCatalog.computePower(fresh))
        assertTrue(StarportCatalog.isCosmeticUnlocked(fresh, "cmd_dawn"))
        assertFalse(StarportCatalog.isCosmeticUnlocked(fresh, "cmd_crimson"))

        val unlockedCrimson = fresh.copy(cosmeticStars = mapOf("cmd_crimson" to 1))
        assertTrue(StarportCatalog.isCosmeticUnlocked(unlockedCrimson, "cmd_crimson"))
        assertEquals(18, StarportCatalog.computeSkinCollectionAtk(unlockedCrimson))
        assertTrue(StarportCatalog.computePower(unlockedCrimson) > 0)

        val starredCrimson = fresh.copy(cosmeticStars = mapOf("cmd_crimson" to 3))
        assertEquals(38, StarportCatalog.computeSkinCollectionAtk(starredCrimson))
    }

    @Test
    fun all150StagesScaleSmoothlyWithoutCliffAndRotateAll75Enemies() {
        val seenEnemies = mutableSetOf<String>()
        for (id in 1..150) {
            val st = StarportCatalog.stageMap.getValue(id)
            seenEnemies.addAll(st.fullLineup)
            if (id >= 2) {
                val prev = StarportCatalog.stageMap.getValue(id - 1)
                assertTrue("Stage $id recommendedPower (${st.recommendedPower}) must exceed Stage ${id - 1} (${prev.recommendedPower})", st.recommendedPower > prev.recommendedPower)
                assertTrue("Stage $id stageScale must exceed Stage ${id - 1}", BattleSimulation.stageScaleFor(id) > BattleSimulation.stageScaleFor(id - 1))
            }
            if (id >= 11) {
                assertTrue("Stage $id must carry >= 1 environmental mutator", st.mutators.isNotEmpty())
                assertTrue("Stage $id must carry counterHint", st.counterHint.isNotBlank())
            }
            if (id >= 51) {
                assertEquals("Late-game Stage $id must carry 2 mutators", 2, st.mutators.size)
            }
        }
        // Verify Stage 10 -> Stage 11 cliff is completely eliminated!
        val p10 = StarportCatalog.stageMap.getValue(10).recommendedPower
        val p11 = StarportCatalog.stageMap.getValue(11).recommendedPower
        assertTrue("Stage 11 ($p11) must scale smoothly from Stage 10 ($p10), not a 3x cliff", p11 < p10 * 1.4f)
        // Verify Stage 100 recommendedPower aligns 1:1 with real max computePower (~295k, NOT 1.4M!)
        val rec100 = StarportCatalog.stageMap.getValue(100).recommendedPower
        assertTrue("Stage 100 recommendedPower ($rec100) must align within reachable 260k..340k band", rec100 in 260_000..340_000)
        // Verify Stage 100 Pure-HP exponential escalation & Dual Boss (ZERO artificial Final-20 DR!)
        assertEquals("Final-20 artificial DR must be strictly 0 (pure HP scaling)", 0f, BattleSimulation.final20NormalSoftDr(100), 0.0001f)
        assertTrue("Stage 100 pure HP scale must exceed 180,000x", BattleSimulation.stageScaleFor(100) > 180_000f)
        assertTrue("Stage 100 Elite/Boss prestige HP boost must exceed 60x so 2% Boss HP actively binds the 150,000x ATK L2 cap!", BattleSimulation.eliteBossHpBoostForStage(100) > 60f)
        val s100EstBossHp = BattleSimulation.stageScaleFor(100) * 17_875f * BattleSimulation.eliteBossHpBoostForStage(100)
        val s100EstL2Cap = 10_042f * BattleSimulation.L2_PERCENT_ATK_CAP_MUL
        assertTrue(
            "At Stage 100, 2% of Boss HP (${s100EstBossHp * 0.02f}) MUST exceed 150,000x ATK L2 cap ($s100EstL2Cap) so L2 cap actively limits Boss melt!",
            s100EstBossHp * 0.02f > s100EstL2Cap * 2.0f
        )
        listOf(50, 75, 90, 95, 100).forEach { id ->
            assertTrue("Milestone Stage $id must have DUAL_BOSS mutator", StageMutator.DUAL_BOSS in StarportCatalog.stageMap.getValue(id).mutators)
        }
        assertEquals(75, seenEnemies.size)
        assertEquals(StarportCatalog.enemyMap.keys, seenEnemies)
        // Dynamic side-mode tier scaling T1..T15
        assertEquals(1, StarportCatalog.sideModeTier(StarportCatalog.freshStarterSaveState()))
        assertEquals(6, StarportCatalog.sideModeTier(StarportCatalog.freshStarterSaveState().copy(stageStars = mapOf(50 to 3))))
        assertEquals(11, StarportCatalog.sideModeTier(StarportCatalog.freshStarterSaveState().copy(stageStars = mapOf(100 to 3))))
    }

    @Test
    fun onlyGrievousWoundsHalvesRapidRegen() {
        val regenStage = StarportCatalog.stages.first { StageMutator.RAPID_REGEN in it.mutators }
        val sim = BattleSimulation(seed = 707L)
        sim.start(regenStage, CombatBonuses(atkFlat = 50, critRate = 0f), mapOf("gun" to 1), coop = false, customSeed = 707L)
        sim.enemies.clear()
        sim.cooldowns["gun"] = 99f
        val spec = StarportCatalog.enemyMap.getValue("sw_grub")
        val clean = BattleSimulation.LiveEnemy(1, spec, -0.3f, 2.5f, 0f, hp = 50_000f, maxHp = 100_000f, shield = 0f, maxShield = 0f, blocksLeft = 0)
        val burning = BattleSimulation.LiveEnemy(2, spec, 0.3f, 2.5f, 0f, hp = 50_000f, maxHp = 100_000f, shield = 0f, maxShield = 0f, blocksLeft = 0, burnTimer = 5f, burnDps = 0f)
        sim.enemies.add(clean)
        sim.enemies.add(burning)
        val wounded = clean.copy(id = 3, grievousTimer = 5f)
        val both = burning.copy(id = 4, grievousTimer = 5f)
        sim.enemies.addAll(listOf(wounded, both))

        repeat(30) { sim.step(1f / 30f) } // 1.0s simulated
        val cleanGain = clean.hp - 50_000f
        val burnGain = burning.hp - 50_000f
        assertTrue("Unburned enemy on RAPID_REGEN must heal significantly (~500), got $cleanGain", cleanGain > 420f)
        assertEquals(cleanGain, burnGain, .01f)
        assertEquals(cleanGain * .5f, wounded.hp - 50_000f, .2f)
        assertEquals(wounded.hp, both.hp, .01f)
    }

    @Test
    fun regenShieldBlocksFreezeRegeneratesAndRespondsToShieldBreakGem() {
        val shieldStage = StarportCatalog.stages.first { StageMutator.REGEN_SHIELD in it.mutators }
        val sim = BattleSimulation(seed = 808L)
        sim.start(shieldStage, CombatBonuses(atkFlat = 200, critRate = 0f), mapOf("gun" to 1), coop = false, customSeed = 808L)
        val firstEnemy = sim.enemies.first()
        assertTrue("REGEN_SHIELD stage must grant >= 35% maxHp energy shield", firstEnemy.maxShield >= firstEnemy.maxHp * 0.34f)

        // While shield > 0, freeze does NOT halt movement; after 8s damaged shield regenerates!
        sim.cooldowns["gun"] = 99f
        firstEnemy.freezeTimer = 5f
        firstEnemy.shield = firstEnemy.maxShield * 0.20f
        firstEnemy.shieldRegenTimer = 0.05f
        val zBefore = firstEnemy.z
        val shBefore = firstEnemy.shield
        sim.step(0.10f)
        assertTrue("Shielded enemy must ignore freeze and keep advancing", firstEnemy.z < zBefore)
        assertTrue("REGEN_SHIELD must regenerate shield on timer", firstEnemy.shield > shBefore)

        // Shield Break gem meaningfully accelerates shield destruction!
        fun shieldLostWith(shieldBrk: Float): Float {
            val s = BattleSimulation(seed = 909L)
            s.start(shieldStage, CombatBonuses(atkFlat = 500, critRate = 0f, shieldBreakBonus = shieldBrk), mapOf("gun" to 1, "arc" to 5), coop = false, customSeed = 909L)
            s.enemies.clear()
            val target = BattleSimulation.LiveEnemy(11, StarportCatalog.enemyMap.getValue("ae_shield"), 0f, 1.2f, 0f, hp = 500_000f, maxHp = 500_000f, shield = 200_000f, maxShield = 200_000f, blocksLeft = 0)
            s.enemies.add(target)
            s.activeSkills.add("arc")
            s.cooldowns["gun"] = 99f
            s.cooldowns["arc"] = 0f
            repeat(15) { s.step(1f / 30f) }
            return 200_000f - target.shield
        }
        val lostBase = shieldLostWith(0f)
        val lostGem = shieldLostWith(0.65f)
        assertTrue("Shield break gem ($lostGem) must strip far more shield than base ($lostBase)", lostGem > lostBase * 1.45f)
    }

    @Test
    fun defeatOnMutatorStageProducesTargetedSkillGemDiagnosis() {
        val regenStage = StarportCatalog.stages.first { StageMutator.RAPID_REGEN in it.mutators }
        val sim = BattleSimulation(seed = 1010L)
        sim.start(regenStage, CombatBonuses(atkFlat = 200, pctHpBurn = 0f), mapOf("gun" to 1), coop = false, customSeed = 1010L)
        sim.finish(victory = false)
        val res = sim.lastResult
        assertNotNull(res)
        val diagnosis = res!!.diagnosis
        assertTrue("RAPID_REGEN must explain the per-second healing rate: $diagnosis", diagnosis.contains("每秒回复最大生命的 0.5%") && diagnosis.contains("每秒最多 100 万"))
        assertTrue("RAPID_REGEN must explain the healing counter: $diagnosis", diagnosis.contains("重伤使实际回血减半"))
        assertTrue("RAPID_REGEN must explain the shield counter: $diagnosis", diagnosis.contains("感电或重伤可阻止回盾"))

        val stage100 = StarportCatalog.stageMap.getValue(100)
        val sim100 = BattleSimulation(seed = 1011L)
        sim100.start(stage100, CombatBonuses(atkFlat = 500), mapOf("gun" to 1), coop = false, customSeed = 1011L)
        sim100.finish(victory = true)
        assertTrue(sim100.lastResult!!.diagnosis.contains("第 101 关"))
        val sim150 = BattleSimulation(seed = 1012L)
        sim150.start(StarportCatalog.stageMap.getValue(150), CombatBonuses(), mapOf("gun" to 1), coop = false)
        sim150.finish(victory = true)
        assertTrue(sim150.lastResult!!.diagnosis.contains("150 关主线已完成"))
    }

    @Test
    fun lateGameBossDemandsCoreGemSynergiesOverRawFlatAtk() {
        val stage80 = StarportCatalog.stageMap.getValue(80)
        val bossSpec = StarportCatalog.enemyMap.getValue(stage80.bossId)

        fun simulateBossDamage(bonuses: CombatBonuses): Float {
            val sim = BattleSimulation(seed = 202680L)
            sim.start(stage80, bonuses, mapOf("gun" to 31), coop = false, customSeed = 202680L)
            sim.enemies.clear()
            val bossHp = 1_500_000_000f
            val boss = BattleSimulation.LiveEnemy(9001, bossSpec, 0f, 1.35f, 0f, bossHp, bossHp, 0f, 0f, 0)
            sim.enemies.add(boss)
            repeat(150) { sim.step(1f / 30f) } // 5.0 seconds of sustained fire
            return bossHp - boss.hp
        }

        val bruteForce = CombatBonuses(atkFlat = 4200, critRate = 0.15f, critDmg = 1.80f)
        val synergistic = CombatBonuses(
            atkFlat = 4200,
            atkPct = 0.45f,
            gunDmgBonus = 0.85f,
            critRate = 0.80f,
            critDmg = 4.30f,
            pctHpCrit = 0.16f,
            extraVolley = 2,
            bossDmgBonus = 0.65f,
            cdReduction = 0.40f,
        )
        val bruteDmg = simulateBossDamage(bruteForce)
        val synDmg = simulateBossDamage(synergistic)
        assertTrue("Synergistic build ($synDmg) must deal > 5x Boss DPS of raw flat ATK ($bruteDmg) at same atkFlat!", synDmg > bruteDmg * 5.0f)
    }

    @Test
    fun rebalancedEconomyPreventsBlueprintStarvationAndControlsFreePullInflation() {
        // Only levels consume blueprints. Grade improvements are paid with forge stones.
        val maxGearBpNeed = 6 * (0 until 60).sumOf { lv -> EquipSlotState(EquipSlot.HELMET, lv, 0).upgradeCostBlueprint }
        assertTrue("Max gear blueprint sink ($maxGearBpNeed) must stay <= 1,900", maxGearBpNeed <= 1_900)
        // 60 chapter chests give healthy blueprints (>= 700) without over-inflating free diamonds (<= 7,000)
        val chBp = 20 * StarportCatalog.chapterStarChests.sumOf { it.blueprints }
        val chDia = 20 * StarportCatalog.chapterStarChests.sumOf { it.diamonds }
        assertTrue("Chapter chests should provide >= 700 blueprints, got $chBp", chBp >= 700)
        assertTrue("Chapter chest diamonds ($chDia) should stay <= 7,000 to preserve 3-to-1 gem value", chDia <= 7_000)
    }

    @Test
    fun timedWaveDirectorSpawnsWave1ThreeExactLevelUpEliteAt130BossAt330EnrageAt830() {
        val stage = StarportCatalog.stageMap.getValue(1)
        val sim = BattleSimulation(seed = 20261210L)
        sim.start(stage, CombatBonuses(atkFlat = 50, critRate = 0f, wallMaxHp = 500_000), mapOf("gun" to 1), coop = false, customSeed = 20261210L)

        // 1. Wave 1 spawns STRICTLY 3 monsters at 0:00 -> killing all 3 grants EXACTLY 1 level-up (Lv.1 -> Lv.2)!
        assertEquals(3, sim.waveMinionCount(1, coop = false))
        assertEquals(3, sim.enemies.size)
        assertEquals(1, sim.level)
        sim.enemies.forEach { it.hp = 0f }
        sim.step(0.05f)
        assertEquals("Killing Wave 1's 3 monsters must level up EXACTLY to Lv.2!", 2, sim.level)
        assertEquals(BattleOverlay.DRAFT, sim.overlay)
        sim.pickDraft(0)

        // 2. Timed wave arrival: early interval 20s -> late interval 15s, strictly on clock even if prior wave alive!
        val simTimed = BattleSimulation(seed = 20261211L)
        simTimed.start(StarportCatalog.stageMap.getValue(5), CombatBonuses(atkFlat = 1, critRate = 0f, wallMaxHp = 5_000_000), mapOf("gun" to 1), coop = false, customSeed = 20261211L)
        simTimed.cooldowns["gun"] = 9999f
        simTimed.enemies.forEach { it.hp = 999_999f; it.z = 2.6f }
        val w2At = simTimed.waveStartTimeSec(2)
        val earlyGap = w2At - simTimed.waveStartTimeSec(1)
        val lateGap = simTimed.waveStartTimeSec(simTimed.maxWaves) - simTimed.waveStartTimeSec(simTimed.maxWaves - 1)
        assertEquals("Early wave interval must be ~20.0s", 20.0f, earlyGap, 0.25f)
        assertEquals("Late wave interval must tighten to ~15.0s", 15.0f, lateGap, 0.25f)
        assertTrue("Early interval ($earlyGap) must be strictly longer than late interval ($lateGap)", earlyGap > lateGap)
        // Step just past Wave 2 time (20s) without killing Wave 1 enemies!
        val stepsToW2 = (w2At / 0.05f).toInt() + 2
        repeat(stepsToW2) {
            simTimed.step(0.05f)
            if (simTimed.overlay == BattleOverlay.DRAFT) simTimed.pickDraft(0)
        }
        assertEquals("Wave 2 MUST spawn on schedule (~20s) even while Wave 1 monsters remain alive!", 2, simTimed.wave)

        // 3. The nominal wave 20 start is 05:30. Elite, boss and enrage have their own clocks.
        assertEquals(20, simTimed.maxWaves)
        assertEquals(1000, simTimed.totalRunMonsters)
        assertEquals(90f, simTimed.eliteSpawnTimeSec(), 0.01f)
        assertEquals(210f, simTimed.bossSpawnTimeSec(), 0.01f)
        assertEquals(510f, BattleSimulation.BOSS_ENRAGE_TIME_SEC, 0.01f)
        val finalWaveSec = simTimed.waveStartTimeSec(simTimed.maxWaves)
        assertEquals(330f, finalWaveSec, 0f)
        val totalElites = (1..simTimed.maxWaves).sumOf { w -> simTimed.waveEliteCount(w) }
        assertEquals("Campaign run must spawn strictly 1 Elite total", 1, totalElites)

        // Advance clock to 01:29 (89s) -> Elite NOT yet spawned; cross 01:30 (90s) -> Elite spawns!
        fun advanceTo(targetSec: Float) {
            while (simTimed.elapsedSec < targetSec) {
                simTimed.cooldowns["gun"] = 9999f
                // Keep enemy count under cap so Elite/Boss never wait on cap and prevent wall death
                if (simTimed.enemies.size > 20) {
                    simTimed.enemies.removeAll { it.spec.tier == EnemyTier.NORMAL }
                }
                simTimed.enemies.forEach { if (it.z < 0.8f) it.z = 2.0f }
                simTimed.step(0.05f)
                if (simTimed.overlay == BattleOverlay.DRAFT) simTimed.pickDraft(0)
            }
        }
        advanceTo(89.0f)
        assertFalse("Elite must NOT spawn before 01:30", simTimed.eliteSpawnedThisRun)
        advanceTo(90.5f)
        assertTrue("Elite MUST spawn right at 01:30 (90s)", simTimed.eliteSpawnedThisRun)
        assertTrue("Elite unit must be live on field at 01:30", simTimed.enemies.any { it.isElite })
        assertFalse("Boss must NOT spawn at 01:30", simTimed.bossSpawnedThisRun)

        advanceTo(209.0f)
        assertFalse("Boss must NOT spawn before 03:30", simTimed.bossSpawnedThisRun)
        advanceTo(210.5f)
        assertTrue("Boss MUST spawn right at 03:30 (210s)", simTimed.bossSpawnedThisRun)
        val liveBoss = simTimed.enemies.firstOrNull { it.isBoss }
        assertNotNull("Boss unit must be live on field at 03:30", liveBoss)
        assertFalse("Boss must NOT be enraged at 03:30", liveBoss!!.enraged)

        // Advance to 08:29 (509s) -> Boss still controllable; cross 08:30 (510s) -> Boss ENRAGES & clears all CC!
        advanceTo(509.0f)
        assertFalse("Boss must NOT enrage before 08:30", liveBoss.enraged)
        assertTrue("Boss sw_boss_queen must accept freeze before 08:30", simTimed.applyControl(liveBoss, ControlType.FREEZE, 10f))
        assertTrue("Boss sw_boss_queen must accept paralyze before 08:30", simTimed.applyControl(liveBoss, ControlType.PARALYZE, 10f))
        advanceTo(510.5f)
        assertTrue("Boss MUST enter Enrage right at 08:30 (510s)!", liveBoss.enraged)
        assertEquals("Enrage at 08:30 must clear freeze", 0f, liveBoss.freezeTimer, 0.001f)
        assertEquals("Enrage at 08:30 must clear paralyze", 0f, liveBoss.paralyzeTimer, 0.001f)
        assertEquals("Enrage at 08:30 must clear stun", 0f, liveBoss.stunTimer, 0.001f)
        assertTrue("HUD snapshot must report bossEnraged=true at 08:30", simTimed.snapshot().bossEnraged)
        ControlType.entries.forEach { cc ->
            assertEquals("Enraged boss: $cc", cc == ControlType.DEEP_FREEZE || cc == ControlType.FEAR, simTimed.applyControl(liveBoss, cc, 3f))
        }
    }

    @Test
    fun sixCcSystemAndDifferentiatedEliteBossImmunityMatrix() {
        val stage = StarportCatalog.stageMap.getValue(1)
        val sim = BattleSimulation(seed = 20261212L)
        sim.start(stage, CombatBonuses(atkFlat = 50, critRate = 0f, wallMaxHp = 50_000), mapOf("gun" to 1), coop = false, customSeed = 20261212L)
        sim.enemies.clear()
        sim.cooldowns["gun"] = 999f

        fun mkEnemy(id: String) = BattleSimulation.LiveEnemy(
            id = id.hashCode(), spec = StarportCatalog.enemyMap.getValue(id),
            x = 0f, z = BattleSimulation.WALL_Z, y = 0f,
            hp = 500_000f, maxHp = 500_000f, shield = 0f, maxShield = 0f, blocksLeft = 0, attackCooldown = 0.2f,
        )

        // Tier 1: ZERO CC immunity (sw_brood Elite + sw_boss_queen Boss) -> ALL 6 CCs work!
        val brood = mkEnemy("sw_brood")
        val queen = mkEnemy("sw_boss_queen")
        assertTrue(brood.spec.isZeroCcImmune)
        assertTrue(queen.spec.isZeroCcImmune)
        ControlType.entries.forEach { cc ->
            assertTrue("sw_brood must accept $cc", sim.applyControl(brood, cc, 1.5f))
            assertTrue("sw_boss_queen must accept $cc", sim.applyControl(queen, cc, 1.5f))
        }

        // Tier 2: PARTIAL CC immunity (distinct subsets!)
        val bastion = mkEnemy("si_bastion") // Elite: immune Knockback/Pull, vulnerable Freeze/Paralyze/Stun!
        assertFalse(sim.applyControl(bastion, ControlType.KNOCKBACK, 0.3f))
        assertFalse(sim.applyControl(bastion, ControlType.PULL, 0.3f))
        assertTrue(sim.applyControl(bastion, ControlType.FREEZE, 2.0f))
        assertTrue(sim.applyControl(bastion, ControlType.PARALYZE, 2.0f))
        assertTrue(sim.applyControl(bastion, ControlType.STUN, 2.0f))

        val walker = mkEnemy("ae_walker") // Elite: immune Freeze/Knockback, vulnerable Paralyze/Stun/Pull!
        assertFalse(sim.applyControl(walker, ControlType.FREEZE, 2.0f))
        assertFalse(sim.applyControl(walker, ControlType.KNOCKBACK, 0.3f))
        assertTrue(sim.applyControl(walker, ControlType.PARALYZE, 2.0f))
        assertTrue(sim.applyControl(walker, ControlType.STUN, 2.0f))
        assertTrue(sim.applyControl(walker, ControlType.PULL, 0.3f))

        val titan = mkEnemy("si_boss_titan") // Boss: immune Freeze/Knockback/Pull, vulnerable Paralyze/Stun!
        assertFalse(sim.applyControl(titan, ControlType.FREEZE, 2.0f))
        assertFalse(sim.applyControl(titan, ControlType.KNOCKBACK, 0.3f))
        assertFalse(sim.applyControl(titan, ControlType.PULL, 0.3f))
        assertTrue(sim.applyControl(titan, ControlType.PARALYZE, 2.0f))
        assertTrue(sim.applyControl(titan, ControlType.STUN, 2.0f))

        val core = mkEnemy("ae_boss_core") // Flying Boss: immune Paralyze/Stun, vulnerable Freeze/Pull/Knockback!
        assertFalse(sim.applyControl(core, ControlType.PARALYZE, 2.0f))
        assertFalse(sim.applyControl(core, ControlType.STUN, 2.0f))
        assertTrue(sim.applyControl(core, ControlType.FREEZE, 2.0f))
        assertTrue(sim.applyControl(core, ControlType.PULL, 0.3f))
        assertTrue(sim.applyControl(core, ControlType.KNOCKBACK, 0.3f))

        // Tier 3: FULL CC immunity (vd_ravager Elite + vd_boss_lord Boss) -> ALL 6 CCs blocked!
        val ravager = mkEnemy("vd_ravager")
        val lord = mkEnemy("vd_boss_lord")
        assertTrue(ravager.spec.isFullCcImmune)
        assertTrue(lord.spec.isFullCcImmune)
        ControlType.entries.forEach { cc ->
            assertEquals("vd_ravager: $cc", cc == ControlType.DEEP_FREEZE || cc == ControlType.FEAR, sim.applyControl(ravager, cc, 2.0f))
            assertEquals("vd_boss_lord: $cc", cc == ControlType.DEEP_FREEZE || cc == ControlType.FEAR, sim.applyControl(lord, cc, 2.0f))
        }

        // Verify Paralyze & Stun genuinely halt wall attacks on vulnerable Boss (si_boss_titan)!
        val titanTest = mkEnemy("si_boss_titan")
        sim.enemies.add(titanTest)
        assertTrue(sim.applyControl(titanTest, ControlType.PARALYZE, 3.0f))
        val hpBefore = sim.hp
        repeat(30) { sim.step(1f / 30f) } // 1.0s paralyzed at WALL_Z
        assertEquals("Paralyzed Boss must deal 0 wall damage while paralyzed!", hpBefore, sim.hp, 0.01f)
    }

    @Test
    fun nonGemSupplyBaseRatesStayUnderOnePercentAndDecreaseWithTier() {
        assertTrue(StarportCatalog.CHEST_RATE_LEGENDARY < 0.01f)
        assertTrue(StarportCatalog.CHEST_RATE_MYTHIC < StarportCatalog.CHEST_RATE_LEGENDARY)
        assertTrue(StarportCatalog.CHEST_RATE_SUPREME < StarportCatalog.CHEST_RATE_MYTHIC)
        assertTrue(StarportCatalog.BRILLIANT_RATE_LEGENDARY < 0.01f)
        assertTrue(StarportCatalog.BRILLIANT_RATE_MYTHIC < StarportCatalog.BRILLIANT_RATE_LEGENDARY)
        assertTrue(StarportCatalog.BRILLIANT_RATE_SUPREME < StarportCatalog.BRILLIANT_RATE_MYTHIC)

        val n = 100_000
        val counts = IntArray(8)
        for (i in 0 until n) {
            val u = (i + 0.5f) / n.toFloat()
            counts[StarportCatalog.rollChestRarity(useBrilliant = false, roll01 = u)]++
        }
        val r5Pct = counts[5] * 100.0 / n
        val r6Pct = counts[6] * 100.0 / n
        val r7Pct = counts[7] * 100.0 / n
        assertTrue("Yellow r5 ($r5Pct%) must be < 1%", r5Pct < 1.0 && r5Pct > 0.5)
        assertTrue("Red r6 ($r6Pct%) must be < Yellow ($r5Pct%)", r6Pct < r5Pct && r6Pct > 0.1)
        assertTrue("Supreme r7 ($r7Pct%) must be < Red ($r6Pct%)", r7Pct < r6Pct && r7Pct > 0.01)
    }

    @Test
    fun windVortexRoamsAcrossEntireMapAndPullsEnemiesToRear() {
        fun peakZ(bonus: Float): Float {
            val stage = StarportCatalog.stageMap.getValue(1)
            val sim = BattleSimulation(seed = 31337L)
            sim.start(stage, CombatBonuses(atkFlat = 80, critRate = 0f, perSkillGemRadiusBonus = mapOf("singularity" to bonus)), mapOf("gun" to 1, "singularity" to 6), coop = false, customSeed = 31337L)
            sim.enemies.clear()
            sim.cooldowns["gun"] = 999f
            sim.activeSkills.add("singularity")
            sim.cooldowns["singularity"] = 0f

            val target = BattleSimulation.LiveEnemy(
                id = 8101, spec = StarportCatalog.enemyMap.getValue("sw_grub"),
                x = 0.10f, z = 1.10f, y = 0f, hp = 500_000f, maxHp = 500_000f, shield = 0f, maxShield = 0f, blocksLeft = 0,
            )
            sim.enemies.add(target)
            sim.step(0.05f)
            val vortex = sim.pools.firstOrNull { it.kind == BattleSimulation.PoolKind.VORTEX }
            assertNotNull("Singularity must spawn a roaming VORTEX pool", vortex)
            val startX = vortex!!.x
            val startZ = vortex.z

            var maxVortexDisplacement = 0f
            var maxEnemyZ = target.z
            repeat(90) { // 3.0 seconds
                sim.step(1f / 30f)
                val d = kotlin.math.hypot(vortex.x - startX, vortex.z - startZ)
                if (d > maxVortexDisplacement) maxVortexDisplacement = d
                if (target.z > maxEnemyZ) maxEnemyZ = target.z
            }
            assertTrue("Wind vortex must roam widely across battlefield (disp=$maxVortexDisplacement)", maxVortexDisplacement > 0.90f)
            return maxEnemyZ
        }
        // A smaller eye loses contact earlier. Restore the old 0.40 body for comparison.
        val baseZ = peakZ(0f)
        val expandedZ = peakZ(.4f / .241f - 1f)
        assertTrue("Base vortex did not pull the target away from the wall: $baseZ", baseZ > 1.25f)
        assertTrue("Wider vortex must retain the target longer: $expandedZ vs $baseZ",
            expandedZ > 1.35f && expandedZ > baseZ)

    }

    @Test
    fun groundSkillsNeverDamageFlyingUnitsWhileNonGroundSkillsHitBoth() {
        val groundSkillIds = setOf("crawler", "napalm", "zero_field")
        StarportCatalog.skills.forEach { sk ->
            if (sk.id in groundSkillIds) {
                assertFalse("Skill ${sk.id} must be ground-only", sk.hitsFlying)
            } else {
                assertTrue("Skill ${sk.id} must hit flying units", sk.hitsFlying)
            }
        }

        val stage = StarportCatalog.stageMap.getValue(6)
        val flyerSpec = StarportCatalog.enemyMap.getValue("ae_drone")
        val groundSpec = StarportCatalog.enemyMap.getValue("sw_grub")
        assertEquals(MoveLayer.FLYING, flyerSpec.layer)
        assertEquals(MoveLayer.GROUND, groundSpec.layer)

        // 1a. With ONLY a flying unit on the field, ground skills MUST NOT waste casts and deal 0 DPS!
        val simSoloFly = BattleSimulation(seed = 4039L)
        simSoloFly.start(stage, CombatBonuses(atkFlat = 300, critRate = 0f), mapOf("gun" to 1, "crawler" to 5, "napalm" to 5, "zero_field" to 5), coop = false, customSeed = 4039L)
        simSoloFly.enemies.clear()
        simSoloFly.cooldowns["gun"] = 999f
        val soloFlyer = BattleSimulation.LiveEnemy(99, flyerSpec, 0f, 1.0f, 0.20f, 50_000f, 50_000f, 0f, 0f, 0)
        simSoloFly.enemies.add(soloFlyer)
        simSoloFly.activeSkills.addAll(listOf("crawler", "napalm", "zero_field"))
        simSoloFly.cooldowns["crawler"] = 0f
        simSoloFly.cooldowns["napalm"] = 0f
        simSoloFly.cooldowns["zero_field"] = 0f
        repeat(40) { simSoloFly.step(1f / 30f) } // 1.33s (before mercs fire)
        assertEquals("Ground skills must NOT spawn crawlers for flying-only enemy", 0, simSoloFly.crawlers.size)
        assertEquals("Ground skills must NOT spawn ground pools for flying-only enemy", 0, simSoloFly.pools.size)
        assertEquals("Flying unit must take 0 damage from ground skills!", 50_000f, soloFlyer.hp, 0.01f)

        // 1b. Place BOTH a flying unit & ground unit at the exact same (x, z) and fire crawler + napalm + zero_field!
        val simGround = BattleSimulation(seed = 4040L)
        simGround.start(stage, CombatBonuses(atkFlat = 300, critRate = 0f), mapOf("gun" to 1, "crawler" to 5, "napalm" to 5, "zero_field" to 5), coop = false, customSeed = 4040L)
        simGround.enemies.clear()
        simGround.cooldowns["gun"] = 999f
        val flyer = BattleSimulation.LiveEnemy(1, flyerSpec, 0f, 0.50f, 0.20f, 50_000f, 50_000f, 0f, 0f, 0)
        val ground = BattleSimulation.LiveEnemy(2, groundSpec, 0f, 0.50f, 0f, 50_000f, 50_000f, 0f, 0f, 0)
        simGround.enemies.add(flyer)
        simGround.enemies.add(ground)
        simGround.activeSkills.addAll(listOf("crawler", "napalm", "zero_field"))
        simGround.cooldowns["crawler"] = 0f
        simGround.cooldowns["napalm"] = 0f
        simGround.cooldowns["zero_field"] = 0f

        repeat(32) { simGround.step(1f / 30f) } // 1.07s (before mercs fire; slow crawler + napalm + zero_field all hit ground at z=0.50!)
        assertEquals("Ground skills (crawler/napalm/zero_field) MUST deal 0 damage to flying ae_drone!", 50_000f, flyer.hp, 0.01f)
        assertTrue("Ground skills MUST damage ground sw_grub! (hp=${ground.hp})", ground.hp < 49_500f)

        // 2. Non-ground skills (arc + singularity) hit BOTH flying and ground units!
        val simAir = BattleSimulation(seed = 4041L)
        simAir.start(stage, CombatBonuses(atkFlat = 300, critRate = 0f), mapOf("gun" to 1, "arc" to 5, "singularity" to 5), coop = false, customSeed = 4041L)
        simAir.enemies.clear()
        simAir.cooldowns["gun"] = 999f
        val flyer2 = BattleSimulation.LiveEnemy(3, flyerSpec, 0f, 1.1f, 0.20f, 50_000f, 50_000f, 0f, 0f, 0)
        simAir.enemies.add(flyer2)
        simAir.activeSkills.addAll(listOf("arc", "singularity"))
        simAir.cooldowns["arc"] = 0f
        simAir.cooldowns["singularity"] = 0f
        repeat(30) { simAir.step(1f / 30f) }
        assertTrue("Non-ground skills (arc/singularity) MUST damage flying ae_drone!", flyer2.hp < 49_500f)
    }

    @Test
    fun teleportAndInstakillGemsExactSpecCurrentRarityDescAndSameSlotUniqueRule() {
        // 1. Teleport & Instant-Kill strictly start at Yellow (r5): Yellow 1%, Red 2%, Supreme 3%!
        assertEquals(5, StarportCatalog.minRarityForAffix("teleport"))
        assertEquals(5, StarportCatalog.minRarityForAffix("instakill"))
        val ikTmpl = StarportCatalog.affixPool.first { it.key == "instakill" }
        val tpTmpl = StarportCatalog.affixPool.first { it.key == "teleport" }

        val ikY = StarportCatalog.createGemFromTemplate(ikTmpl, 5, "iky")
        val ikR = StarportCatalog.createGemFromTemplate(ikTmpl, 6, "ikr")
        val ikS = StarportCatalog.createGemFromTemplate(ikTmpl, 7, "iks")
        assertEquals(0.01f, ikY.value, 0.0001f)
        assertEquals(0.02f, ikR.value, 0.0001f)
        assertEquals(0.03f, ikS.value, 0.0001f)
        assertTrue(ikY.fullName.contains("1%") && ikY.fullName.contains("2500倍") && !ikY.fullName.contains("至尊"))
        assertTrue(ikR.fullName.contains("2%") && ikR.fullName.contains("5000倍") && !ikR.fullName.contains("至尊"))
        assertTrue(ikS.fullName.contains("3%") && ikS.fullName.contains("10000倍") && !ikS.fullName.contains("至尊"))
        assertEquals(2_500f, ikY.secondaryValue, 0.1f)
        assertEquals(5_000f, ikR.secondaryValue, 0.1f)
        assertEquals(10_000f, ikS.secondaryValue, 0.1f)

        val tpY = StarportCatalog.createGemFromTemplate(tpTmpl, 5, "tpy")
        val tpR = StarportCatalog.createGemFromTemplate(tpTmpl, 6, "tpr")
        val tpS = StarportCatalog.createGemFromTemplate(tpTmpl, 7, "tps")
        // Exact final_unified.json Boots Teleport values: Yellow 2%, Red 3%, Supreme 4%!
        assertEquals(0.02f, tpY.value, 0.0001f)
        assertEquals(0.03f, tpR.value, 0.0001f)
        assertEquals(0.04f, tpS.value, 0.0001f)
        assertTrue(tpY.fullName.contains("2%") && !tpY.fullName.contains("至尊"))

        // Verify ZERO gems at any rarity mention "至尊" or duplicate other-tier percentages in fullName!
        for (r in 1..7) {
            StarportCatalog.affixPool.forEach { af ->
                val g = StarportCatalog.createGemFromTemplate(af, r, "chk_${af.key}_$r")
                assertFalse("Gem ${af.key} r$r fullName must NOT mention 至尊: ${g.fullName}", g.fullName.contains("至尊"))
            }
        }

        // 2. Tiered Instant-Kill caps: Yellow 2,500× / Red 5,000× / Supreme 10,000× Panel ATK,
        //    L2 %HP cap = 150,000× Panel ATK, AND strictly NO Instakill/Teleport effect on Elites OR Bosses!
        assertEquals(150_000f, BattleSimulation.L2_PERCENT_ATK_CAP_MUL, 0.1f)
        assertEquals(150_000f * 100f, BattleSimulation.calcL2ElementPercentDamage(1_000_000_000f, 0.05f, 100f), 1f)
        val stage = StarportCatalog.stageMap.getValue(3)
        for ((capMul, label) in listOf(2_500f to "Yellow", 5_000f to "Red", 10_000f to "Supreme")) {
            val sim = BattleSimulation(seed = 5050L)
            sim.start(
                stage,
                CombatBonuses(atkFlat = 50, critRate = 0f, instantKillChance = 1.0f, instantKillAtkCapMul = capMul, teleportChance = 0f, playerPower = 12),
                mapOf("gun" to 1),
                coop = false,
                customSeed = 5050L,
            )
            sim.enemies.clear()
            val hugeNormal = BattleSimulation.LiveEnemy(1, StarportCatalog.enemyMap.getValue("sw_grub"), 0f, 1.0f, 0f, 100_000_000f, 100_000_000f, 0f, 0f, 0)
            sim.enemies.add(hugeNormal)
            sim.cooldowns["gun"] = 0f
            repeat(15) { sim.step(1f / 30f) } // 1st bullet hits -> instakill capped at 50 × capMul (125k / 250k / 500k)!
            val normalLost = 100_000_000f - hugeNormal.hp
            val expectedCap = BattleSimulation.calcInstakillCap(50f, capMul)
            assertTrue(
                "$label Instakill cap ($expectedCap) must strictly bound damage on huge normal unit (lost=$normalLost)",
                normalLost >= expectedCap * 0.98f && normalLost < expectedCap * 2.5f
            )
        }

        // Elite must be 100% immune to BOTH instant-kill AND teleport!
        val simEl = BattleSimulation(seed = 5051L)
        simEl.start(
            stage,
            CombatBonuses(atkFlat = 50, critRate = 0f, instantKillChance = 1.0f, teleportChance = 1.0f, playerPower = 100),
            mapOf("gun" to 1),
            coop = false,
            customSeed = 5051L,
        )
        simEl.enemies.clear()
        val elite = BattleSimulation.LiveEnemy(2, StarportCatalog.enemyMap.getValue(stage.eliteId), 0f, 1.2f, 0f, 500_000f, 500_000f, 0f, 0f, 0)
        simEl.enemies.add(elite)
        simEl.cooldowns["gun"] = 0f
        repeat(45) { simEl.step(1f / 30f) }
        assertTrue("Elite must be immune to instant-kill (hp=${elite.hp})", elite.hp > 490_000f)
        assertTrue("Elite must be immune to teleport (z=${elite.z})", elite.z < 1.3f)

        // 3. Same-slot unique gem kind rule: deduplicateSlotGems & demoVeteranSaveState
        val dupList = listOf(ikY, ikR, tpY)
        val (kept, overflow) = StarportCatalog.deduplicateSlotGems(dupList)
        assertEquals(2, kept.size)
        assertEquals(1, overflow.size)
        assertEquals(2, kept.map { it.affixKey }.distinct().size)

        val vet = StarportCatalog.demoVeteranSaveState(1_796_700_000L)
        vet.gemPresets.forEachIndexed { pi, preset ->
            EquipSlot.entries.forEach { slot ->
                val list = preset[slot].orEmpty()
                assertEquals("Preset $pi slot $slot must have zero duplicate affixKeys", list.size, list.map { it.affixKey }.distinct().size)
            }
        }
    }

    @Test
    fun ballisticDistanceZonesFrontShieldRangedStopAndDeathHealGrievous() {
        // 1. Authentic 3-band ballistic distance multiplier: Near 1.10x / Mid 1.00x / Far 0.90x!
        assertEquals(1.10f, BattleSimulation.distanceMultiplierFor(0.50f), 0.001f)
        assertEquals(1.00f, BattleSimulation.distanceMultiplierFor(1.50f), 0.001f)
        assertEquals(0.90f, BattleSimulation.distanceMultiplierFor(2.40f), 0.001f)

        val stage = StarportCatalog.stageMap.getValue(1)
        fun measureGunHitAt(zPos: Float, enemyId: String): Float {
            val s = BattleSimulation(seed = 6101L)
            s.start(stage, CombatBonuses(atkFlat = 400, critRate = 0f), mapOf("gun" to 1), coop = false, customSeed = 6101L)
            s.enemies.clear()
            val e = BattleSimulation.LiveEnemy(1, StarportCatalog.enemyMap.getValue(enemyId), 0f, zPos, 0f, 100_000f, 100_000f, 0f, 0f, 0)
            s.enemies.add(e)
            s.cooldowns["gun"] = 0f
            repeat(35) { s.step(1f / 30f) } // before mercs fire
            return 100_000f - e.hp
        }
        val nearDmg = measureGunHitAt(0.60f, "sw_grub")
        val farDmg = measureGunHitAt(2.35f, "sw_grub")
        assertTrue("Near rifle damage ($nearDmg) must exceed Far ($farDmg)", nearDmg > farDmg * 1.15f)

        // 2. FrontShield reduces straight physical bullets on ae_shield vs sw_grub!
        val shieldBulletDmg = measureGunHitAt(1.20f, "ae_shield")
        val unshieldBulletDmg = measureGunHitAt(1.20f, "sw_grub")
        assertTrue("ae_shield frontShield must strongly cut physical bullet damage ($shieldBulletDmg vs $unshieldBulletDmg)", shieldBulletDmg < unshieldBulletDmg * 0.65f)

        // 3. RangedStop: si_frost stops at z = 1.55 and fires ranged ice bolts that damage the rampart!
        val simRanged = BattleSimulation(seed = 6102L)
        simRanged.start(stage, CombatBonuses(atkFlat = 50, critRate = 0f, wallMaxHp = 20_000), mapOf("gun" to 1), coop = false, customSeed = 6102L)
        simRanged.enemies.clear()
        simRanged.cooldowns["gun"] = 999f
        val shooter = BattleSimulation.LiveEnemy(2, StarportCatalog.enemyMap.getValue("si_frost"), 0f, 1.60f, 0f, 50_000f, 50_000f, 0f, 0f, 0, attackCooldown = 0.2f)
        simRanged.enemies.add(shooter)
        val hp0 = simRanged.hp
        var sawRangedArc = false
        repeat(60) {
            simRanged.step(1f / 30f)
            if (simRanged.effects.any { it.kind == BattleSimulation.EffectKind.MISSILE_ARC }) sawRangedArc = true
        }
        assertTrue("Ranged shooter si_frost must halt at rangedStopZ >= 1.50, got z=${shooter.z}", shooter.z >= 1.50f)
        assertTrue("Ranged shooter must emit MISSILE_ARC projectile", sawRangedArc)
        assertTrue("Ranged shooter must damage wall from mid-range", simRanged.hp < hp0)

        // 4. Vibro-Blade Grievous Wounds (-50% heal) cuts ae_medic death-burst heal!
        fun measureDeathHeal(applyGrievousFirst: Boolean): Float {
            val s = BattleSimulation(seed = 6103L)
            s.start(stage, CombatBonuses(atkFlat = 50, critRate = 0f), mapOf("gun" to 1), coop = false, customSeed = 6103L)
            s.enemies.clear()
            s.cooldowns["gun"] = 999f
            val medic = BattleSimulation.LiveEnemy(10, StarportCatalog.enemyMap.getValue("ae_medic"), 0f, 1.5f, 0.2f, 0f, 10_000f, 0f, 0f, 0)
            val ally = BattleSimulation.LiveEnemy(11, StarportCatalog.enemyMap.getValue("sw_grub"), 0.1f, 1.5f, 0f, 50_000f, 100_000f, 0f, 0f, 0)
            if (applyGrievousFirst) s.applyGrievous(ally, 5f)
            s.enemies.add(medic); s.enemies.add(ally)
            s.step(0.05f)
            return ally.hp - 50_000f
        }
        val cleanHeal = measureDeathHeal(false)
        val grievousHeal = measureDeathHeal(true)
        assertTrue("ae_medic death-burst must heal nearby ally (~14000), got $cleanHeal", cleanHeal > 10_000f)
        assertTrue("Grievous Wounds must cut ae_medic death heal by exact 50% ($grievousHeal vs $cleanHeal)", grievousHeal in (cleanHeal * 0.44f)..(cleanHeal * 0.56f))
    }

    @Test
    fun deepFreezePiercesFreezeImmuneFrostbite99StacksOpeningDraftAndGunCollection() {
        val stage = StarportCatalog.stageMap.getValue(1)
        val sim = BattleSimulation(seed = 6201L)
        sim.start(stage, CombatBonuses(atkFlat = 100, critRate = 0f, wallMaxHp = 50_000, openingDraft = true, iceFirstHitCdRefund = 0.80f), mapOf("gun" to 1, "cryo" to 31, "zero_field" to 14), coop = false, customSeed = 6201L)

        // 1. Helmet Opening Draft Gem immediately pops DRAFT overlay at 0:00!
        assertEquals("opening_draft gem must trigger immediate DRAFT at battle start!", BattleOverlay.DRAFT, sim.overlay)
        sim.pickDraft(0)
        assertEquals(BattleOverlay.NONE, sim.overlay)

        // 2. Deep freeze pierces both freeze immunity and full ordinary-control immunity.
        sim.enemies.clear()
        sim.cooldowns["gun"] = 999f
        val titan = BattleSimulation.LiveEnemy(1, StarportCatalog.enemyMap.getValue("si_boss_titan"), 0f, BattleSimulation.WALL_Z, 0f, 500_000f, 500_000f, 0f, 0f, 0, attackCooldown = 0.1f)
        val lord = BattleSimulation.LiveEnemy(2, StarportCatalog.enemyMap.getValue("vd_boss_lord"), 0f, 1.5f, 0f, 500_000f, 500_000f, 0f, 0f, 0)
        assertFalse("si_boss_titan must reject regular FREEZE", sim.applyControl(titan, ControlType.FREEZE, 2.0f))
        assertTrue("si_boss_titan must ACCEPT Tier-2 DEEP_FREEZE!", sim.applyControl(titan, ControlType.DEEP_FREEZE, 3.0f))
        assertTrue("titan.isDeepFrozen must be true", titan.isDeepFrozen)
        assertTrue("vd_boss_lord accepts DEEP_FREEZE", sim.applyControl(lord, ControlType.DEEP_FREEZE, 3.0f))
        sim.enemies.add(titan)
        val hp0 = sim.hp
        repeat(30) { sim.step(1f / 30f) }
        assertEquals("Deep-Frozen Boss must deal 0 wall damage!", hp0, sim.hp, 0.01f)

        // 3. Cryo Lv.31 applies three layers per hit, capped at 99.
        val grub = BattleSimulation.LiveEnemy(3, StarportCatalog.enemyMap.getValue("sw_grub"), 0f, 1.4f, 0f, 500_000f, 500_000f, 0f, 0f, 0)
        repeat(40) { sim.applyFrostbite(grub, 3) }
        assertEquals("Cryo Lv.31 must allow stacking Frostbite up to 99!", 99, grub.frostbiteStacks)

        // 4. Boots ice_first_cd refunds 80% cooldown on zero_field's first cast!
        sim.enemies.clear(); sim.enemies.add(grub)
        sim.activeSkills.clear(); sim.activeSkills.add("zero_field")
        sim.cooldowns["zero_field"] = 0f
        sim.step(0.05f)
        val cdAfterFirst = sim.cooldowns["zero_field"] ?: 99f
        assertTrue("Boots ice_first_cd (80%) must reduce zero_field first CD below 2.0s, got $cdAfterFirst", cdAfterFirst < 2.0f)

        // 5. Gun skin global collection bonus accumulates even when unequipped, including the default amber star.
        val fresh = StarportCatalog.freshStarterSaveState(1_796_700_000L)
        assertEquals(0.20f, StarportCatalog.computeGunSkinCollectionBonus(fresh), 0.0001f)
        assertEquals(10, StarportCatalog.computePower(fresh))
        val withExtraGuns = fresh.copy(cosmeticStars = fresh.cosmeticStars + mapOf("gun_nova" to 2, "gun_inferno" to 1))
        assertEquals(0.80f, StarportCatalog.computeGunSkinCollectionBonus(withExtraGuns), 0.0001f)
    }

    @Test
    fun elementalPercentCoreGemsLv26RuleBreakAndFiveSpinSuperRoulette() {
        val stage = StarportCatalog.stageMap.getValue(3)
        // 1. Five-spin Boss Super Roulette rolls up to 5 distinct upgrades!
        val sim5 = BattleSimulation(seed = 6301L)
        sim5.start(stage, CombatBonuses(atkFlat = 200), mapOf("gun" to 15, "thermo" to 26), coop = false, customSeed = 6301L)
        sim5.openAirdrop(5)
        assertEquals("Boss 5-spin Super Roulette must grant 5 distinct upgrades!", 5, sim5.airdropRewards.size)
        assertEquals(5, sim5.airdropRewards.map { it.id }.distinct().size)
        sim5.claimAirdrop()

        // 2. Elemental-% Core Gems (空百 airstrike_pct vs Shocked & 激光百 laser_pct vs Frostbitten) deliver huge % maxHP damage!
        fun testAirstrikeOnShocked(airPct: Float): Float {
            val s = BattleSimulation(seed = 6302L)
            s.start(stage, CombatBonuses(atkFlat = 200, critRate = 0f, pctHpAirstrike = airPct), mapOf("gun" to 1, "star_barrage" to 6), coop = false, customSeed = 6302L)
            s.enemies.clear()
            s.cooldowns["gun"] = 999f
            val boss = BattleSimulation.LiveEnemy(99, StarportCatalog.enemyMap.getValue("sw_boss_queen"), 0f, 1.3f, 0f, 5_000_000f, 5_000_000f, 0f, 0f, 0, shockTimer = 5f)
            s.enemies.add(boss)
            s.activeSkills.add("star_barrage")
            s.cooldowns["star_barrage"] = 0f
            repeat(15) { s.step(1f / 30f) }
            return 5_000_000f - boss.hp
        }
        val baseAir = testAirstrikeOnShocked(0f)
        val pctAir = testAirstrikeOnShocked(0.08f)
        assertTrue("Helmet 空百 (8% maxHP vs Shocked) ($pctAir) must vastly exceed base ($baseAir)!", pctAir > baseAir * 2.5f)

        // The last bar continues to accept XP but can never grant a level 21 draft.
        assertEquals(20, BattleSimulation.LEVEL_XP_NEEDS_20.size)
        assertEquals(24f, BattleSimulation.LEVEL_XP_NEEDS_20[0], 0.01f)
        assertEquals(7_260f, BattleSimulation.LEVEL_XP_NEEDS_20.take(19).sum(), 0.01f)
        assertEquals(8_060f, BattleSimulation.LEVEL_XP_NEEDS_20.sum(), 0.01f)
        val simXp = BattleSimulation(seed = 6303L)
        simXp.start(stage, CombatBonuses(atkFlat = 100, wallMaxHp = 500_000), mapOf("gun" to 1), coop = false, customSeed = 6303L)
        simXp.enemies.clear()
        // At 899 normal kills plus an elite, the last promotion is still eight XP away.
        val grubSpec = StarportCatalog.enemyMap.getValue("sw_grub")
        val eliteSpec = StarportCatalog.enemyMap.getValue(stage.eliteId)
        repeat(899) { idx ->
            simXp.enemies.add(BattleSimulation.LiveEnemy(10000 + idx, grubSpec, 0f, 1.5f, 0f, 0f, 100f, 0f, 0f, 0))
            simXp.step(0.01f)
            if (simXp.overlay == BattleOverlay.DRAFT) simXp.pickDraft(0)
        }
        simXp.enemies.add(BattleSimulation.LiveEnemy(99999, eliteSpec, 0f, 1.5f, 0f, 0f, 100f, 0f, 0f, 0))
        simXp.step(0.01f)
        while (simXp.overlay == BattleOverlay.DRAFT) { simXp.pickDraft(0); simXp.step(0.01f) }
        assertEquals("After 899 normal + 1 Elite (7,252 XP), level must be 19", 19, simXp.level)
        // Kill 900 enters Lv.20 with an empty bar.
        simXp.enemies.add(BattleSimulation.LiveEnemy(99998, grubSpec, 0f, 1.5f, 0f, 0f, 100f, 0f, 0f, 0))
        simXp.step(0.01f)
        if (simXp.overlay == BattleOverlay.DRAFT) simXp.pickDraft(0)
        assertEquals(20, simXp.level)
        assertEquals(0f, simXp.xp, .001f)
        assertEquals(800f, simXp.xpNeed, .001f)
        repeat(100) { idx ->
            simXp.enemies.add(BattleSimulation.LiveEnemy(60000 + idx, grubSpec, 0f, 1.5f, 0f, 0f, 100f, 0f, 0f, 0))
            simXp.step(.01f)
            assertEquals((idx+1) * 8f, simXp.xp, .001f)
            assertEquals(BattleOverlay.NONE, simXp.overlay)
        }
        // Extra kills NEVER exceed Lv.20!
        repeat(20) { idx ->
            simXp.enemies.add(BattleSimulation.LiveEnemy(50000 + idx, grubSpec, 0f, 1.5f, 0f, 0f, 100f, 0f, 0f, 0))
            simXp.step(0.01f)
        }
        assertEquals("Level must stay strictly capped at 20", 20, simXp.level)
        assertEquals(800f, simXp.xp, .001f)
        assertEquals(BattleOverlay.NONE, simXp.overlay)
    }

    @Test
    fun elementalBulletsAreStrictlyMutuallyExclusiveAcrossDraftsRefreshesAndAirdrops() {
        val stage = StarportCatalog.stageMap.getValue(1)
        val bonuses = CombatBonuses(atkFlat = 200, extraFreeRefresh = 10)
        val levels = mapOf("gun" to 15, "thermo" to 15, "cryo" to 15, "arc" to 15, "crawler" to 15)

        fun verifyBulletRouteLock(
            targetCardId: String,
            expectedPath: BattleSimulation.BulletPath,
            expectedElement: ElementType,
            forbiddenIds: Set<String>,
            seed: Long,
        ) {
            val sim = BattleSimulation(seed = seed)
            sim.start(stage, bonuses, levels, coop = false, customSeed = seed, commanderLv = 18)
            // Pre-learn thermo + cryo + arc + crawler (4 active slots) so ALL 3 elemental bullets AND gun_dmg->gun_split are eligible!
            sim.activeSkills.addAll(listOf("thermo", "cryo", "arc", "crawler"))
            if (targetCardId == "gun_split") {
                // Unlock gun_dmg prerequisite first so gun_split enters pool
                var gotDmg = false
                for (attempt in 0 until 40) {
                    sim.openDraft()
                    val idx = sim.draftOptions.indexOfFirst { it.id == "gun_dmg" }
                    if (idx >= 0) {
                        sim.pickDraft(idx)
                        gotDmg = true
                        break
                    }
                    sim.pickDraft(sim.draftOptions.indexOfFirst { it.id !in BattleSimulation.BULLET_CONVERSION_ENTRY_IDS }.coerceAtLeast(0))
                }
                assertTrue("Must be able to draft gun_dmg prerequisite", gotDmg)
            }

            // Draft until we pick our target bullet conversion card
            var pickedTarget = false
            for (attempt in 0 until 60) {
                sim.openDraft()
                val idx = sim.draftOptions.indexOfFirst { it.id == targetCardId }
                if (idx >= 0) {
                    sim.pickDraft(idx)
                    pickedTarget = true
                    break
                }
                // Pick a neutral card that does NOT lock another bullet path
                val safeIdx = sim.draftOptions.indexOfFirst { it.id !in BattleSimulation.BULLET_CONVERSION_ENTRY_IDS }
                if (safeIdx >= 0) {
                    sim.pickDraft(safeIdx)
                } else {
                    sim.resumeBattle()
                }
            }
            assertTrue("Target bullet card $targetCardId must appear when bulletPath is NONE", pickedTarget)
            assertEquals("BulletPath must lock to $expectedPath", expectedPath, sim.gunBulletPath)
            assertEquals("Gun element must lock to $expectedElement", expectedElement, sim.gunElement)
            assertTrue("Snapshot must display locked bullet badge", sim.snapshot().gunBulletPathLabel.isNotBlank())

            // Now run 25 drafts + refreshes + 3 five-spin airdrops: ZERO forbidden bullet cards may EVER appear!
            repeat(25) {
                sim.openDraft()
                assertTrue(
                    "Draft after locking $expectedPath leaked forbidden bullet card: ${sim.draftOptions.map { it.id }}",
                    sim.draftOptions.none { it.id in forbiddenIds },
                )
                if (sim.freeRefreshLeft > 0) {
                    sim.refreshDraft()
                    assertTrue(
                        "Refreshed draft after locking $expectedPath leaked forbidden bullet card: ${sim.draftOptions.map { it.id }}",
                        sim.draftOptions.none { it.id in forbiddenIds },
                    )
                }
                sim.pickDraft(0)
                assertEquals("Gun element must NEVER change after locking $expectedPath", expectedElement, sim.gunElement)
                assertEquals("BulletPath must NEVER change after locking $expectedPath", expectedPath, sim.gunBulletPath)
            }
            repeat(3) {
                sim.openAirdrop(5)
                assertTrue(
                    "5-spin airdrop after locking $expectedPath leaked forbidden bullet card: ${sim.airdropRewards.map { it.id }}",
                    sim.airdropRewards.none { it.id in forbiddenIds },
                )
                sim.claimAirdrop()
                assertEquals(expectedElement, sim.gunElement)
                assertEquals(expectedPath, sim.gunBulletPath)
            }
        }

        // Verify ALL 4 bullet routes lock out the other 3 + self-duplicate permanently!
        verifyBulletRouteLock(
            targetCardId = "evo_fire_gun",
            expectedPath = BattleSimulation.BulletPath.FIRE,
            expectedElement = ElementType.FIRE,
            forbiddenIds = BattleSimulation.BULLET_ICE_BRANCH_IDS + BattleSimulation.BULLET_ELEC_BRANCH_IDS + BattleSimulation.BULLET_SPLIT_BRANCH_IDS + "evo_fire_gun",
            seed = 7101L,
        )
        verifyBulletRouteLock(
            targetCardId = "evo_ice_gun",
            expectedPath = BattleSimulation.BulletPath.ICE,
            expectedElement = ElementType.ICE,
            forbiddenIds = BattleSimulation.BULLET_FIRE_BRANCH_IDS + BattleSimulation.BULLET_ELEC_BRANCH_IDS + BattleSimulation.BULLET_SPLIT_BRANCH_IDS + "evo_ice_gun",
            seed = 7102L,
        )
        verifyBulletRouteLock(
            targetCardId = "evo_elec_gun",
            expectedPath = BattleSimulation.BulletPath.ELECTRIC,
            expectedElement = ElementType.ELECTRIC,
            forbiddenIds = BattleSimulation.BULLET_FIRE_BRANCH_IDS + BattleSimulation.BULLET_ICE_BRANCH_IDS + BattleSimulation.BULLET_SPLIT_BRANCH_IDS + "evo_elec_gun",
            seed = 7103L,
        )
        verifyBulletRouteLock(
            targetCardId = "gun_split",
            expectedPath = BattleSimulation.BulletPath.SPLIT,
            expectedElement = ElementType.PHYSICAL,
            forbiddenIds = BattleSimulation.BULLET_FIRE_BRANCH_IDS + BattleSimulation.BULLET_ICE_BRANCH_IDS + BattleSimulation.BULLET_ELEC_BRANCH_IDS + "gun_split",
            seed = 7104L,
        )
    }

    @Test
    fun projectileVsNonProjectileFinitePenetrationGun30RoundMagazineAnd3x4SalvoCap() {
        val stage = StarportCatalog.stageMap.getValue(1)
        val grubSpec = StarportCatalog.enemyMap.getValue("sw_grub")

        // 1. Exact Projectile vs Non-Projectile classification across all 15 skills
        val projIds = StarportCatalog.skills.filter { it.isProjectile }.map { it.id }.toSet()
        assertEquals(setOf("gun", "thermo", "cryo", "quantum_orb", "vibro_blade"), projIds)
        assertEquals(1, StarportCatalog.skillMap.getValue("gun").basePierce)
        assertEquals(1, StarportCatalog.skillMap.getValue("thermo").basePierce)
        assertEquals(2, StarportCatalog.skillMap.getValue("cryo").basePierce)
        assertEquals(5, StarportCatalog.skillMap.getValue("vibro_blade").basePierce)
        assertFalse(StarportCatalog.skillMap.getValue("arc").isProjectile)
        assertFalse(StarportCatalog.skillMap.getValue("orbital_laser").isProjectile)
        assertFalse(StarportCatalog.skillMap.getValue("zero_field").isProjectile)
        assertFalse(StarportCatalog.skillMap.getValue("singularity").isProjectile)

        // 2. Gun starts with STRICTLY pierce = 1 (hits ONLY 1 enemy!) even at high gun level when NO pierce gem is equipped;
        //    with extraPierce = 2 gem (gunPierce = 3), a single bullet pierces all 3 lined-up enemies!
        fun countGunSingleShotHits(extraPierce: Int): Int {
            val s = BattleSimulation(seed = 8101L)
            s.start(stage, CombatBonuses(atkFlat = 200, critRate = 0f, extraPierce = extraPierce), mapOf("gun" to 15), coop = false, customSeed = 8101L)
            assertEquals(1 + extraPierce, s.gunPierce)
            s.enemies.clear()
            s.bullets.clear()
            val line = listOf(
                BattleSimulation.LiveEnemy(1, grubSpec, 0f, 0.90f, 0f, 50_000f, 50_000f, 0f, 0f, 0),
                BattleSimulation.LiveEnemy(2, grubSpec, 0f, 1.25f, 0f, 50_000f, 50_000f, 0f, 0f, 0),
                BattleSimulation.LiveEnemy(3, grubSpec, 0f, 1.60f, 0f, 50_000f, 50_000f, 0f, 0f, 0),
            )
            s.enemies.addAll(line)
            s.cooldowns["gun"] = 0f
            // Fire strictly 1 bullet then pause gun cooldown to trace its exact penetration!
            s.step(0.01f)
            s.cooldowns["gun"] = 99f
            repeat(35) { s.step(1f / 30f) }
            return line.count { it.hp < 50_000f }
        }
        assertEquals("Without pierce gem, gun bullet MUST hit strictly 1 enemy!", 1, countGunSingleShotHits(0))
        assertEquals("With pierce +2 gem, gun bullet MUST pierce 3 lined-up enemies!", 3, countGunSingleShotHits(2))

        // 3. Cryo (pierce = 2) & Vibro Blade (pierce = 5) finite penetration verification!
        fun countSkillSingleCastHits(skillId: String, enemyCount: Int, extraPierce: Int): Int {
            val s = BattleSimulation(seed = 8102L)
            s.start(stage, CombatBonuses(atkFlat = 200, critRate = 0f, allSkillPierce = extraPierce), mapOf("gun" to 1, skillId to 1), coop = false, customSeed = 8102L)
            s.enemies.clear()
            s.bullets.clear()
            s.cooldowns["gun"] = 99f
            val line = (0 until enemyCount).map { idx ->
                BattleSimulation.LiveEnemy(100 + idx, grubSpec, 0f, 0.72f + idx * 0.24f, 0f, 50_000f, 50_000f, 0f, 0f, 0)
            }
            s.enemies.addAll(line)
            s.activeSkills.add(skillId)
            s.cooldowns[skillId] = 0f
            s.step(0.01f)
            s.cooldowns[skillId] = 99f
            repeat(45) { s.step(1f / 30f) }
            return line.count { it.hp < 50_000f }
        }
        assertEquals("Cryo Lv.1 (pierce=2) must hit strictly 2 of 5 lined-up enemies!", 2, countSkillSingleCastHits("cryo", 5, 0))
        assertEquals("Cryo Lv.1 + pierce+2 gem must pierce 4 of 5 enemies!", 4, countSkillSingleCastHits("cryo", 5, 2))
        assertEquals("Vibro Blade Lv.1 (pierce=5) must hit strictly 5 of 8 enemies!", 5, countSkillSingleCastHits("vibro_blade", 8, 0))

        // 4. Non-projectile skill (arc) bypasses shield block charges, whereas 1-pierce projectile (gun) is blocked!
        val sBlock = BattleSimulation(seed = 8103L)
        sBlock.start(stage, CombatBonuses(atkFlat = 200, critRate = 0f), mapOf("gun" to 1, "arc" to 1), coop = false, customSeed = 8103L)
        sBlock.enemies.clear()
        val shielded = BattleSimulation.LiveEnemy(501, grubSpec, 0f, 1.0f, 0f, 50_000f, 50_000f, 0f, 0f, blocksLeft = 1)
        sBlock.enemies.add(shielded)
        sBlock.cooldowns["gun"] = 0f
        sBlock.step(0.01f)
        sBlock.cooldowns["gun"] = 99f
        repeat(20) { sBlock.step(1f / 30f) }
        assertEquals("1-pierce gun projectile must be blocked by blocksLeft=1 with 0 HP lost", 50_000f, shielded.hp, 0.01f)
        assertEquals("Shield block charge should be consumed", 0, shielded.blocksLeft)
        shielded.blocksLeft = 2
        sBlock.activeSkills.add("arc")
        sBlock.cooldowns["arc"] = 0f
        sBlock.step(0.02f)
        assertTrue("Non-projectile Arc lightning MUST bypass blocksLeft and deal damage!", shielded.hp < 50_000f)
        assertEquals("Non-projectile Arc must NOT touch projectile blocksLeft", 2, shielded.blocksLeft)

        // 5. 30-Round Magazine & Tactical Reload Cycle (initial 2.0s/shot × 30 + 3.0s reload = 63s!)
        val sMag = BattleSimulation(seed = 8104L)
        sMag.start(stage, CombatBonuses(atkFlat = 200, critRate = 0f, wallMaxHp = 500_000), mapOf("gun" to 1), coop = false, customSeed = 8104L)
        assertEquals(30, sMag.gunMagCapacity)
        assertEquals(30, sMag.gunAmmo)
        assertEquals(3.0f, sMag.gunReloadDuration, 0.001f)
        assertEquals(0f, sMag.gunReloadLeft, 0.001f)
        sMag.enemies.clear()
        val magTarget = BattleSimulation.LiveEnemy(601, grubSpec, 0f, 1.5f, 0f, 99_000_000f, 99_000_000f, 0f, 0f, 0)
        sMag.enemies.add(magTarget)
        var enteredReload = false
        var bulletsFiredDuringReload = 0
        var refilledAfterReload = false
        repeat(2200) {
            sMag.enemies.retainAll { it.id == 601 }
            magTarget.z = 1.5f
            val prevReload = sMag.gunReloadLeft > 0f
            val prevBulletCount = sMag.bullets.count { it.sourceSkill == "gun" }
            sMag.step(1f / 30f)
            if (sMag.overlay == BattleOverlay.DRAFT) sMag.pickDraft(0)
            if (sMag.gunReloadLeft > 0f) {
                enteredReload = true
                if (prevReload && sMag.bullets.count { it.sourceSkill == "gun" } > prevBulletCount) {
                    bulletsFiredDuringReload++
                }
            } else if (enteredReload && sMag.gunAmmo == 30) {
                refilledAfterReload = true
            }
        }
        assertTrue("Rifle must empty 30-round magazine and enter reload!", enteredReload)
        assertEquals("Rifle must NEVER fire new bullets while reloading!", 0, bulletsFiredDuringReload)
        assertTrue("Magazine must refill to 30/30 once reload completes!", refilledAfterReload)

        // 6. Strict Gun Salvo Caps: 3×3 max in-run WITHOUT volley gem; 3×4 max WITH Armor 齐射+1 gem (1 round = 3×4 = 12 bullets)!
        val volleyTmpl = StarportCatalog.affixPool.first { it.key == "volley" }
        assertEquals("Even Supreme r7 Armor volley gem must strictly be +1!", 1f, StarportCatalog.createGemFromTemplate(volleyTmpl, 7, "v7").value, 0.001f)

        fun maxOutGunDrafts(extraVolley: Int, seed: Long): BattleSimulation {
            val s = BattleSimulation(seed = seed)
            s.start(stage, CombatBonuses(atkFlat = 200, extraVolley = extraVolley, gunResearchLevel = 60), mapOf("gun" to 31), coop = false, customSeed = seed, commanderLv = 18)
            s.activeSkills.addAll(listOf("thermo", "cryo", "arc", "crawler"))
            for (attempt in 1..1024) {
                s.openDraft()
                val idx = s.draftOptions.indexOfFirst { it.id == "gun_burst_plus" || it.id == "gun_volley" }
                if (idx < 0) continue
                assertTrue(s.pickDraft(idx, s.draftOptions))
                if (s.gunBurstDraftPicks == 2 && s.gunVolleyDraftPicks == 2) break
            }
            return s
        }
        val noGemMax = maxOutGunDrafts(extraVolley = 0, seed = 8105L)
        assertEquals("Without volley gem, max burst must cap strictly at 3!", 3, noGemMax.gunBurst)
        assertEquals("Without volley gem, max volley must cap strictly at 3 (3×3)!", 3, noGemMax.gunVolley)

        val withGemMax = maxOutGunDrafts(extraVolley = 1, seed = 8106L)
        assertEquals("With Armor 齐射+1 gem, max burst must cap strictly at 3!", 3, withGemMax.gunBurst)
        assertEquals("With Armor 齐射+1 gem, max volley must cap strictly at 4 (3×4)!", 4, withGemMax.gunVolley)

        // Verify 1 single magazine round at 3×4 spawns EXACTLY 12 primary bullets (3 bursts × 4 volley) and consumes strictly 1 ammo!
        withGemMax.enemies.clear()
        withGemMax.bullets.clear()
        withGemMax.enemies.add(BattleSimulation.LiveEnemy(701, grubSpec, 0f, 2.65f, 0f, 99_000_000f, 99_000_000f, 0f, 0f, 0))
        withGemMax.cooldowns["gun"] = 0f
        withGemMax.activeSkills.clear()
        val ammoBefore = withGemMax.gunAmmo
        val seenBulletIds = mutableSetOf<Int>()
        // Step 0.21s (covers all 3 staggered burst rows @ 0.068s, before any bullet reaches z=2.65f!)
        repeat(7) {
            withGemMax.step(0.03f)
            if (it == 0) withGemMax.cooldowns["gun"] = 99f // lock after 1 single magazine round
            withGemMax.bullets.filter { b -> b.sourceSkill == "gun" }.forEach { seenBulletIds.add(it.id) }
        }
        assertEquals("1 full 3×4 salvo must consume strictly 1 magazine round!", ammoBefore - 1, withGemMax.gunAmmo)
        assertEquals("1 full 3×4 salvo MUST emit EXACTLY 12 bullets (3 burst × 4 volley)!", 12, seenBulletIds.size)
    }

    @Test
    fun rule1And2And3And4SkillOverflowBase125CritGunZoneSeparationAndCoreStars() {
        // ── Rule 2: Base crit damage multiplier MUST be strictly 125% (1.25×), NEVER 150% or 175%! ──
        val fresh = StarportCatalog.freshStarterSaveState(1_796_700_000L)
        val freshBon = StarportCatalog.computeBonuses(fresh)
        assertEquals("Base critDmg must be strictly 1.25f (125%)!", 1.25f, freshBon.critDmg, 0.0001f)
        assertEquals("Default CombatBonuses critDmg must be strictly 1.25f!", 1.25f, CombatBonuses().critDmg, 0.0001f)

        val stage = StarportCatalog.stageMap.getValue(1)
        val grubSpec = StarportCatalog.enemyMap.getValue("sw_grub")
        val simCrit = BattleSimulation(seed = 9001L)
        simCrit.start(stage, CombatBonuses(atkFlat = 100, critRate = 1.0f, critDmg = 1.25f), mapOf("gun" to 1), coop = false, customSeed = 9001L)
        val dummy = BattleSimulation.LiveEnemy(1, grubSpec, 0f, 1.5f, 0f, 100_000f, 100_000f, 0f, 0f, 0)
        val critOut = simCrit.applyDamage(dummy, base = 1000f, element = ElementType.PHYSICAL, sourceSkill = "crawler", allowProc = true)
        assertTrue("100% crit must return negative encoded damage", critOut < 0f)
        assertEquals("Base crit must deal EXACTLY 1.25× (1250) damage!", 1250f, kotlin.math.abs(critOut), 0.5f)

        // Physical attack contributes to both gun projectiles and physical skills.
        val bGunOnly = CombatBonuses(atkFlat = 100, gunAtkFlat = 50, physicalSkillAtkFlat = 0, gunResearchBonus = 0.50f, gunCollectionDmgBonus = 0.10f, gunDmgBonus = 0.40f, coreStarDmgBonus = 0.20f)
        val bWithPhysSkill = bGunOnly.copy(physicalSkillAtkFlat = 500)
        val sGun1 = BattleSimulation(seed = 9002L)
        sGun1.start(stage, bGunOnly, mapOf("gun" to 1), coop = false)
        val sGun2 = BattleSimulation(seed = 9002L)
        sGun2.start(stage, bWithPhysSkill, mapOf("gun" to 1), coop = false)
        assertEquals(650f, sGun2.effectiveGunAtk(), 0.001f)
        assertEquals(399.36f, sGun2.computeGunShotBaseDamage(), 0.001f)
        assertEquals(159.744f, sGun2.computeGunShotBaseDamage(true), 0.001f)
        assertEquals(600f, sGun2.effectiveSkillAtk(ElementType.PHYSICAL), 0.001f)
        assertEquals(100f, sGun2.effectiveSkillAtk(ElementType.ICE), 0.001f)
        // Exact formula: (100+50) * 0.24 * (1+0.50+0.10) * (1+0.40+0.20) = 150 * 0.24 * 1.60 * 1.60 = 92.16!
        assertEquals("Exact Rule 3 primary gun formula (0.24 * ZoneA * ZoneB)", 92.16f, sGun1.computeGunShotBaseDamage(false), 0.05f)
        assertEquals("Split child starts at 40% of the primary", 36.864f, sGun1.computeGunShotBaseDamage(true), 0.05f)

        // ── Rule 4: Exact Core Star table (Yellow -20%..+60%, Red 0%..+80%, Prismatic +10%..+50% weight) ──
        assertEquals(-0.20f, StarportCatalog.coreStarDmgBonus(CoreTier.YELLOW_GEN1, 1), 0.0001f)
        assertEquals(0.00f, StarportCatalog.coreStarDmgBonus(CoreTier.YELLOW_GEN1, 2), 0.0001f)
        assertEquals(0.20f, StarportCatalog.coreStarDmgBonus(CoreTier.YELLOW_GEN1, 3), 0.0001f)
        assertEquals(0.40f, StarportCatalog.coreStarDmgBonus(CoreTier.YELLOW_GEN1, 4), 0.0001f)
        assertEquals(0.60f, StarportCatalog.coreStarDmgBonus(CoreTier.YELLOW_GEN1, 5), 0.0001f)
        assertEquals(0.00f, StarportCatalog.coreStarDmgBonus(CoreTier.RED_GEN2_PLUS, 1), 0.0001f)
        assertEquals(0.80f, StarportCatalog.coreStarDmgBonus(CoreTier.RED_GEN2_PLUS, 5), 0.0001f)
        assertEquals(0.10f, StarportCatalog.coreDraftWeightBonus(CoreTier.PRISMATIC, 1), 0.0001f)
        assertEquals(0.50f, StarportCatalog.coreDraftWeightBonus(CoreTier.PRISMATIC, 5), 0.0001f)

        // ── Rule 1: Special 4-Pick-2 Mode holding 3 active skills allows double initial pick overflow to 5, then locks! ──
        val sim42 = BattleSimulation(seed = 9003L)
        sim42.start(
            stage,
            CombatBonuses(atkFlat = 100),
            mapOf("gun" to 5),
            coop = false,
            commanderLv = 18,
            battleMode = BattleModeConfig(SortieMode.FOG_MAZE, draftMode = DraftMode.SPECIAL_4_2),
        )
        sim42.activeSkills.addAll(listOf("thermo", "cryo", "arc"))
        sim42.openDraft()
        assertEquals("4-Pick-2 must offer 4 cards!", 4, sim42.draftOptions.size)
        assertEquals(2, sim42.draftPicksLeft)
        val firstNew = sim42.draftOptions.indexOfFirst { it.isNewLearn }
        assertTrue("4-Pick-2 with 3 skills must offer at least 2 initial learn cards", sim42.draftOptions.count { it.isNewLearn } >= 2)
        sim42.pickDraft(firstNew)
        assertEquals(4, sim42.activeSkills.size)
        assertEquals(BattleOverlay.DRAFT, sim42.overlay)
        assertEquals(1, sim42.draftPicksLeft)
        val secondNew = sim42.draftOptions.indexOfFirst { it.isNewLearn }
        assertTrue("Second initial learn card must still be pickable in same 4-Pick-2 hand!", secondNew >= 0)
        sim42.pickDraft(secondNew)
        assertEquals("4-Pick-2 double initial pick must overflow strictly to 5 active skills!", 5, sim42.activeSkills.size)
        assertEquals(BattleOverlay.NONE, sim42.overlay)
        sim42.openDraft()
        assertTrue("After overflow to 5, ZERO new learn cards may ever appear again!", sim42.draftOptions.none { it.isNewLearn })
    }

    @Test
    fun rule5And6And8And9FiveTierPercentCapsOfficialTiersInfiniteFirepowerAndMechs() {
        // ── Rule 5: Five-Tier % Caps ──
        assertEquals("L1 Generic % strictly caps at 3× ATK", 300f, BattleSimulation.calcL1PercentDamage(1_000_000f, 0.04f, 100f, false), 0.01f)
        assertEquals("L1 Crit % strictly caps at 5× ATK", 500f, BattleSimulation.calcL1PercentDamage(1_000_000f, 0.08f, 100f, true), 0.01f)
        assertEquals("L2 Elemental % caps at 100k× ATK", 10_000_000f, BattleSimulation.calcL2ElementPercentDamage(10_000_000_000f, 0.04f, 100f, 100_000f), 1f)
        assertEquals(1_000_000f, BattleSimulation.nonGemPercent(100_000_000_000f, .10f, 100f), 1f)
        assertEquals(1_000_000f, BattleSimulation.nonGemPercent(2_000_000_000f, .025f, 100f), 1f)

        // Percentage burns use the advertised health basis after partial damage.
        val stage = StarportCatalog.stageMap.getValue(1)
        val grubSpec = StarportCatalog.enemyMap.getValue("sw_grub")
        val simPct = BattleSimulation(seed = 9004L)
        simPct.start(stage, CombatBonuses(atkFlat = 1000, critRate = 0f, pctHpElecBurn = 0.05f, pctHpThermo = 0.05f), mapOf("gun" to 1, "arc" to 5), coop = false)
        simPct.enemies.clear()
        simPct.cooldowns["gun"] = 999f
        val eElec = BattleSimulation.LiveEnemy(1, grubSpec, -0.3f, 2.0f, 0f, 100_000f, 100_000f, 0f, 0f, 0, elecBurnTimer = 4f, elecBurnSnapshotHp = 100_000f)
        val eThermo = BattleSimulation.LiveEnemy(2, grubSpec, 0.3f, 2.0f, 0f, 100_000f, 100_000f, 0f, 0f, 0, thermoBurnTimer = 4f)
        simPct.enemies.addAll(listOf(eElec, eThermo))
        // Halve both enemies’ current health. Their maximum remains 100,000.
        eElec.hp = 50_000f
        eThermo.hp = 50_000f
        repeat(19) { simPct.step(.05f) }
        assertEquals(50_000f, eElec.hp, .01f)
        assertEquals(50_000f, eThermo.hp, .01f)
        simPct.step(.05f)
        val elecTickDmg = 50_000f - eElec.hp
        val thermoTickDmg = 50_000f - eThermo.hp
        assertEquals("电百 uses the 100k snapshot", 1_000f, elecTickDmg, .01f)
        assertEquals("温百 uses maximum health of 100k", 5_000f, thermoTickDmg, .01f)

        // ── Rule 6: Official 7 gem rarity names, 6 slot names, Pants 无限火力 (120 shots -> 7s 0 ammo drain) ──
        assertEquals(listOf("普通", "精良", "卓越", "完美", "传说", "绝世", "至尊"), (1..7).map { com.starport.defense.mr.ui.theme.AppColors.rarityName(it) })
        assertEquals(listOf("头盔", "衣服", "护臂", "手套", "裤子", "足具"), EquipSlot.entries.map { it.displayName })

        val simInf = BattleSimulation(seed = 9005L)
        simInf.start(stage, CombatBonuses(atkFlat = 200, critRate = 0f, wallMaxHp = 500_000, infiniteFirepower = true), mapOf("gun" to 1), coop = false)
        simInf.enemies.clear()
        val dummyInf = BattleSimulation.LiveEnemy(10, grubSpec, 0f, 1.5f, 0f, 999_000_000f, 999_000_000f, 0f, 0f, 0)
        simInf.enemies.add(dummyInf)
        var triggeredInf = false
        var shotsDuringInfWithoutAmmoLoss = 0
        repeat(5600) {
            simInf.enemies.retainAll { it.id == 10 }
            dummyInf.z = 1.5f
            val prevAmmo = simInf.gunAmmo
            val prevInf = simInf.infiniteFirepowerTimer > 0f
            simInf.step(0.05f)
            if (simInf.overlay == BattleOverlay.DRAFT) simInf.pickDraft(0)
            if (simInf.infiniteFirepowerTimer > 0f) {
                triggeredInf = true
                if (prevInf && simInf.gunAmmo == prevAmmo) shotsDuringInfWithoutAmmoLoss++
            }
        }
        assertTrue("Pants 无限火力 must trigger after 120 gun shots!", triggeredInf)
        assertTrue("During 无限火力, rifle must fire without draining magazine ammo!", shotsDuringInfWithoutAmmoLoss >= 10)

        // ── Rule 8 & 9: Merc Codex ATK, Max 3 Mechs / Max 1 Prismatic, 异常芯片 exact 2pc/4pc math ──
        val fresh = StarportCatalog.freshStarterSaveState(1_796_700_000L)
        assertEquals(0, StarportCatalog.computeMercCodexAtk(fresh))
        val withMercs = fresh.copy(
            cosmeticStars = fresh.cosmeticStars + mapOf("merc_rex" to 2, "merc_nova" to 1),
            mercAdvanceLevels = mapOf("merc_rex" to 5),
        )
        assertTrue("Unlocked mercs + advance levels must permanently accumulate ATK", StarportCatalog.computeMercCodexAtk(withMercs) > 100)

        val sanitized = StarportCatalog.sanitizeEquippedMechs(listOf("mech_helios", "mech_fortune", "mech_titan", "mech_frost"))
        if (BuildConfig.OFFLINE_ONLY) {
            assertTrue("Free Trial edition must return empty mech loadout!", sanitized.isEmpty())
            assertTrue("Free Trial edition activeCosmetics must exclude MECH items!", StarportCatalog.activeCosmetics.none { it.category == CosmeticCategory.MECH })
        } else {
            assertEquals("Max 3 mechs equipped", 3, sanitized.size)
            val prismCount = sanitized.count { id -> StarportCatalog.cosmetics.first { it.id == id }.isPrismatic }
            assertEquals("Strictly at most 1 Prismatic mech allowed in loadout!", 1, prismCount)
        }

        val simChip = BattleSimulation(seed = 9006L)
        simChip.start(stage, CombatBonuses(atkFlat = 200, equippedChipSet = "chip_status"), mapOf("gun" to 1), coop = false)
        val statusDummy = BattleSimulation.LiveEnemy(
            20, grubSpec, 0f, 1.5f, 0f,
            hp = 50_000f, maxHp = 100_000f, shield = 0f, maxShield = 0f, blocksLeft = 0,
            freezeTimer = 2f, burnTimer = 2f, shockTimer = 2f, slowTimer = 2f, grievousTimer = 2f, // 5 statuses -> capped at +12%!
        )
        // 2pc: min(5*3%, 12%) = +12%; 4pc: 50% missing HP / 5% * 1% = +10% -> total 1.22×!
        assertEquals("异常芯片 must grant exact +12% (status cap) + 10% (50% missing HP) = 1.22×!", 1.22f, simChip.computeMechChipMultiplier(statusDummy), 0.001f)
    }

    @Test
    fun rule10And11FiveDimToughnessArmguard70IgnoreSoftDrAndSevenStepWallHit() {
        val stage = StarportCatalog.stageMap.getValue(1)

        // ── Rule 10: Armguard 70% ignoreSoftDr cuts Soft DR but NEVER bypasses Absolute Immunity! ──
        val softEnemySpec = StarportCatalog.enemyMap.getValue("si_shard").copy(softDrProjectile = 0.50f, frontShieldRatio = 0f, immunePhysicalRatio = 0f)
        val absPhysSpec = StarportCatalog.enemyMap.getValue("sw_grub").copy(absoluteImmunePhysical = true)
        val absElemSpec = StarportCatalog.enemyMap.getValue("sw_grub").copy(absoluteImmuneAllElem = true)

        val sNoPen = BattleSimulation(seed = 9010L)
        sNoPen.start(stage, CombatBonuses(atkFlat = 100, critRate = 0f, ignoreSoftDr = 0f), mapOf("gun" to 1), coop = false)
        val sPen70 = BattleSimulation(seed = 9010L)
        sPen70.start(stage, CombatBonuses(atkFlat = 100, critRate = 0f, ignoreSoftDr = 0.70f), mapOf("gun" to 1), coop = false)

        val eSoft0 = BattleSimulation.LiveEnemy(1, softEnemySpec, 0f, 1.5f, 0f, 100_000f, 100_000f, 0f, 0f, 0)
        val eSoft70 = BattleSimulation.LiveEnemy(2, softEnemySpec, 0f, 1.5f, 0f, 100_000f, 100_000f, 0f, 0f, 0)
        val dmg0 = sNoPen.applyDamage(eSoft0, 1000f, ElementType.PHYSICAL, "crawler", allowProc = false, isProjectile = true)
        val outcomes = List(1000) {
            eSoft70.hp = eSoft70.maxHp
            sPen70.applyDamage(eSoft70, 1000f, ElementType.PHYSICAL, "crawler", allowProc = false, isProjectile = true)
        }
        assertEquals("50% soft DR without pen must deal 500", 500f, dmg0, 1f)
        assertTrue("Ignore DR must roll complete bypass or normal reduction", outcomes.all { it == 500f || it == 1000f })
        assertTrue("70% of attacks should bypass soft DR", outcomes.count { it == 1000f } in 640..760)

        val eAbsPhys = BattleSimulation.LiveEnemy(3, absPhysSpec, 0f, 1.5f, 0f, 100_000f, 100_000f, 0f, 0f, 0)
        val eAbsElem = BattleSimulation.LiveEnemy(4, absElemSpec, 0f, 1.5f, 0f, 100_000f, 100_000f, 0f, 0f, 0)
        assertEquals("Armguard 70% MUST NOT bypass absoluteImmunePhysical!", 0f, sPen70.applyDamage(eAbsPhys, 1000f, ElementType.PHYSICAL, "crawler", allowProc = false), 0.01f)
        assertEquals("Armguard 70% MUST NOT bypass absoluteImmuneAllElem!", 0f, sPen70.applyDamage(eAbsElem, 1000f, ElementType.FIRE, "thermo", allowProc = false), 0.01f)
        eAbsElem.brokenTimer = 5f // Prismatic Fortune Mech 破损 pierces absolute elemental immunity!
        assertTrue("破损 status MUST pierce absoluteImmuneAllElem!", sPen70.applyDamage(eAbsElem, 1000f, ElementType.FIRE, "thermo", allowProc = false) > 900f)

        // Strippable Final DR + Boss Windup Interrupt
        val lordSpec = StarportCatalog.enemyMap.getValue("vd_boss_lord")
        assertTrue("vd_boss_lord must have strippableFinalDrStacks > 0", lordSpec.strippableFinalDrStacks >= 3)
        val queenSpec = StarportCatalog.enemyMap.getValue("sw_boss_queen")
        val qBoss = BattleSimulation.LiveEnemy(5, queenSpec, 0f, BattleSimulation.WALL_Z, 0f, 100_000f, 100_000f, 0f, 0f, 0, windupTimer = 0.6f)
        assertTrue(sNoPen.applyControl(qBoss, ControlType.FREEZE, 2.0f))
        assertEquals("Hard CC MUST interrupt Boss attack windup telegraph!", 0f, qBoss.windupTimer, 0.001f)

        // ── Rule 11: Exact 7-Step resolveWallHit Verification ──
        val wallSim = BattleSimulation(seed = 9011L)
        wallSim.start(
            stage,
            CombatBonuses(
                atkFlat = 200,
                wallMaxHp = 1000,
                wallDamageReduce = 0.20f,
                flatWallDr = 10,
                wallBlocks70 = 1,
                wallBlocks60 = 1,
                wallSkinId = "wall_sunmountain", wallSkinStar = 1, hasShieldGrid = true,
            ),
            mapOf("gun" to 1),
            coop = false,
        )
        assertEquals("日照金山 sacrifices 10% HP (1000 -> 900)", 900f, wallSim.hp, 0.5f)
        assertEquals("日照金山 grants 2× 保底护盾 (200)", 200f, wallSim.guaranteedShieldHp, 0.5f)
        assertEquals("盾网 grants 15% 普通护盾 (150)", 150f, wallSim.shieldHp, 0.5f)

        val attacker = BattleSimulation.LiveEnemy(99, StarportCatalog.enemyMap.getValue("sw_grub"), 0f, BattleSimulation.WALL_Z, 0f, 50_000f, 50_000f, 0f, 0f, 0)
        // Step 2: Whole-wall invincibility consumes ZERO blocks/shields/HP!
        wallSim.grantWallInvincibility(3.0f)
        assertEquals(BattleSimulation.WallHitOutcome.INVINCIBLE, wallSim.resolveWallHit(attacker, 500f))
        assertEquals(2, wallSim.wallBlocksLeft)
        assertEquals(150f, wallSim.shieldHp, 0.5f)
        wallSim.enemies.clear()
        repeat(65) { wallSim.step(0.05f) } // 3.25s elapsed -> expires 3.0s invincibility!

        // Step 4: 70% non-boots block consumed first, then 60% boots block!
        val atkHp0 = attacker.hp
        assertEquals(BattleSimulation.WallHitOutcome.BLOCKED_IMMUNITY, wallSim.resolveWallHit(attacker, 500f))
        val counter70 = atkHp0 - attacker.hp
        attacker.shockTimer = 0f // Clear shock (+18%) from 1st counter so 2nd counter measures pure 60% ATK!
        val atkHp1 = attacker.hp
        assertEquals(BattleSimulation.WallHitOutcome.BLOCKED_IMMUNITY, wallSim.resolveWallHit(attacker, 500f))
        val counter60 = atkHp1 - attacker.hp
        assertEquals("Non-boots immunity counter = 70% ATK (140)", 140f, counter70, 2f)
        assertEquals("Boots immunity counter = 60% ATK (120)", 120f, counter60, 2f)

        // Step 5 & Step 6: max(0, 200*(1-0.20) - 10) = 150 -> drains ALL 150 normal shield FIRST, leaving 200 guaranteedShield UNTOUCHED!
        assertEquals(BattleSimulation.WallHitOutcome.ABSORBED_SHIELD, wallSim.resolveWallHit(attacker, 200f))
        assertEquals("Normal shield must be consumed strictly FIRST!", 0f, wallSim.shieldHp, 0.5f)
        assertEquals("Guaranteed shield must remain untouched when normal shield covers hit!", 200f, wallSim.guaranteedShieldHp, 0.5f)

        // Next hit of 125 (after DR: 125*0.8-10 = 90) with 2× shieldMultiplier (sw_acid!) drains 180 of 200 guaranteedShield!
        assertEquals(BattleSimulation.WallHitOutcome.ABSORBED_SHIELD, wallSim.resolveWallHit(attacker, 125f, BattleSimulation.WallHitFlags(shieldMultiplier = 2.0f)))
        assertEquals("2× shield break drains 180 from guaranteedShield (200 -> 20)!", 20f, wallSim.guaranteedShieldHp, 1f)
        assertEquals("Wall HP stays 900 while guaranteed shield absorbs hit!", 900f, wallSim.hp, 0.5f)

        // Step 7: 阖家欢乐 restores HP once and starts a show, without unrelated invulnerability.
        val festSim = BattleSimulation(seed = 9012L)
        festSim.start(stage, CombatBonuses(atkFlat = 100, wallMaxHp = 1000, wallSkinId = "wall_festival", wallSkinStar = 1), mapOf("gun" to 1), coop = false)
        assertEquals(BattleSimulation.WallHitOutcome.LETHAL_SAVED, festSim.resolveWallHit(attacker, 5000f))
        assertEquals("阖家欢乐 lethal save must heal 5% maxHP (50)!", 50f, festSim.hp, 0.5f)
        assertEquals(0f, festSim.wallInvincibleTimer, 0f)
        assertEquals(BattleSimulation.WallHitOutcome.HP_DAMAGED, festSim.resolveWallHit(null, 5000f))
        assertEquals(0f, festSim.hp, 0f)
    }

    @Test
    fun coreAndSkinSlotMatrixEnforces3RegularSkillsBy4Plus1IndependentPrismaticSlotOf3() {
        fun item(id: String) = StarportCatalog.cosmetics.first { it.id == id }

        // 1. Regular CORES: strictly <= 3 skills × <= 4 regular cores!
        var coreGroups = emptyList<SkillCosmeticSlotGroup>()
        listOf("core_thermo", "core_thermo_g2", "core_thermo_g3", "core_thermo_g4").forEach { cid ->
            coreGroups = StarportCatalog.toggleCosmeticInSlotGroups(coreGroups, item(cid)).first
        }
        assertEquals(1, coreGroups.size)
        assertEquals(4, coreGroups[0].regularIds.size)

        listOf("core_cryo", "core_cryo_g2", "core_arc").forEach { cid ->
            coreGroups = StarportCatalog.toggleCosmeticInSlotGroups(coreGroups, item(cid)).first
        }
        assertEquals("Max 3 regular skill families equipped", 3, coreGroups.size)

        // Adding a 4th regular skill (singularity) MUST BE REJECTED!
        val (after4thReg, msg4Reg) = StarportCatalog.toggleCosmeticInSlotGroups(coreGroups, item("core_singularity_g1"))
        assertEquals("4th skill regular core MUST be rejected!", 3, after4thReg.size)
        assertTrue("Rejection toast must mention 3 skills limit: $msg4Reg", msg4Reg.contains("3 种技能"))

        // 2. Independent Prismatic CORE Slot: 1 standalone slot holding up to 3 Prismatic Cores — NOT restricted to the 3 regular skills!
        var prismCores = emptyList<String>()
        // Include core_prism_void (4th skill singularity!) while regular core skills are thermo/cryo/arc -> MUST SUCCEED!
        listOf("core_prism_solar", "core_prism_frost", "core_prism_void").forEach { pid ->
            prismCores = StarportCatalog.toggleIndependentPrismaticSlot(prismCores, item(pid)).first
        }
        assertEquals("Standalone Prismatic Core slot must hold 3 prismatic cores including a 4th skill!", 3, prismCores.size)
        assertTrue("4th-skill prismatic core_prism_void must be allowed in standalone prismatic slot!", "core_prism_void" in prismCores)

        // Adding a 4th prismatic core MUST BE REJECTED!
        val (after4thPrismCore, msg4PrismCore) = StarportCatalog.toggleIndependentPrismaticSlot(prismCores, item("core_prism_thunder"))
        assertEquals("4th prismatic core MUST be rejected (standalone slot max 3)!", 3, after4thPrismCore.size)
        assertTrue("Rejection toast must mention max 3: $msg4PrismCore", msg4PrismCore.contains("3 个"))

        // 3. Regular SKINS: strictly <= 3 skills × <= 4 regular skins + 1 Independent Prismatic SKIN Slot holding up to 3!
        var skinGroups = emptyList<SkillCosmeticSlotGroup>()
        listOf(
            "cmd_crimson", "skin_thermo_g2", "skin_thermo_g3", "skin_thermo_g4",
            "cmd_glacier",
            "cmd_dawn",
        ).forEach { sid ->
            skinGroups = StarportCatalog.toggleCosmeticInSlotGroups(skinGroups, item(sid)).first
        }
        assertEquals(3, skinGroups.size)
        assertEquals(4, skinGroups[0].regularIds.size)
        val (after4thRegSkin, _) = StarportCatalog.toggleCosmeticInSlotGroups(skinGroups, item("cmd_volt"))
        assertEquals("4th skill regular skin MUST be rejected!", 3, after4thRegSkin.size)

        var prismSkins = emptyList<String>()
        // Include skin_prism_starlord (4th skill arc!) while regular skins are thermo/cryo/gun -> MUST SUCCEED!
        listOf("skin_prism_dragon", "skin_prism_phoenix", "skin_prism_starlord").forEach { pid ->
            prismSkins = StarportCatalog.toggleIndependentPrismaticSlot(prismSkins, item(pid)).first
        }
        assertEquals("Standalone Prismatic Skin slot must hold 3 prismatic skins including a 4th skill!", 3, prismSkins.size)
        assertTrue("4th-skill skin_prism_starlord must be allowed in standalone prismatic slot!", "skin_prism_starlord" in prismSkins)

        val (after4thPrismSkin, msg4PrismSkin) = StarportCatalog.toggleIndependentPrismaticSlot(prismSkins, item("skin_prism_valkyrie"))
        assertEquals("4th prismatic skin MUST be rejected (standalone slot max 3)!", 3, after4thPrismSkin.size)
        assertTrue("Rejection toast must mention max 3: $msg4PrismSkin", msg4PrismSkin.contains("3 个"))

        // 4. Multi-core & independent prismatic computeBonuses wiring + 5★ prismatic opening guarantee!
        val vetSave = StarportCatalog.demoVeteranSaveState(1_796_700_000L).copy(
            equippedCoreGroups = coreGroups,
            equippedPrismaticCoreIds = prismCores,
            equippedSkinGroups = skinGroups,
            equippedPrismaticSkinIds = prismSkins,
            cosmeticStars = StarportCatalog.cosmetics.associate { it.id to 5 },
        )
        val bon = StarportCatalog.computeBonuses(vetSave)
        assertEquals(3, bon.equippedCoreGroups.size)
        assertEquals(3, bon.equippedPrismaticCoreIds.size)
        assertEquals(3, bon.equippedSkinGroups.size)
        assertEquals(setOf("thermo", "cryo", "singularity"), bon.prismaticCoreWeights.keys)
        assertEquals(setOf("thermo", "cryo", "singularity"), bon.prismaticCoreGuarantees)
        assertEquals(setOf("skin_prism_dragon", "skin_prism_phoenix", "skin_prism_starlord"), bon.equippedPrismaticSkinIds)
        assertTrue("4 stacked 5★ thermo cores must heavily boost perSkillCoreDmgBonus['thermo']!", (bon.perSkillCoreDmgBonus["thermo"] ?: 0f) >= 2.8f)
        assertTrue("4th-skill independent prismatic skin_prism_starlord must still boost perSkillSkinDmgBonus['arc']!", (bon.perSkillSkinDmgBonus["arc"] ?: 0f) >= 0.45f)

        // 5. Verify unique models and portraits for the current roster.
        val mercs = StarportCatalog.cosmetics.filter { it.category == CosmeticCategory.MERC }
        assertEquals(7, mercs.size)
        assertEquals("Mercenaries must have unique 3D modelIds!", mercs.size, mercs.map { it.modelId }.distinct().size)
        assertEquals("Mercenaries must have unique 2D portraits!", mercs.size, mercs.map { it.assetPath }.distinct().size)

        val mechs = StarportCatalog.cosmetics.filter { it.category == CosmeticCategory.MECH }
        assertEquals(5, mechs.size)
        assertEquals("All 5 mechs must have unique 3D modelIds!", 5, mechs.map { it.modelId }.distinct().size)
        assertEquals("All 5 mechs must have unique 2D portrait assets!", 5, mechs.map { it.assetPath }.distinct().size)

        val cores = StarportCatalog.cosmetics.filter { it.category == CosmeticCategory.CORE }
        assertEquals("Permanent skill and commemorative cores", 95, cores.size)
        assertTrue("Every core must have non-blank 3D modelId", cores.all { it.modelId.isNotBlank() })
        assertTrue("Every core must use dedicated art/cores/*.png", cores.all { it.assetPath.startsWith("art/cores/") })
    }

    @Test
    fun all14BaseSkillsHaveGen1To4AndPrismaticCoresAndSkinsWithLiveMechanics() {
        val cores = StarportCatalog.cosmetics.filter { it.category == CosmeticCategory.CORE }
        val skins = StarportCatalog.cosmetics.filter { it.category == CosmeticCategory.COMMANDER }
        assertEquals(95, cores.size)
        assertEquals(98, skins.size)
        val sixth = setOf("thermo", "crawler", "singularity", "star_barrage", "vibro_blade", "swarm_drone")
        assertEquals(listOf(1, 2), cores.filter { it.coreSkillId == "gun" && it.generation > 0 }.map { it.generation })
        assertEquals(7, cores.count { it.generation == 0 && !it.isPrismatic })
        assertEquals(9, skins.count { it.generation == 0 && !it.isPrismatic && it.id != "cmd_dawn" })
        StarportCatalog.skills.filter { it.id != "gun" }.forEach { sk ->
            val lastGen = when (sk.id) { "napalm" -> 7; in sixth -> 6; else -> 5 }
            val skCores = cores.filter { it.coreSkillId == sk.id }
            assertEquals(sk.id, (0..lastGen).toList(), skCores.map { it.generation }.sorted())
            val g1 = skCores.first { it.generation == 1 }
            assertTrue("Skill ${sk.id} Gen 1 core MUST grant initial skill at battle start!", g1.grantsInitialSkill)
            (2..lastGen).forEach { g ->
                val gx = skCores.first { it.generation == g }
                assertTrue("Skill ${sk.id} Gen $g core MUST declare grantedEntryPool!", gx.grantedEntryPool.isNotEmpty())
            }
            assertEquals("Skill ${sk.id} must have exact 1 Prismatic core!", 1, skCores.count { it.isPrismatic })

            val skSkins = skins.filter { it.coreSkillId == sk.id }
            assertEquals(sk.id, (0..lastGen).toList(), skSkins.map { it.generation }.sorted())
        }

        // Test 1: Gen 1 Initial Core (core_cryo) + Gen 4 Core (core_cryo_g4 云朵软糖羊驼) -> auto-learns cryo at 0:00 AND grants 1 instant entry!
        val stage = StarportCatalog.stageMap.getValue(1)
        val saveG1G4 = StarportCatalog.freshStarterSaveState(1_796_700_000L).copy(
            commanderLevel = 20,
            equippedCoreGroups = listOf(SkillCosmeticSlotGroup("cryo", listOf("core_cryo", "core_cryo_g4"))),
            equippedSkinGroups = listOf(SkillCosmeticSlotGroup("cryo", listOf("skin_cryo_g4"))),
            cosmeticStars = mapOf("core_cryo" to 3, "core_cryo_g4" to 4, "skin_cryo_g4" to 4),
        )
        val bonG1G4 = StarportCatalog.computeBonuses(saveG1G4)
        assertTrue("core_cryo must register cryo in initialLearnedSkillsFromCores", "cryo" in bonG1G4.initialLearnedSkillsFromCores)
        assertTrue("core_cryo_g4 must register grantedEntryPool for cryo", bonG1G4.coreGrantedEntriesBySkill["cryo"]?.isNotEmpty() == true)
        assertTrue("4★ skin_cryo_g4 (+240 ATK) must increase atkFlat by at least +240 over baseline!", bonG1G4.atkFlat >= 300)
        assertTrue("Equipped cores must boost critDmg above base 1.25f", bonG1G4.critDmg > 1.25f)

        val sim = BattleSimulation(seed = 20261210L)
        sim.start(stage, bonG1G4, mapOf("gun" to 1, "cryo" to 10), coop = false, customSeed = 20261210L, commanderLv = 20)
        assertTrue("Gen 1 Core core_cryo MUST auto-learn 'cryo' immediately at battle start!", "cryo" in sim.activeSkills)
        val cryoPool = setOf("并排霜锥", "寒锋贯刺")
        assertEquals(cryoPool, bonG1G4.coreGrantedEntriesBySkill.getValue("cryo").single().toSet())
        assertTrue("Gen 4 core must grant a live cryo card", sim.skillEntries.single() in cryoPool)

        // Test 2: Gen 3 Core ONLY (core_laser_g3 南瓜小巫 -> 定点聚能) without Gen 1 does NOT auto-learn orbital_laser at start,
        //         and IMMEDIATELY grants "定点聚能" the instant orbital_laser is learned in-run!
        val saveG3Only = StarportCatalog.freshStarterSaveState(1_796_700_000L).copy(
            commanderLevel = 20,
            equippedCoreGroups = listOf(SkillCosmeticSlotGroup("orbital_laser", listOf("core_laser_g3"))),
            cosmeticStars = mapOf("core_laser_g3" to 3),
        )
        val sim2 = BattleSimulation(seed = 20261211L)
        sim2.start(stage, StarportCatalog.computeBonuses(saveG3Only), mapOf("gun" to 1, "orbital_laser" to 10), coop = false, customSeed = 20261211L, commanderLv = 20)
        assertFalse("Gen 3 Core alone must NOT auto-learn orbital_laser before drafting it!", "orbital_laser" in sim2.activeSkills)
        assertFalse("定点聚能 must NOT be active before orbital_laser is learned!", "定点聚能" in sim2.skillEntries)
        // Draft until we learn orbital_laser
        var learnedLaser = false
        for (attempt in 0 until 40) {
            sim2.openDraft()
            val idx = sim2.draftOptions.indexOfFirst { it.id == "learn_orbital_laser" }
            if (idx >= 0) {
                sim2.pickDraft(idx)
                learnedLaser = true
                break
            }
            sim2.resumeBattle()
        }
        assertTrue("Should be able to draft learn_orbital_laser at commanderLv=20", learnedLaser)
        assertTrue("Learning orbital_laser MUST immediately trigger core_laser_g3 grant [定点聚能]!", "定点聚能" in sim2.skillEntries)

        // Test 3: Live combat trigger for skin_cryo_g4 (云朵软糖羊驼) keeps its star bonus and only stacks frostbite on trail contact.
        sim.enemies.clear()
        val boss = BattleSimulation.LiveEnemy(77, StarportCatalog.enemyMap.getValue("sw_boss_queen"), 0f, 1.4f, 0f, 500_000f, 500_000f, 0f, 0f, 0)
        sim.enemies.add(boss)
        sim.cooldowns["gun"] = 99f
        sim.cooldowns["cryo"] = 0f
        sim.step(0.05f)
        assertEquals("The trail is created in flight, not on the target at cast time", 0, boss.frostbiteStacks)
        assertTrue(sim.frostTrails.isEmpty())
        assertTrue("云朵软糖羊驼 4★ skin must deal bonus % maxHP ice damage to Boss!", boss.hp < 495_000f)
    }

    @Test
    fun weightedGemRollingAndRefiningHeavilyReducesRareAndUltraRareOdds() {
        val rng = kotlin.random.Random(20261210L)
        val n = 4000
        val pantsTierCounts = mutableMapOf<GemRollTier, Int>()
        var instakillHits = 0
        var pctCritPantsHits = 0
        repeat(n) { i ->
            val g = StarportCatalog.rollGem(rarity = 7, slotFilter = EquipSlot.PANTS, uid = "p_$i", rng = rng)
            pantsTierCounts[g.rollTier] = (pantsTierCounts[g.rollTier] ?: 0) + 1
            if (g.affixKey == "instakill") instakillHits++
            if (g.affixKey == "pct_crit_p") pctCritPantsHits++
        }
        val normalCnt = pantsTierCounts[GemRollTier.NORMAL] ?: 0
        val advCnt = pantsTierCounts[GemRollTier.ADVANCED] ?: 0
        val rareCnt = pantsTierCounts[GemRollTier.RARE] ?: 0
        val ultraCnt = pantsTierCounts[GemRollTier.ULTRA_RARE] ?: 0
        assertTrue("NORMAL ($normalCnt) must heavily outnumber ADVANCED ($advCnt)", normalCnt > advCnt * 2)
        assertTrue("ADVANCED ($advCnt) must heavily outnumber RARE ($rareCnt)", advCnt > rareCnt * 5)
        assertTrue("RARE ($rareCnt) must outnumber ULTRA_RARE ($ultraCnt)", rareCnt > ultraCnt)
        // Uniform odds on ~43 Pants r7 affixes would be ~2.3% (~93 hits); weighted ULTRA_RARE must be FAR lower (< 0.8%!)
        assertTrue("instakill hits ($instakillHits/$n) must be strictly < 0.8% (< 32)", instakillHits < 32)
        assertTrue("pct_crit_p hits ($pctCritPantsHits/$n) must be strictly < 0.8% (< 32)", pctCritPantsHits < 32)

        var teleportHits = 0
        repeat(n) { i ->
            val g = StarportCatalog.rollGem(rarity = 7, slotFilter = EquipSlot.BOOTS, uid = "b_$i", rng = rng)
            if (g.affixKey == "teleport") teleportHits++
        }
        assertTrue("Boots teleport hits ($teleportHits/$n) must be strictly < 0.8% (< 32)", teleportHits < 32)
    }

    @Test
    fun zeroOriginalBangBangSkillNamesLeakAnywhereInCatalogAndSkillData() {
        val forbidden = listOf(
            "温压弹", "干冰弹", "电磁穿刺", "装甲车", "高能射线", "制导激光",
            "冰暴发生器", "跃迁电子", "旋风加农", "空投轰炸", "压缩气刃", "燃油弹", "无人机冲击",
            "热熔温压弹", "焦土策略", "钢铁洪流", "战术核弹", "冰霜加农", "旋风气刃", "烈焰龙卷", "电磁裂变",
        )
        fun assertClean(context: String, text: String) {
            forbidden.forEach { bad ->
                assertFalse("Leaked original skill name '$bad' in $context: $text", text.contains(bad))
            }
        }
        StarportCatalog.skills.forEach { sk ->
            assertClean("skill:${sk.id}:name", sk.name)
            assertClean("skill:${sk.id}:desc", sk.description)
            sk.milestones.forEach { (lv, eff) -> assertClean("skill:${sk.id}:lv$lv", eff) }
        }
        StarportCatalog.mechChipSets.forEach { ch ->
            assertClean("chip:${ch.id}:name", ch.name)
            assertClean("chip:${ch.id}:2pc", ch.set2Desc)
            assertClean("chip:${ch.id}:4pc", ch.set4Desc)
        }
        assertTrue("StarportSkillData must have >= 150 base-game DAG entries", StarportSkillData.entries.size >= 150)
        StarportSkillData.entries.forEach { e ->
            assertClean("dag:${e.id}:name", e.name)
            assertClean("dag:${e.id}:desc", e.description)
        }
        StarportCatalog.cosmetics.forEach { c ->
            assertClean("cosmetic:${c.id}:name", c.name)
            assertClean("cosmetic:${c.id}:bonus", c.bonusLabel)
            c.grantedEntryPool.forEach { g -> assertClean("cosmetic:${c.id}:grant", g) }
        }
        StarportGemData.authenticAffixPool.forEach { af ->
            assertClean("gem:${af.key}:short", af.shortLabel)
            assertClean("gem:${af.key}:full", af.fullName)
            af.effectTextByRarity.forEach { (r, txt) ->
                assertClean("gem:${af.key}:r$r", txt)
                assertFalse("Gem ${af.key} r$r must NOT mention 至尊", txt.contains("至尊"))
            }
        }
    }

    @Test
    fun rebalancedSkillDamageKeepsActiveSkillsBalancedAndEnforcesExactDagGates() {
        // 1. Exact DAG verification: thermo_super requires thermo_area + thermo_dmg + Lv.14 and is MUTEX with thermo_burst; Lv.26 bypasses BOTH!
        val superThermoDef = StarportSkillData.entryById.getValue("thermo_super")
        assertFalse(
            "thermo_super must be blocked before Lv.14 & prereqs",
            StarportSkillData.isEntryEligible(superThermoDef, listOf("thermo"), emptySet(), emptyMap(), mapOf("thermo" to 10), 1),
        )
        assertTrue(
            "thermo_super must unlock at Lv.14 once thermo_area + thermo_dmg taken",
            StarportSkillData.isEntryEligible(superThermoDef, listOf("thermo"), setOf("thermo_area", "thermo_dmg"), emptyMap(), mapOf("thermo" to 14), 1),
        )
        assertFalse(
            "thermo_super must be MUTEX with thermo_burst before Lv.26",
            StarportSkillData.isEntryEligible(superThermoDef, listOf("thermo"), setOf("thermo_area", "thermo_dmg", "thermo_burst"), emptyMap(), mapOf("thermo" to 14), 1),
        )
        assertTrue(
            "thermo Lv.26 MUST bypass BOTH prereqs AND mutex for thermo_super!",
            StarportSkillData.isEntryEligible(superThermoDef, listOf("thermo"), setOf("thermo_burst"), emptyMap(), mapOf("thermo" to 26), 1),
        )

        // 2. Rebalanced active skills must not one-shot the first boss.
        val firstBossStage = StarportCatalog.stageMap.getValue(5)
        val sim = BattleSimulation(seed = 20261210L)
        sim.start(firstBossStage, CombatBonuses(atkFlat = 200, critRate = 0f), mapOf("gun" to 1, "thermo" to 1, "arc" to 1), coop = false, customSeed = 20261210L)
        sim.enemies.clear()
        sim.cooldowns["gun"] = 999f
        val boss = BattleSimulation.LiveEnemy(901, StarportCatalog.enemyMap.getValue(firstBossStage.bossId), 0f, 1.4f, 0f, 10_000f, 10_000f, 0f, 0f, 0)
        sim.enemies.add(boss)
        sim.activeSkills.addAll(listOf("thermo", "arc"))
        sim.cooldowns["thermo"] = 0f
        sim.cooldowns["arc"] = 0f
        repeat(25) { sim.step(1f / 30f) }
        val dealt = 10_000f - boss.hp
        assertTrue("Rebalanced thermo+arc Lv.1 single cast ($dealt) should deal meaningful yet controlled damage (250..1400) vs 10k Boss!", dealt in 250f..1400f)
    }

    @Test
    fun zeroSuperWeaponOrSkillFusionSystemRemainsInFreeEdition() {
        val bannedTerms = listOf("超武", "融合超武", "技能融合", "烈焰龙卷")
        fun assertNoBanned(ctx: String, text: String) {
            bannedTerms.forEach { bad ->
                assertFalse("Banned super-weapon/fusion term '$bad' found in $ctx: $text", text.contains(bad))
            }
        }
        // 1. ZERO fusion_* IDs or banned terms across ALL 160 StarportSkillData entries!
        assertEquals(160, StarportSkillData.entries.size)
        StarportSkillData.entries.forEach { e ->
            assertFalse("Entry ID ${e.id} must NOT start with fusion_", e.id.startsWith("fusion_"))
            assertTrue("Req IDs in ${e.id} must NOT contain fusion_", e.reqEntryIds.none { it.startsWith("fusion_") })
            assertTrue("Mutex IDs in ${e.id} must NOT contain fusion_", e.mutexEntryIds.none { it.startsWith("fusion_") })
            assertNoBanned("dag:${e.id}:name", e.name)
            assertNoBanned("dag:${e.id}:desc", e.description)
        }
        // 2. ZERO banned terms across skills, cosmetics, gems, and ALL 16 standard mech chip sets from final_unified.json -> chips!
        StarportCatalog.skills.forEach { sk ->
            assertNoBanned("skill:${sk.id}", sk.name + sk.description)
        }
        StarportCatalog.cosmetics.forEach { c ->
            assertNoBanned("cosmetic:${c.id}", c.name + c.bonusLabel)
        }
        StarportGemData.authenticAffixPool.forEach { af ->
            assertNoBanned("gem:${af.key}", af.shortLabel + af.fullName + af.effectTextByRarity.values.joinToString())
        }
        assertEquals("Free edition must expose all 16 standard mech chip sets from final_unified.json", 16, StarportCatalog.mechChipSets.size)
        val stage1 = StarportCatalog.stageMap.getValue(1)
        StarportCatalog.mechChipSets.forEach { chip ->
            assertNoBanned("chip:${chip.id}", chip.name + chip.set2Desc + chip.set4Desc)
            val sim = BattleSimulation(seed = 101L)
            sim.start(stage1, CombatBonuses(atkFlat = 200, equippedChipSet = chip.id), mapOf("gun" to 10), coop = false, customSeed = 101L)
            val dummy = BattleSimulation.LiveEnemy(1, StarportCatalog.enemyMap.getValue("sw_grub"), 0f, 1.5f, 0f, 500f, 1000f, 0f, 0f, 0)
            val mul = sim.computeMechChipMultiplier(dummy)
            assertTrue("Chip ${chip.id} multiplier ($mul) must be >= 1.0f", mul >= 1.0f)
        }

        // 3. wind_thunder (雷霆飓风) triggers authentic Electric VORTEX + Paralyze WITHOUT spawning fake FIRE pools!
        val sim = BattleSimulation(seed = 20261210L)
        sim.start(stage1, CombatBonuses(atkFlat = 200), mapOf("gun" to 1, "singularity" to 14), coop = false, customSeed = 20261210L)
        sim.enemies.clear()
        sim.cooldowns["gun"] = 999f
        val target = BattleSimulation.LiveEnemy(888, StarportCatalog.enemyMap.getValue("sw_grub"), 0f, 1.2f, 0f, 50_000f, 50_000f, 0f, 0f, 0)
        sim.enemies.add(target)
        sim.activeSkills.add("singularity")
        sim.takenEntryIds.add("wind_thunder")
        sim.cooldowns["singularity"] = 0f
        repeat(45) { sim.step(1f / 30f) }
        assertTrue("wind_thunder singularity must spawn VORTEX pool", sim.pools.any { it.kind == BattleSimulation.PoolKind.VORTEX })
        assertTrue("wind_thunder singularity must NOT spawn fake FIRE pool", sim.pools.none { it.kind == BattleSimulation.PoolKind.FIRE })
        assertTrue("wind_thunder singularity must deal damage to enemy", target.hp < 50_000f)
    }

    @Test
    fun combatFeelTuningExactAreaProjectileSpeedCrawlerKnockbackAndRifleTiming() {
        val stage1 = StarportCatalog.stageMap.getValue(1)
        val grub = StarportCatalog.enemyMap.getValue("sw_grub")

        // 1. Initial Pulse Rifle timing: reload = 3.0s, fire rate = 1.5 shots/s (0.6667s/shot), bullet speed unchanged (2.95)!
        val simGun = BattleSimulation(seed = 20261211L)
        simGun.start(stage1, CombatBonuses(atkFlat = 200, critRate = 0f), mapOf("gun" to 1), coop = false, customSeed = 20261211L)
        assertEquals("Initial rifle reload MUST be 3.0s", 3.0f, simGun.gunReloadDuration, 0.001f)
        assertEquals("Initial rifle fire rate MUST be 1.5 shots/s", 1.5f, BattleSimulation.BASE_GUN_FIRE_RATE_PER_SEC, 0.001f)
        simGun.enemies.clear()
        simGun.enemies.add(BattleSimulation.LiveEnemy(1, grub, 0f, 1.5f, 0f, 50_000f, 50_000f, 0f, 0f, 0))
        simGun.cooldowns["gun"] = 0f
        simGun.step(0.02f)
        assertEquals("Initial rifle shot interval MUST be 1/1.5s (~0.6667s)", 1f / 1.5f, simGun.cooldowns["gun"] ?: 0f, 0.002f)
        val gunBullet = simGun.bullets.first { it.sourceSkill == "gun" }
        assertEquals("Gun bullet speed MUST stay unchanged at 2.95", 2.95f, kotlin.math.hypot(gunBullet.vx, gunBullet.vz), 0.02f)
        assertEquals("Gun targeting range MUST stay unchanged at 2.85", 2.85f, BattleSimulation.engagementRangeZ("gun"), 0.001f)

        // 2. Non-gun projectile speed -50% AND skill initial area/explosion radius -20% (NOT targeting range)!
        val simProj = BattleSimulation(seed = 20261211L)
        simProj.start(
            stage1,
            CombatBonuses(atkFlat = 200, critRate = 0f),
            mapOf("gun" to 1, "thermo" to 1, "cryo" to 1, "vibro_blade" to 1, "napalm" to 1, "zero_field" to 1, "singularity" to 1),
            coop = false,
            customSeed = 20261211L,
        )
        simProj.enemies.clear()
        simProj.cooldowns["gun"] = 999f
        simProj.enemies.add(BattleSimulation.LiveEnemy(2, grub, 0f, 1.1f, 0f, 50_000f, 50_000f, 0f, 0f, 0))
        simProj.activeSkills.addAll(listOf("thermo", "cryo", "vibro_blade", "napalm", "zero_field", "singularity"))
        simProj.activeSkills.forEach { simProj.cooldowns[it] = 0f }
        simProj.step(0.02f)
        val thermoB = simProj.bullets.first { it.sourceSkill == "thermo" }
        val cryoB = simProj.bullets.first { it.sourceSkill == "cryo" }
        val bladeB = simProj.bullets.first { it.sourceSkill == "vibro_blade" }
        assertEquals("Thermo speed must be -50% (1.325)", 1.325f, kotlin.math.hypot(thermoB.vx, thermoB.vz), 0.02f)
        assertEquals("Thermo AOE radius must be -20% (0.304)", 0.304f, thermoB.aoeRadius, 0.005f)
        assertEquals("Cryo speed must be -50% (1.45)", 1.45f, kotlin.math.hypot(cryoB.vx, cryoB.vz), 0.02f)
        assertEquals("Cryo hitWidth must be -20% (0.088)", 0.088f, cryoB.hitWidth, 0.005f)
        assertEquals("VibroBlade speed must be -50% (1.175)", 1.175f, kotlin.math.hypot(bladeB.vx, bladeB.vz), 0.02f)
        assertEquals("VibroBlade full width", .506f, bladeB.hitWidth * 2, .00001f)
        assertEquals("Napalm fire pool radius must be -20% (0.272)", 0.272f, simProj.pools.first { it.kind == BattleSimulation.PoolKind.FIRE }.radius, 0.005f)
        assertEquals("ZeroField ice pool radius must be -20% (0.336)", 0.336f, simProj.pools.first { it.kind == BattleSimulation.PoolKind.ICE }.radius, 0.005f)
        assertEquals("Vortex contact radius includes the 0.10 reach", .341f,
            simProj.pools.first { it.kind == BattleSimulation.PoolKind.VORTEX }.radius + .10f, .00001f)

        // 3. A base crawler covers 0.506 across, at the existing travel speed.
        val simCrw = BattleSimulation(seed = 20261211L)
        simCrw.start(stage1, CombatBonuses(atkFlat = 200, critRate = 0f), mapOf("gun" to 1, "crawler" to 1), coop = false, customSeed = 20261211L)
        simCrw.enemies.clear()
        simCrw.cooldowns["gun"] = 999f
        val centerBait = BattleSimulation.LiveEnemy(10, grub, 0f, 0.35f, 0f, 50_000f, 50_000f, 0f, 0f, 0)
        val sideTarget = BattleSimulation.LiveEnemy(11, grub, 0.252f, 0.35f, 0f, 50_000f, 50_000f, 0f, 0f, 0)
        simCrw.enemies.addAll(listOf(centerBait, sideTarget))
        simCrw.activeSkills.add("crawler")
        simCrw.cooldowns["crawler"] = 0f
        simCrw.step(0.02f)
        val crawler = simCrw.crawlers.first()
        assertEquals("Crawler travel speed MUST be boosted +20% (0.85 * 0.36 = 0.306)", 0.306f, crawler.speed, 0.005f)
        repeat(25) { simCrw.step(1f / 30f) }
        assertTrue("The base crawler must hit inside the 0.253 half-width", sideTarget.hp < 50_000f)

        // 4. Knockback: -50% effect (knockbackAnim=0.50, stagger=0.375) & -70% distance (0.30x)!
        val kbEnemy = BattleSimulation.LiveEnemy(20, grub, 0f, 1.0f, 0f, 10_000f, 10_000f, 0f, 0f, 0, attackCooldown = 0f)
        assertTrue(simCrw.applyControl(kbEnemy, ControlType.KNOCKBACK, 1.0f))
        assertEquals("Knockback distance MUST be reduced by 70% (+0.30)", 1.30f, kbEnemy.z, 0.001f)
        assertEquals("Knockback recoil anim MUST be reduced by 50% (0.50)", 0.50f, kbEnemy.knockbackAnim, 0.001f)
        assertEquals("Knockback attack stagger MUST be reduced by 50% (0.375)", 0.375f, kbEnemy.attackCooldown, 0.001f)
    }

    @Test
    fun gemRefineYellowPlusExactCostsPermanentCommitAndContinuousReroll() {
        // Only yellow, red and supreme gems support refining.
        for (r in 1..4) {
            assertFalse("Rarity $r must NOT be refinable", StarportCatalog.canRefineRarity(r))
            assertEquals(-1, StarportCatalog.refineStoneCost(r))
        }
        assertTrue(StarportCatalog.canRefineRarity(5))
        assertTrue(StarportCatalog.canRefineRarity(6))
        assertTrue(StarportCatalog.canRefineRarity(7))
        assertEquals("Yellow (r5) MUST cost 6 Refine Stones", 6, StarportCatalog.refineStoneCost(5))
        assertEquals("Red (r6) costs 12 per roll", 12, StarportCatalog.refineStoneCost(6))
        assertEquals("Supreme (r7) costs 20 per roll", 20, StarportCatalog.refineStoneCost(7))

        val helmetTmpl = StarportCatalog.affixPool.first { it.slot == EquipSlot.HELMET && it.minRarity == 1 && it.maxRarity == 7 }
        fun saveWithHelmetGem(rarity: Int, stones: Int, locked: Boolean = false): PlayerSaveState {
            val base = StarportCatalog.freshStarterSaveState(1_796_700_000L)
            val gem = StarportCatalog.createGemFromTemplate(helmetTmpl, rarity, "test_g_$rarity", locked = locked)
            return base.copy(potions = stones, gemBag = listOf(gem), mergeableBagGems = 1)
        }

        val rng = kotlin.random.Random(20261211)
        fun roll(save: PlayerSaveState, previous: PendingRefine? = null): StarportCatalog.GemRefineOutcome {
            val attempt = StarportCatalog.refineOwnedGem(save, save.gemBag.single(), previous, rng = rng)
            val guard = attempt.guardGem ?: return attempt
            assertSame(save, attempt.updatedSave)
            return StarportCatalog.refineOwnedGem(save, guard, previous, confirmed = true, rng = rng)
        }

        // 2. Purple (r4) rejected even with 999 stones!
        val purpleRes = roll(saveWithHelmetGem(4, 999))
        assertFalse("Purple gem MUST be rejected from refine", purpleRes.success)
        assertEquals(999, purpleRes.updatedSave.potions)

        // 3. Locked Yellow (r5) rejected with 0 cost!
        val lockedRes = roll(saveWithHelmetGem(5, 50, locked = true))
        assertFalse("Locked gem MUST be rejected", lockedRes.success)
        assertEquals(50, lockedRes.updatedSave.potions)

        // Check both sides of each price boundary, including the cost shown on the reel.
        listOf(5 to 6, 6 to 12, 7 to 20).forEach { (rar, expectedCost) ->
            val short = saveWithHelmetGem(rar, expectedCost - 1)
            val rejected = roll(short)
            assertFalse(rejected.success)
            assertSame(short, rejected.updatedSave)
            assertNull(rejected.pendingRefine)
            assertTrue(rejected.errorMessage.orEmpty().contains(expectedCost.toString()))
            val startSave = saveWithHelmetGem(rar, expectedCost)
            val origKey = startSave.gemBag.single().affixKey
            val out = roll(startSave)
            assertTrue("Rarity $rar with exact $expectedCost stones must succeed", out.success)
            assertEquals("Exact $expectedCost stones must be deducted", 0, out.updatedSave.potions)
            val pr = out.pendingRefine!!
            assertEquals(expectedCost, pr.stoneCost)
            val savedGem = out.updatedSave.gemBag.single()
            assertEquals(startSave.gemPresets, out.updatedSave.gemPresets)
            assertEquals(startSave.gemBag.single().uid, savedGem.uid)
            assertEquals("New gem MUST be permanently committed to save immediately!", pr.committedGem, savedGem)
            assertNotEquals("Refined affix must differ from previous affix", origKey, savedGem.affixKey)
            assertTrue("Reel samples must contain >= 10 entries for rolling animation", pr.reelSamples.size >= 10)
            assertEquals("Reel must end on exact committed affix fullName", savedGem.fullName, pr.reelSamples.last())
        }

        // Continuous yellow rolls leave 2 after three successful replacements.
        var curSave = saveWithHelmetGem(5, 20)
        var previous: PendingRefine? = null
        repeat(3) { stepIdx ->
            val out = roll(curSave, previous)
            assertTrue("Continuous roll #${stepIdx + 1} must succeed", out.success)
            curSave = out.updatedSave
            previous = out.pendingRefine
            assertEquals(stepIdx + 1, previous?.rollNonce)
            assertEquals(stepIdx + 1, previous?.rollCount)
        }
        assertEquals("After 3 Yellow rolls from 20 stones, 2 stones must remain", 2, curSave.potions)
        val blocked4th = roll(curSave, previous)
        assertFalse("4th Yellow roll with only 2 stones MUST fail", blocked4th.success)
        assertEquals(2, blocked4th.updatedSave.potions)

        // Supreme rolls charge the full amount again on "continue". A rejected
        // third attempt must keep both the 19 remaining and the second result.
        val first = roll(saveWithHelmetGem(7, 59))
        assertEquals(39, first.updatedSave.potions)
        val second = roll(first.updatedSave, first.pendingRefine)
        assertEquals(20, second.pendingRefine?.stoneCost)
        assertEquals(2, second.pendingRefine?.rollCount)
        assertEquals(19, second.updatedSave.potions)
        val third = roll(second.updatedSave, second.pendingRefine)
        assertFalse(third.success)
        assertSame(second.updatedSave, third.updatedSave)
    }

    @Test
    fun earlyDozensOfStagesKeepMonsterDamageLowAndRifleDamageBoosted() {
        // 1. Check all 150 stages and original stepped HP curve: strictly monotonic + crisp ~+44% HP jump every 10 stages!
        for (st in 2..150) {
            assertTrue("Stage $st HP scale must strictly exceed Stage ${st - 1}", BattleSimulation.stageScaleFor(st) > BattleSimulation.stageScaleFor(st - 1))
            assertTrue(
                "Stage $st normal melee dmg must exceed Stage ${st - 1}",
                BattleSimulation.computeEnemyAttackDamage(EnemyTier.NORMAL, "sw_grub", false, st) >
                    BattleSimulation.computeEnemyAttackDamage(EnemyTier.NORMAL, "sw_grub", false, st - 1),
            )
            assertTrue(
                "Stage $st elite dmg must exceed Stage ${st - 1}",
                BattleSimulation.computeEnemyAttackDamage(EnemyTier.ELITE, "sw_mantis", false, st) >
                    BattleSimulation.computeEnemyAttackDamage(EnemyTier.ELITE, "sw_mantis", false, st - 1),
            )
            assertTrue(
                "Stage $st boss dmg must exceed Stage ${st - 1}",
                BattleSimulation.computeEnemyAttackDamage(EnemyTier.BOSS, "sw_boss_queen", false, st) >
                    BattleSimulation.computeEnemyAttackDamage(EnemyTier.BOSS, "sw_boss_queen", false, st - 1),
            )
        }
        // Every 10-stage tier boundary (10->11, ..., 90->91) must deliver a clear stepped HP jump (>= 1.30x vs +9.5% intra-tier)!
        for (boundary in listOf(10, 20, 30, 40, 50, 60, 70, 80, 90)) {
            val intraRatio = BattleSimulation.stageScaleFor(boundary) / BattleSimulation.stageScaleFor(boundary - 1)
            val stepRatio = BattleSimulation.stageScaleFor(boundary + 1) / BattleSimulation.stageScaleFor(boundary)
            assertEquals("Intra-tier HP step must be smooth +9.5%", 1.095f, intraRatio, 0.01f)
            assertTrue("Tier boundary S$boundary->S${boundary + 1} stepRatio ($stepRatio) must jump >= 1.30x!", stepRatio >= 1.30f)
        }
        // 2. Across first 30 stages (T1-T3): Normal = single digits (3..10.5), Elite = tens (22..92), Boss = hundreds (145..750); constant within any stage!
        for (st in listOf(1, 5, 10, 15, 20, 25, 30)) {
            val normMelee = BattleSimulation.computeEnemyAttackDamage(EnemyTier.NORMAL, "sw_grub", isRanged = false, stageId = st)
            val normRanged = BattleSimulation.computeEnemyAttackDamage(EnemyTier.NORMAL, "si_frost", isRanged = true, stageId = st)
            val eliteDmg = BattleSimulation.computeEnemyAttackDamage(EnemyTier.ELITE, "sw_mantis", isRanged = false, stageId = st)
            val bossDmg = BattleSimulation.computeEnemyAttackDamage(EnemyTier.BOSS, "sw_boss_queen", isRanged = false, stageId = st)
            assertTrue("Stage $st normal melee ($normMelee) must be single-digit (3..10.5)", normMelee in 3f..10.5f)
            assertTrue("Stage $st normal ranged ($normRanged) must be single-digit (2..8)", normRanged in 2f..8f)
            assertTrue("Stage $st elite ($eliteDmg) must be in tens (20..95)", eliteDmg in 20f..95f)
            assertTrue("Stage $st boss ($bossDmg) must be in hundreds (140..750)", bossDmg in 140f..750f)
        }
        // Endgame Stage 100 escalates strongly (Boss >1,800x HP, Normal Armored Tide >8,500x HP, Boss hit >14,000)
        assertTrue("Stage 100 HP scale must exceed 1,800x", BattleSimulation.stageScaleFor(100) > 1_800f)
        assertTrue("Stage 100 Boss dmg must exceed 14,000", BattleSimulation.computeEnemyAttackDamage(EnemyTier.BOSS, "sw_boss_queen", false, 100) > 14_000f)

        // 3. Rifle firepower boost: rookie Lv.1 rifle hits hard (>= 35/shot at mid-range) with one starter star.
        val fresh = StarportCatalog.freshStarterSaveState(1_796_700_000L)
        assertEquals(10, StarportCatalog.computePower(fresh))
        val freshBonuses = StarportCatalog.computeBonuses(fresh)
        assertTrue("Rookie gunAtkFlat (${freshBonuses.gunAtkFlat}) must be >= 36", freshBonuses.gunAtkFlat >= 36)
        val sim = BattleSimulation(seed = 20261211L)
        sim.start(StarportCatalog.stageMap.getValue(1), freshBonuses.copy(critRate = 0f), fresh.skillLevels, coop = false, customSeed = 20261211L)
        sim.enemies.clear()
        val grub = BattleSimulation.LiveEnemy(1, StarportCatalog.enemyMap.getValue("sw_grub"), 0f, 1.4f, 0f, 10_000f, 10_000f, 0f, 0f, 0)
        sim.enemies.add(grub)
        sim.cooldowns["gun"] = 0f
        repeat(20) { sim.step(1f / 30f) }
        val singleShotDmg = 10_000f - grub.hp
        assertTrue("Boosted rookie Lv.1 rifle single shot ($singleShotDmg) must deal >= 35 damage!", singleShotDmg >= 35f)
    }

    @Test
    fun equippedCoreAndSkinSlotsExposeAccurateDetailedEffectsAtCurrentStar() {
        val vet = StarportCatalog.demoVeteranSaveState(1_796_700_000L)
        // Verify every equipped Regular Core, Prismatic Core, Regular Skin, and Prismatic Skin has rich non-empty detail & summary
        vet.equippedCoreGroups.forEach { grp ->
            val items = grp.regularIds.mapNotNull { id -> StarportCatalog.cosmetics.firstOrNull { it.id == id } }
            assertTrue("Core group ${grp.skillId} must resolve equipped items", items.isNotEmpty())
            val summary = StarportCatalog.summarizeCosmeticSlot(vet, items, isCore = true)
            assertTrue("Core slot summary must be non-blank", summary.isNotBlank())
            items.forEach { ci ->
                val detail = StarportCatalog.describeEquippedCosmetic(vet, ci)
                assertTrue("Core ${ci.id} must report >= 2 detailed stat pills", detail.statPills.size >= 2)
                if (ci.grantsInitialSkill) {
                    assertTrue("Gen-1 initial core ${ci.id} must describe initial skill learning", detail.statPills.any { it.contains("自动习得") })
                }
                if (ci.grantedEntryPool.isNotEmpty()) {
                    assertTrue("Gen 2-4 core ${ci.id} must list granted entry pool", detail.statPills.any { it.contains("立得词条") })
                }
            }
        }
        val prismCores = vet.equippedPrismaticCoreIds.mapNotNull { id -> StarportCatalog.cosmetics.firstOrNull { it.id == id } }
        assertTrue("Prismatic core slot summary must show weight & final dmg", StarportCatalog.summarizeCosmeticSlot(vet, prismCores, isCore = true).contains("权重"))
        prismCores.forEach { pc ->
            val d = StarportCatalog.describeEquippedCosmetic(vet, pc)
            assertTrue("Prismatic core ${pc.id} must show final damage pill", d.statPills.any { it.contains("独立终伤") })
        }
        vet.equippedSkinGroups.forEach { grp ->
            val items = grp.regularIds.mapNotNull { id -> StarportCatalog.cosmetics.firstOrNull { it.id == id } }
            val summary = StarportCatalog.summarizeCosmeticSlot(vet, items, isCore = false)
            assertTrue("Skin slot summary must be non-blank", summary.isNotBlank())
            items.forEach { si ->
                val detail = StarportCatalog.describeEquippedCosmetic(vet, si)
                assertTrue("Skin ${si.id} must report >= 1 stat pill", detail.statPills.isNotEmpty())
                assertTrue("Skin ${si.id} must report milestones", detail.milestones.isNotEmpty())
            }
        }
    }

    @Test
    fun rookieFocusedDraftClearsOpeningStagesWhileCasualPicksCanLoseTheFinalWave() {
        fun playFullStage(stageId: Int, save: PlayerSaveState, seed: Long, casualDraft: Boolean = false): Pair<Boolean, BattleSimulation> {
            val sim = BattleSimulation(seed = seed)
            val stage = StarportCatalog.stageMap.getValue(stageId)
            val bonuses = StarportCatalog.computeBonuses(save)
            sim.start(stage, bonuses, save.skillLevels, coop = false, customSeed = seed, commanderLv = save.commanderLevel)
            val preferredIds = listOf("gun_volley", "gun_burst_plus", "gun_dmg", "gun_split", "gun_explosive", "gun_pierce", "thermo", "cryo", "arc", "crawler")
            var steps = 0
            while (sim.overlay != BattleOverlay.RESULT && steps < 32_000) {
                if (sim.overlay == BattleOverlay.DRAFT) {
                    val bestIdx = if (casualDraft) {
                        // Casual player: picks new skills first, otherwise first non-tricky upgrade card!
                        sim.draftOptions.indexOfFirst { it.isNewLearn }.takeIf { it >= 0 } ?: 0
                    } else {
                        sim.draftOptions.indices.maxByOrNull { idx ->
                            val o = sim.draftOptions[idx]
                            when {
                                o.isNewLearn && sim.activeSkills.size < 4 -> 100
                                o.id in preferredIds -> 80 - preferredIds.indexOf(o.id)
                                o.skillId == "gun" -> 50
                                else -> 30
                            }
                        } ?: 0
                    }
                    sim.pickDraft(bestIdx)
                } else if (sim.overlay == BattleOverlay.AIRDROP) {
                    sim.claimAirdrop()
                }
                sim.activeSupplyPod?.let { pod ->
                    if (sim.overlay == BattleOverlay.NONE) sim.tryOpenSupplyPodAt(pod.x, pod.z)
                }
                if (sim.mechCharge >= 100f && sim.mechActiveSec <= 0f) {
                    sim.summonMech()
                }
                sim.step(1f / 20f)
                steps++
            }
            val res = sim.lastResult ?: error("Stage $stageId never finished in $steps steps (wave=${sim.wave}, hp=${sim.hp}, enemies=${sim.enemies.size}, elapsed=${sim.elapsedSec})")
            println("SIM_PLAYTEST Stage=$stageId casual=$casualDraft victory=${res.victory} hp=${sim.hp.toInt()}/${sim.maxHp.toInt()} wave=${sim.wave}/${sim.maxWaves} lv=${sim.level} kills=${sim.kills} time=${sim.elapsedSec.toInt()}s")
            return res.victory to sim
        }

        val fresh = StarportCatalog.freshStarterSaveState(1_796_700_000L)
        for (stage in 1..2) {
            val seed = 20261210L + stage
            val (_, casual) = playFullStage(stage, fresh, seed, casualDraft = true)
            // Picking the first card still reaches the last wave. It need not defeat that wave.
            assertEquals("Stage $stage casual draft must reach wave 20", 20, casual.wave)
            val (won, focused) = playFullStage(stage, fresh, seed, casualDraft = false)
            assertTrue("Stage $stage focused draft lost at wave ${focused.wave}", won)
            assertEquals(1000, focused.kills)
        }

        // Stage 15 (Tier 2 mid-game): raw un-upgraded Lv.1 fresh starter MUST fail, proving real progression demand!
        val (v15, s15) = playFullStage(15, fresh, seed = 20261215L, casualDraft = false)
        assertFalse("Un-upgraded Lv.1 fresh rookie must NOT clear Stage 15 (hp=${s15.hp}, wave=${s15.wave})!", v15)
    }

    @Test
    fun allFourteenSkillModelsExistAndAreIndexed() {
        val modelsDir = java.io.File("src/main/assets/models")
        val metaFile = java.io.File(modelsDir, "model-meta.json")
        assertTrue("model-meta.json must exist at ${metaFile.absolutePath}", metaFile.exists())
        val metaText = metaFile.readText()
        val glyphs = com.starport.defense.mr.scene.SkillGlyph.entries
        val requiredSkills = glyphs.map { it.modelId }.toSet()
        assertEquals(14, requiredSkills.size)
        assertEquals(StarportCatalog.skillMap.keys, glyphs.map { it.id }.toSet())
        assertEquals(
            requiredSkills,
            modelsDir.listFiles().orEmpty().filter { it.extension == "glb" && it.name.startsWith("skill_") }
                .map { it.nameWithoutExtension }.toSet()
        )
        requiredSkills.forEach { id ->
            val glb = java.io.File(modelsDir, "$id.glb")
            assertTrue("Missing 3D skill GLB asset: ${glb.absolutePath}", glb.exists())
            assertTrue("Skill GLB $id must be non-empty (>50KB) & lightweight (<450KB), got ${glb.length()}B", glb.length() in 50_000L..450_000L)
            assertTrue("Skill GLB $id must be indexed in model-meta.json", metaText.contains("\"$id\""))
        }
    }

    @Test
    fun gunExplosionHalfRadiusThermoBurstMultiTargetAndSixSecondIdleAutoReload() {
        val stage1 = StarportCatalog.stageMap.getValue(1)
        val grub = StarportCatalog.enemyMap.getValue("sw_grub")

        // 1. Gun explosive affix radius shrunk -50% (0.28 -> 0.14): hits neighbor at dist=0.11, MISSES neighbor at dist=0.20!
        val simExp = BattleSimulation(seed = 20261211L)
        simExp.start(stage1, CombatBonuses(atkFlat = 200, critRate = 0f), mapOf("gun" to 1), coop = false, customSeed = 20261211L)
        simExp.enemies.clear()
        val mainTgt = BattleSimulation.LiveEnemy(1, grub, 0f, 1.20f, 0f, 50_000f, 50_000f, 0f, 0f, 0)
        val closeNb = BattleSimulation.LiveEnemy(2, grub, 0.11f, 1.20f, 0f, 50_000f, 50_000f, 0f, 0f, 0)
        val farNb = BattleSimulation.LiveEnemy(3, grub, -0.20f, 1.20f, 0f, 50_000f, 50_000f, 0f, 0f, 0)
        simExp.enemies.addAll(listOf(mainTgt, closeNb, farNb))
        simExp.bullets.add(
            BattleSimulation.LiveBullet(
                id = 700, x = 0f, z = 1.18f, y = 0.08f, vx = 0f, vz = 2.95f, vy = 0f,
                damage = 200f, element = ElementType.PHYSICAL, colorHex = 0xFFFF6B35,
                pierceLeft = 1, canSplit = false, explosive = true, sourceSkill = "gun", life = 0.5f,
            )
        )
        simExp.cooldowns["gun"] = 99f
        simExp.step(0.02f)
        assertTrue("Close neighbor (dist=0.11 < 0.14) must take gun explosion splash!", closeNb.hp < 50_000f)
        assertEquals("Far neighbor (dist=0.20 > 0.14) must NOT take gun explosion splash after -50% shrink!", 50_000f, farNb.hp, 0.01f)

        // 2. Thermo multi-shot burst seeks DISTINCT live targets across the battlefield!
        val simThermo = BattleSimulation(seed = 20261211L)
        simThermo.start(
            stage1,
            CombatBonuses(
                atkFlat = 200,
                critRate = 0f,
                initialLearnedSkillsFromCores = listOf("thermo"),
                coreGrantedEntriesBySkill = mapOf("thermo" to listOf(listOf("双发熔爆"))),
            ),
            mapOf("gun" to 1, "thermo" to 22),
            coop = false,
            customSeed = 20261211L,
        )
        simThermo.enemies.clear()
        simThermo.cooldowns["gun"] = 999f
        val leftMob = BattleSimulation.LiveEnemy(11, grub, -0.70f, 1.10f, 0f, 50_000f, 50_000f, 0f, 0f, 0)
        val centerMob = BattleSimulation.LiveEnemy(12, grub, 0.00f, 1.25f, 0f, 50_000f, 50_000f, 0f, 0f, 0)
        val rightMob = BattleSimulation.LiveEnemy(13, grub, 0.70f, 1.40f, 0f, 50_000f, 50_000f, 0f, 0f, 0)
        simThermo.enemies.addAll(listOf(leftMob, centerMob, rightMob))
        simThermo.cooldowns["thermo"] = 0f
        simThermo.step(0.02f)
        val thermoShots = simThermo.bullets.filter { it.sourceSkill == "thermo" }
        assertEquals("Thermo Lv.22 + 双发熔爆 must fire 3 missiles", 3, thermoShots.size)
        assertTrue("One missile must aim straight left (vx < -0.5)", thermoShots.any { it.vx < -0.5f })
        assertTrue("One missile must aim straight center (|vx| < 0.15)", thermoShots.any { kotlin.math.abs(it.vx) < 0.15f })
        assertTrue("One missile must aim straight right (vx > 0.5)", thermoShots.any { it.vx > 0.5f })

        // 3. Rifle auto-reloads partial magazine after EXACT 6.0s with no valid target (and NEVER reloads full 30/30)!
        val simIdle = BattleSimulation(seed = 20261211L)
        simIdle.start(stage1, CombatBonuses(atkFlat = 200, critRate = 0f), mapOf("gun" to 1), coop = false, customSeed = 20261211L)
        simIdle.enemies.clear()
        // Full 30/30 magazine with no targets for 7s -> MUST stay ready, no reload!
        repeat(140) {
            simIdle.enemies.clear()
            simIdle.step(0.05f)
        }
        assertEquals("Full 30/30 magazine must NOT auto-reload when idle", 0f, simIdle.gunReloadLeft, 0.001f)
        assertEquals(30, simIdle.gunAmmo)

        // Fire 1 round -> 29/30 ammo, then remove targets!
        simIdle.enemies.add(BattleSimulation.LiveEnemy(30, grub, 0f, 1.40f, 0f, 50_000f, 50_000f, 0f, 0f, 0))
        simIdle.cooldowns["gun"] = 0f
        simIdle.step(0.02f)
        assertEquals(29, simIdle.gunAmmo)
        // Step 5.5s with no targets -> MUST NOT reload yet!
        repeat(110) {
            simIdle.enemies.clear()
            simIdle.step(0.05f)
        }
        assertEquals("Must NOT auto-reload before 6.0s idle (at 5.5s)", 0f, simIdle.gunReloadLeft, 0.001f)
        assertEquals(29, simIdle.gunAmmo)
        // Step another 0.6s (total 6.1s idle) -> MUST trigger tactical reload (3.0s)!
        repeat(12) {
            simIdle.enemies.clear()
            simIdle.step(0.05f)
        }
        assertTrue("Must auto-reload after 6.0s with no targets (gunReloadLeft=${simIdle.gunReloadLeft})", simIdle.gunReloadLeft > 2.5f)
        // Finish 3.0s reload -> ammo returns to full 30/30!
        repeat(65) {
            simIdle.enemies.clear()
            simIdle.step(0.05f)
        }
        assertEquals("Reload must complete and refill magazine to 30/30", 0f, simIdle.gunReloadLeft, 0.001f)
        assertEquals(30, simIdle.gunAmmo)
    }

    @Test
    fun oneTapClaimsTasksCodexAndChapterChestsButRetainsNamedMilestones() {
        val base = StarportCatalog.freshStarterSaveState(1_796_700_000L).copy(
            battlesPlayed = 2,
            chestsOpened = 1,
            totalKills = 200,
            encounteredEnemyIds = setOf("sw_grub", "n05"),
            stageStars = (1..20).associateWith { 3 }, // Chapters 1..4 full 15★ -> 12 chapter chests + S10/S20 milestones!
        )
        // 1. Individual category counts are accurately computed
        assertTrue("Must have >= 5 ready tasks", StarportCatalog.claimableTasks(base).size >= 5)
        assertTrue(StarportCatalog.claimableCodexIds(StarportCatalog.freshStarterSaveState()).isEmpty())
        assertEquals(base.encounteredEnemyIds, StarportCatalog.claimableCodexIds(base).toSet())
        assertEquals("4 full 15★ chapters must yield 12 chapter chests", 12, StarportCatalog.claimableChapterChests(base).size)
        assertEquals("Cleared up to S20 must yield 2 milestone chests (S10, S20)", listOf(10, 20), StarportCatalog.claimableMilestoneStages(base))
        val expectedTotal = StarportCatalog.totalClaimableRewardCount(base)
        assertEquals(StarportCatalog.claimableTasks(base).size + 2 + 12, expectedTotal)

        // 2. The global button must not spend either ten-stage chest.
        val res = StarportCatalog.claimAllAvailableRewards(base, rng = kotlin.random.Random(20261211))
        assertEquals(expectedTotal, res.claimedCount)
        assertEquals(2, res.codexCount)
        assertEquals(12, res.chapterChestCount)
        assertEquals(0, res.milestoneCount)
        assertEquals(12, res.gemsGained.size)
        assertEquals(0, res.shardsGained)
        assertNull(res.shardsCosmeticId)
        assertEquals(base.cosmeticShards, res.updatedSave.cosmeticShards)
        assertEquals(listOf(10, 20), StarportCatalog.claimableMilestoneStages(res.updatedSave))
        assertEquals(base.gold + res.goldGain, res.updatedSave.gold)
        assertEquals(base.diamonds + res.diamondGain, res.updatedSave.diamonds)
        assertEquals(base.brilliantKeys + res.brilliantKeysGain, res.updatedSave.brilliantKeys)
        assertEquals(base.potions + res.potionsGain, res.updatedSave.potions)
        assertEquals(base.gemBag.size + 12, res.updatedSave.gemBag.size)
        assertEquals("The global badge excludes untouched named chests", 0, StarportCatalog.totalClaimableRewardCount(res.updatedSave))

        // 3. Strictly idempotent: calling Claim All again awards 0 and leaves save untouched!
        val second = StarportCatalog.claimAllAvailableRewards(res.updatedSave, rng = kotlin.random.Random(20261211))
        assertEquals(0, second.claimedCount)
        assertEquals(res.updatedSave, second.updatedSave)
        val named = StarportCatalog.claimAllMilestoneChests(second.updatedSave, "gun_koi")
        assertEquals(2, named.milestoneCount)
        assertEquals(20, named.updatedSave.cosmeticShards["gun_koi"])
        assertEquals(second.updatedSave.diamonds + 360, named.updatedSave.diamonds)
        assertEquals(second.updatedSave.potions + 4, named.updatedSave.potions)
        assertEquals(second.updatedSave.brilliantKeys + 2, named.updatedSave.brilliantKeys)
    }

    @Test
    fun allBgmAndSfxRawResourcesExistAndCombatEmitsAudioVfxEvents() {
        val rawDir = java.io.File("src/main/res/raw")
        val requiredBgms = listOf("bgm_lobby.ogg", "bgm_battle.ogg", "bgm_boss.ogg")
        requiredBgms.forEach { f ->
            val file = java.io.File(rawDir, f)
            assertTrue("Missing BGM asset: ${file.absolutePath}", file.exists())
            assertTrue("BGM $f must be valid OGG (>100KB), got ${file.length()}B", file.length() > 100_000L)
        }
        val requiredSfx = listOf(
            "sfx_rifle.wav", "sfx_reload.wav", "sfx_hit.wav", "sfx_crit.wav", "sfx_explosion.wav",
            "sfx_ice.wav", "sfx_lightning.wav", "sfx_laser.wav", "sfx_wind.wav", "sfx_crawler.wav",
            "sfx_enemy_death.wav", "sfx_wall_hit.wav", "sfx_level_up.wav", "sfx_boss_warn.wav",
            "sfx_mech_drop.wav", "sfx_victory.wav", "sfx_defeat.wav", "sfx_ui_click.wav",
            "sfx_upgrade.wav", "sfx_gacha_legend.wav",
        )
        requiredSfx.forEach { f ->
            val file = java.io.File(rawDir, f)
            assertTrue("Missing SFX asset: ${file.absolutePath}", file.exists())
            assertTrue("SFX $f must be valid non-empty WAV (>2KB), got ${file.length()}B", file.length() > 2_000L)
        }

        // Verify combat emits dedicated RELOAD, LASER, WIND, CRAWLER_DEPLOY audio VFX events
        val stage1 = StarportCatalog.stageMap.getValue(1)
        val sim = BattleSimulation(seed = 20261211L)
        sim.start(
            stage1,
            CombatBonuses(atkFlat = 200, critRate = 0f),
            mapOf("gun" to 1, "orbital_laser" to 1, "vibro_blade" to 1, "crawler" to 1),
            coop = false,
            customSeed = 20261211L,
        )
        sim.enemies.clear()
        sim.enemies.add(BattleSimulation.LiveEnemy(1, StarportCatalog.enemyMap.getValue("sw_grub"), 0f, 1.1f, 0f, 50_000f, 50_000f, 0f, 0f, 0))
        sim.activeSkills.addAll(listOf("orbital_laser", "vibro_blade", "crawler"))
        sim.activeSkills.forEach { sim.cooldowns[it] = 0f }
        sim.cooldowns["gun"] = 0f
        sim.pendingVfx.clear()
        sim.step(0.02f)
        val kinds = sim.pendingVfx.map { it.kind }.toSet()
        assertTrue("Expected MUZZLE audio event", BattleSimulation.VfxKind.MUZZLE in kinds)
        assertTrue("Expected LASER audio event", BattleSimulation.VfxKind.LASER in kinds)
        assertTrue("Expected WIND audio event", BattleSimulation.VfxKind.WIND in kinds)
        assertTrue("Expected CRAWLER_DEPLOY audio event", BattleSimulation.VfxKind.CRAWLER_DEPLOY in kinds)

        // Verify idle 6s auto-reload emits RELOAD audio event!
        sim.pendingVfx.clear()
        repeat(126) {
            sim.enemies.clear()
            sim.step(0.05f)
        }
        assertTrue("Expected RELOAD audio event on 6s idle auto-reload", sim.pendingVfx.any { it.kind == BattleSimulation.VfxKind.RELOAD })
    }

    @Test
    fun all242GemsAlignedWithFinalUnifiedAndAll20NewlyWiredGemsProduceLiveBonuses() {
        // 1. Exact kill_heal_wall r3..r7 = 1/2/3/4/5 from final_unified.json
        val kh = StarportCatalog.affixByKey.getValue("kill_heal_wall")
        for (r in 3..7) {
            assertEquals("kill_heal_wall r$r must be ${(r - 2).toFloat()}", (r - 2).toFloat(), kh.valuesByRarity.getValue(r), 0.001f)
        }
        // 2. Exact teleport (2%/3%/4%) & instakill (1%/2%/3%) from final_unified.json
        val tp = StarportCatalog.affixByKey.getValue("teleport")
        assertEquals(0.02f, tp.valuesByRarity.getValue(5), 0.0001f)
        assertEquals(0.03f, tp.valuesByRarity.getValue(6), 0.0001f)
        assertEquals(0.04f, tp.valuesByRarity.getValue(7), 0.0001f)
        val ik = StarportCatalog.affixByKey.getValue("instakill")
        assertEquals(0.01f, ik.valuesByRarity.getValue(5), 0.0001f)
        assertEquals(0.02f, ik.valuesByRarity.getValue(6), 0.0001f)
        assertEquals(0.03f, ik.valuesByRarity.getValue(7), 0.0001f)

        // 3. 4-slot 暴百 (pct_crit on HELMET/ARMGUARD/GLOVES/PANTS) stacks % across slots & honors 4.5x (r6) vs 5.0x (r7) ATK cap!
        val fresh = StarportCatalog.freshStarterSaveState(1_796_700_000L)
        val r6CritMap = mapOf(
            EquipSlot.ARMGUARD to listOf(StarportCatalog.createGemFromTemplate(StarportCatalog.affixByKey.getValue("pct_crit_ag"), 6, "c1")),
            EquipSlot.GLOVES to listOf(StarportCatalog.createGemFromTemplate(StarportCatalog.affixByKey.getValue("pct_crit_g"), 6, "c2")),
            EquipSlot.PANTS to listOf(StarportCatalog.createGemFromTemplate(StarportCatalog.affixByKey.getValue("pct_crit_p"), 6, "c3")),
        )
        val bonR6 = StarportCatalog.computeBonuses(fresh.copy(gemPresets = listOf(r6CritMap)))
        assertEquals("3× r6 暴百 must stack to 18%", 0.18f, bonR6.pctHpCrit, 0.001f)
        assertEquals("r6 暴百 ATK cap must be exact 4.5x (450%)", 4.5f, bonR6.pctHpCritAtkCapMul, 0.001f)

        val r7CritMap = r6CritMap + mapOf(
            EquipSlot.HELMET to listOf(StarportCatalog.createGemFromTemplate(StarportCatalog.affixByKey.getValue("pct_crit"), 7, "c0")),
        )
        val bonR7 = StarportCatalog.computeBonuses(fresh.copy(gemPresets = listOf(r7CritMap)))
        assertEquals("r7 + 3×r6 暴百 must stack to 26%", 0.26f, bonR7.pctHpCrit, 0.001f)
        assertEquals("Any r7 暴百 raises ATK cap to exact 5.0x (500%)", 5.0f, bonR7.pctHpCritAtkCapMul, 0.001f)

        // 4. All 20 newly wired gems from final_unified.json produce non-zero live CombatBonuses!
        val newlyWiredKeys = listOf(
            "barrage_crit_h", "orb_kill_field_h", "thermo_bounce_h",
            "beam_stun_a", "loss_20_crawler_a", "crawler_slow_a", "ice_frostbite_gem", "orb_ignite_a",
            "drone_wall_ag", "beam_ice_ref_ag", "laser_ice_ref_ag", "cryo_freeze_ag", "thermo_rebound_ag",
            "arc_spawn_orb_g", "arc_para_g", "wind_spawn_blade_g",
            "blade_ice_shard_p", "cryo_end_boom_p", "thermo_spark_p", "blade_grievous_p",
        )
        val bySlot = EquipSlot.entries.associateWith { mutableListOf<GemItem>() }
        newlyWiredKeys.forEachIndexed { i, k ->
            val t = StarportCatalog.affixByKey.getValue(k)
            bySlot.getValue(t.slot).add(StarportCatalog.createGemFromTemplate(t, t.maxRarity, "nw_$i"))
        }
        val bon = StarportCatalog.computeBonuses(fresh.copy(gemPresets = listOf(bySlot)))
        assertTrue(bon.barrageDropCritBonus > 0f)
        assertTrue(bon.orbKillFieldSec > 0f)
        assertTrue(bon.thermoWallBounces > 0)
        assertTrue(bon.beamStunChance > 0f)
        assertTrue(bon.defLoss20CrawlerCount >= 4)
        assertTrue(bon.crawlerExtraSlowSec > 0f)
        assertTrue(bon.iceGemFrostbiteStacks == 6 && bon.iceGemFrostbiteDmgMul >= 4.9f)
        assertTrue(bon.orbIgniteSec > 0f)
        assertTrue(bon.droneWallBounceDmgPct > 0f)
        assertTrue(bon.beamIceRefractChance > 0f)
        assertTrue(bon.laserIceRefractChance >= 0.99f)
        assertTrue(bon.cryoExtraFreezeSec > 0f)
        assertTrue(bon.thermoReboundEnabled)
        assertTrue(bon.arcSpawnOrbJumps >= 8)
        assertTrue(bon.arcExtraParaSec > 0f)
        assertTrue(bon.windSpawnBladeChance > 0f)
        assertTrue(bon.bladeIceShardPct > 0f)
        assertTrue(bon.cryoEndBoomChance >= 0.99f)
        assertTrue(bon.thermoKillSparkChance >= 0.99f)
        assertTrue(bon.bladeGrievousPct > 0f)
    }

    /** Shared progression, draft policy and 50 ms time step used by both campaign audits. */
    internal object CampaignFixture {
        fun buildSaveForStage(stageId: Int, withTpAndIk: Boolean, overrideIkRarity: Int? = null): PlayerSaveState {
            val base = StarportCatalog.freshStarterSaveState(1_796_700_000L)
            if (stageId == 1) return base
            val prog = ((stageId - 1).toFloat() / 99f).coerceIn(0f, 1f)
            val cmdLv = stageId.coerceIn(1, 100)
            val gearLv = (prog * 90f).toInt().coerceIn(1, 95)
            val skillLv = (1 + prog * 30f).toInt().coerceIn(1, 31)
            val wallLv = (prog * 96f).toInt().coerceIn(1, 108)

            val equips = EquipSlot.entries.mapIndexed { idx, slot ->
                val slotOffset = idx * 2
                val gRar = when {
                    stageId >= 90 + slotOffset -> 7
                    stageId >= 70 + slotOffset -> 6
                    stageId >= 46 + slotOffset -> 5
                    stageId >= 24 + slotOffset -> 4
                    stageId >= 12 + slotOffset -> 3
                    stageId >= 5 + idx -> 2
                    stageId >= 2 + idx / 2 -> 1
                    else -> 0
                }
                val gLv = if (gRar == 0) 0 else gearLv
                slot to EquipSlotState(slot, gLv, gRar)
            }.toMap()

            val gemsPerSlot = when {
                stageId >= 22 -> 5
                stageId >= 16 -> 4
                stageId >= 11 -> 3
                stageId >= 7 -> 2
                stageId >= 3 -> 1
                else -> 0
            }
            val skills = StarportCatalog.skills.associate { it.id to if (cmdLv >= it.unlockLevel) skillLv else 0 }
            val stageSpec = StarportCatalog.stageMap.getValue(stageId)
            val needsAntiHeal = StageMutator.RAPID_REGEN in stageSpec.mutators ||
                StageMutator.VAMPIRIC in stageSpec.mutators ||
                "ae_medic" in stageSpec.minions

            val presetMap = EquipSlot.entries.mapIndexed { slotIdx, slot ->
                val slotGemRar = when {
                    stageId >= 90 + slotIdx * 2 -> 7
                    stageId >= 68 + slotIdx * 2 -> 6
                    stageId >= 45 + slotIdx * 2 -> 5
                    stageId >= 22 + slotIdx * 2 -> 4
                    stageId >= 8 + slotIdx -> 3
                    else -> 2
                }
                val keys = when (slot) {
                    EquipSlot.HELMET -> listOf("pierce", "cd", "crit_rate", "wall_imm_h", "pct_crit")
                    EquipSlot.ARMOR -> listOf("volley", "cd_a", "crit_rate_a", "wall_imm_a", "elec_burn_pct")
                    EquipSlot.ARMGUARD -> listOf("gun_dmg", "ignore_dr", "wall_imm", "deep_freeze", "pct_crit_ag")
                    EquipSlot.GLOVES -> listOf("pierce_g", "crit_dmg_g", "out_dmg_g", "thermo_pct", "pct_crit_g")
                    EquipSlot.PANTS -> if (withTpAndIk && (stageId >= 55 || overrideIkRarity != null)) {
                        listOf("inf_fire", "instakill", "wind_pct", "crit_dmg_p", "pct_crit_p")
                    } else {
                        listOf("inf_fire", "out_dmg_p", "wind_pct", "crit_dmg_p", "pct_crit_p")
                    }
                    EquipSlot.BOOTS -> {
                        val util = if (needsAntiHeal) listOf("gun_grievous", "cc_ext") else listOf("cd_b", "cc_ext")
                        if (withTpAndIk && stageId >= 55) {
                            listOf("teleport", "wall_imm_b") + util + listOf("crit_rate_b")
                        } else {
                            listOf("wall_imm_b") + util + listOf("crit_rate_b", "gun_coeff_b")
                        }
                    }
                }.take(gemsPerSlot)

                slot to keys.mapNotNull { k ->
                    val t = StarportCatalog.affixByKey[k] ?: return@mapNotNull null
                    val effRar = when {
                        k == "instakill" && overrideIkRarity != null -> overrideIkRarity
                        k == "instakill" || k == "teleport" -> when {
                            stageId >= 96 -> 7
                            stageId >= 70 -> 6
                            stageId >= 55 -> 5
                            else -> slotGemRar
                        }
                        k == "elec_burn_pct" && stageId >= 85 -> 7
                        k == "thermo_pct" && stageId >= 96 -> 7
                        else -> slotGemRar
                    }
                    if (effRar < t.minRarity) return@mapNotNull null
                    StarportCatalog.createGemFromTemplate(t, effRar.coerceIn(t.minRarity, t.maxRarity), "a_${stageId}_${slot.id}_$k")
                }
            }.toMap()

            val unlockCount = when {
                stageId >= 95 -> 26
                stageId >= 80 -> 18 + (stageId - 80) / 3
                stageId >= 60 -> 12 + (stageId - 60) / 4
                stageId >= 40 -> 8 + (stageId - 40) / 5
                stageId >= 20 -> 4 + (stageId - 20) / 5
                stageId >= 10 -> 2
                stageId >= 5 -> 1
                else -> 0
            }.coerceIn(0, 28)
            val skinStarTarget = (1 + (prog * 4f).toInt()).coerceIn(1, 5)
            val cosStars = base.cosmeticStars.toMutableMap()
            StarportCatalog.activeCosmetics.take(unlockCount).forEach { c ->
                cosStars[c.id] = skinStarTarget
            }
            val coreGroups = when {
                stageId >= 60 -> listOf(
                    SkillCosmeticSlotGroup("cryo", listOf("core_cryo", "core_cryo_g4")),
                    SkillCosmeticSlotGroup("thermo", listOf("core_thermo", "core_thermo_g3")),
                    SkillCosmeticSlotGroup("arc", listOf("core_arc", "core_arc_g4")),
                )
                stageId >= 35 -> listOf(
                    SkillCosmeticSlotGroup("cryo", listOf("core_cryo")),
                    SkillCosmeticSlotGroup("thermo", listOf("core_thermo")),
                )
                stageId >= 20 -> listOf(
                    SkillCosmeticSlotGroup("thermo", listOf("core_thermo")),
                )
                else -> emptyList()
            }
            val prismCores = when {
                stageId >= 92 -> listOf("core_prism_solar", "core_prism_frost", "core_prism_thunder")
                stageId >= 80 -> listOf("core_prism_solar", "core_prism_frost")
                stageId >= 70 -> listOf("core_prism_solar")
                else -> emptyList()
            }
            // This fixture assigns the equipped cores explicitly. Include their ownership too:
            // the old implicit one-star fallback for a missing unlock no longer exists.
            (coreGroups.flatMap { it.regularIds } + prismCores).forEach { id ->
                cosStars.putIfAbsent(id, 1)
            }
            return base.copy(
                commanderLevel = cmdLv,
                equipSlots = equips,
                skillLevels = skills,
                wallLevel = wallLv,
                wallMechLevels = mapOf("shield" to (wallLv / 10).coerceAtMost(10), "repair" to (wallLv / 10).coerceAtMost(10), "thorns" to (wallLv / 12).coerceAtMost(10), "repulsor" to (wallLv / 12).coerceAtMost(10)),
                gemPresets = listOf(presetMap),
                cosmeticStars = cosStars,
                coreSkinId = if (coreGroups.isNotEmpty()) coreGroups.first().regularIds.last() else "core_thermo",
                equippedCoreGroups = coreGroups,
                equippedPrismaticCoreIds = prismCores,
                gunResearchLevel = (1 + prog * 149f).toInt().coerceIn(1, 150),
            )
        }

        fun runHeadlessStage(
            stageId: Int, save: PlayerSaveState, seed: Long = 20261211L, stepLimit: Int = 24_000,
            health: CampaignHp = CampaignHp.forStage(stageId),
        ): BattleSimulation = runHeadlessStage(stageId, save, seed, stepLimit, health) {}

        /** Keep the five-argument JVM entry above intact for existing replay tools. */
        fun runHeadlessStage(
            stageId: Int, save: PlayerSaveState, seed: Long, stepLimit: Int, health: CampaignHp,
            initialize: (BattleSimulation) -> Unit,
        ): BattleSimulation {
            val st = StarportCatalog.stageMap.getValue(stageId)
            val bon = StarportCatalog.computeBonuses(save)
            val sim = BattleSimulation(seed = seed)
            sim.start(st, bon, save.skillLevels, coop = false, customSeed = seed,
                commanderLv = save.commanderLevel, soloCampaignHp = health)
            initialize(sim)
            var steps = 0
            while (sim.overlay != BattleOverlay.RESULT && steps < stepLimit) {
                when (sim.overlay) {
                    BattleOverlay.DRAFT -> {
                        val preferredSet = setOf("gun", "thermo", "cryo", "arc", "orbital_laser", "vibro_blade", "singularity")
                        val pref = sim.draftOptions.indexOfFirst { it.isNewLearn && sim.activeSkills.size < 4 && it.skillId in preferredSet }
                            .takeIf { it >= 0 }
                            ?: sim.draftOptions.indexOfFirst { it.isNewLearn && sim.activeSkills.size < 4 }
                                .takeIf { it >= 0 }
                            ?: sim.draftOptions.indexOfFirst { it.skillId in preferredSet }
                        sim.pickDraft(if (pref >= 0) pref else 0)
                    }
                    BattleOverlay.AIRDROP -> sim.claimAirdrop()
                    else -> {
                        sim.activeSupplyPod?.let { pod -> sim.tryOpenSupplyPodAt(pod.x, pod.z) }
                        sim.step(0.05f)
                    }
                }
                steps++
            }
            return sim
        }

    }

    @Test
    fun stage1To100ProgressionAuditAndFinal20TeleportInstakillSpotlight() {
        // Keep the local entry points used by earlier JVM replay tools.
        fun buildSaveForStage(stageId: Int, withTpAndIk: Boolean, overrideIkRarity: Int? = null) =
            CampaignFixture.buildSaveForStage(stageId, withTpAndIk, overrideIkRarity)
        // Retain the original endgame budgets for the old equipment-only ablation.
        // The campaign sample below still exercises the live curve. Mixing a new HP budget
        // into the isolated TP/IK comparison would change more than one variable at once.
        fun historicalBudget(stageId: Int) = when (stageId) {
            100 -> CampaignHp(1.10f, .97f, .77f)
            else -> CampaignHp.STANDARD
        }

        val pool = java.util.concurrent.Executors.newFixedThreadPool(
            Runtime.getRuntime().availableProcessors().coerceIn(4, 14)
        )
        try {
            data class BatchMetrics(val wins: Int, val runs: Int, val passRate: Double, val avgTp: Double, val avgIk: Double)
            fun runBatch(stageId: Int, save: PlayerSaveState, count: Int, seedBase: Long,
                         budget: CampaignHp = historicalBudget(stageId)): BatchMetrics {
                val futures = (0 until count).map { i ->
                    pool.submit(java.util.concurrent.Callable {
                        val sim = CampaignFixture.runHeadlessStage(stageId, save, seedBase + stageId * 1000L + i * 37L, health = budget)
                        Triple(sim.lastResult?.victory == true, sim.teleportProcs, sim.instakillProcs)
                    })
                }
                val res = futures.map { it.get() }
                val wins = res.count { it.first }
                return BatchMetrics(
                    wins = wins,
                    runs = count,
                    passRate = wins * 100.0 / count,
                    avgTp = res.map { it.second }.average(),
                    avgIk = res.map { it.third }.average(),
                )
            }

            // Historical loadout with tier-one gear, empty skin slots and the original gem set.
            // FinalCampaignAuditTest measures stages 146–150 with the expanded profiles.
            val auditSpecs = listOf(1 to 10, 40 to 50, 60 to 50, 80 to 100, 90 to 100, 100 to 100)
            val passByStage = linkedMapOf<Int, BatchMetrics>()
            for ((stId, seeds) in auditSpecs) {
                val sv = buildSaveForStage(stId, withTpAndIk = true)
                val pwr = StarportCatalog.computePower(sv)
                val bon = StarportCatalog.computeBonuses(sv)
                val effAtk = bon.atkFlat * (1f + bon.atkPct)
                val l2Cap = effAtk.toDouble() * BattleSimulation.L2_PERCENT_ATK_CAP_MUL.toDouble()
                val scale = BattleSimulation.stageScaleFor(stId).toDouble()
                val legacyBossHp = scale * 17_875.0 * BattleSimulation.eliteBossHpBoostForStage(stId).toDouble()
                val bossHp = CampaignHp.forStage(stId).boss.toDouble()
                val bm = runBatch(stId, sv, seeds, 770_000L, CampaignHp.forStage(stId))
                passByStage[stId] = bm
                println("STAGE_SAMPLE S%03d | pwr=%7d atk=%5.0f boss2Pct=%11.0f l2Cap=%10.0f | pass=%5.1f%% (%3d/%3d) avgTp=%4.0f avgIk=%4.0f".format(
                    stId, pwr, effAtk, bossHp * 0.02, l2Cap, bm.passRate, bm.wins, bm.runs, bm.avgTp, bm.avgIk
                ))
                if (stId == 1) {
                    val starterSkinPower = StarportCatalog.powerBreakdown(sv).gunSkins
                    assertEquals("Stage 1 starts with one 1-star gun appearance", 10, starterSkinPower)
                    assertEquals("Stage 1 rookie must have zero power outside the starter appearance", 0, pwr - starterSkinPower)
                    // This fixture does not spend all supplies or summon the mech. A poor hand can lose.
                    // Keep the opening accessible to most runs without requiring a perfect win rate.
                    assertTrue("Stage 1 rookie wins ${bm.wins}/$seeds", bm.wins >= seeds - 1)
                }
                if (stId >= 90) {
                    assertTrue(
                        "Legacy S$stId 2% Boss HP (${legacyBossHp * 0.02}) must exceed L2 150,000x ATK cap ($l2Cap)!",
                        legacyBossHp * 0.02 > l2Cap * 1.4
                    )
                }
            }
            // The new rosters include intentional difficulty spikes and different
            // counters. Check the common growth curve independently of the rosters.
            for (level in 2..150) {
                assertTrue("HP curve at S$level", BattleSimulation.stageScaleFor(level) > BattleSimulation.stageScaleFor(level-1))
                for (tier in EnemyTier.entries) {
                    val current = BattleSimulation.computeEnemyAttackDamage(tier, "sw_grub", false, level)
                    val previous = BattleSimulation.computeEnemyAttackDamage(tier, "sw_grub", false, level-1)
                    assertTrue("Attack curve for $tier at S$level", current > previous)
                }
            }
            for (st in listOf(40, 60, 80, 90, 100)) {
                assertTrue("Stage $st must be beatable", passByStage.getValue(st).wins > 0)
            }

            // These are now mid-campaign samples. Compare identical seeds with two
            // empty slots, keeping percentage gems and all other affixes fixed.
            for (stId in listOf(80, 90, 100)) {
                val withM = runBatch(stId, buildSaveForStage(stId, true), passByStage.getValue(stId).runs, 770_000L)
                assertTrue("S$stId WITH_TP_IK must trigger teleport >= 30 times, got ${withM.avgTp}", withM.avgTp >= 30.0)
                assertTrue("S$stId WITH_TP_IK must trigger instakill >= 20 times, got ${withM.avgIk}", withM.avgIk >= 20.0)
                val equipped = buildSaveForStage(stId, withTpAndIk = true)
                val stripped = equipped.copy(gemPresets = equipped.gemPresets.map { preset ->
                    preset.mapValues { (_, gems) ->
                        gems.filterNot { it.affixKey == "instakill" || it.affixKey == "teleport" }
                    }
                })
                val noBonuses = StarportCatalog.computeBonuses(stripped)
                val equippedBonuses = StarportCatalog.computeBonuses(equipped)
                assertEquals(equippedBonuses.panelAttack(), noBonuses.panelAttack(), .001f)
                assertEquals(0f, noBonuses.teleportChance, 0f)
                assertEquals(0f, noBonuses.instantKillChance, 0f)
                val noM = runBatch(stId, stripped, withM.runs, 770_000L)
                println("HISTORICAL_AB S%03d | WITH_TP_IK=%.1f%% (tp=%.0f ik=%.0f) vs NO_TP_IK=%.1f%% (%d/%d)".format(
                    stId, withM.passRate, withM.avgTp, withM.avgIk, noM.passRate, noM.wins, noM.runs
                ))
                assertEquals("S$stId teleport proc without gem", 0.0, noM.avgTp, 0.0)
                assertEquals("S$stId instakill proc without gem", 0.0, noM.avgIk, 0.0)
                // Without a population ceiling, area skills can win some seeds on their own.
                // Compare matched runs instead of requiring every unequipped run to fail.
                assertTrue("S$stId teleport and execution must improve the same loadout", withM.wins > noM.wins)
                if (stId == 100) {
                    // In this fixture only the last loadout reaches the R7 thermal burn.
                    // Compare identical rolls without that one extra effect. A maximum-HP
                    // burn is now a viable way to finish a target at low remaining HP.
                    assertEquals(.02f, noBonuses.pctHpThermo, .00001f)
                    val noThermo = stripped.copy(gemPresets = stripped.gemPresets.map { preset ->
                        preset.mapValues { (_, gems) -> gems.filterNot { it.affixKey == "thermo_pct" } }
                    })
                    val check = StarportCatalog.computeBonuses(noThermo)
                    assertEquals(noBonuses.panelAttack(), check.panelAttack(), .001f)
                    assertEquals(0f, check.pctHpThermo, 0f)
                    val control = runBatch(stId, noThermo, noM.runs, 770_000L)
                    println("THERMO_AB S100 WITHOUT_TP_IK with=${noM.wins}/${noM.runs} without=${control.wins}/${control.runs}")
                    assertEquals("S100 without teleport, execution or thermal percentage", 0, control.wins)
                    assertTrue("S100 R7 thermal burn must have an effect", noM.wins > control.wins)
                }
            }

            // 3. Anti-Steamroll & Tiered Instakill Cap Proof:
            for ((srcStage, targetStage) in listOf(45 to 95, 60 to 100)) {
                val underpoweredBase = buildSaveForStage(srcStage, withTpAndIk = true)
                val upPreset = underpoweredBase.gemPresets.first().toMutableMap()
                val supremeIk = StarportCatalog.createGemFromTemplate(StarportCatalog.affixByKey.getValue("instakill"), 7, "up_ik7_$srcStage")
                val supremeTp = StarportCatalog.createGemFromTemplate(StarportCatalog.affixByKey.getValue("teleport"), 7, "up_tp7_$srcStage")
                upPreset[EquipSlot.PANTS] = listOf(supremeIk) + upPreset[EquipSlot.PANTS].orEmpty().filter { it.affixKey != "instakill" }.take(4)
                upPreset[EquipSlot.BOOTS] = listOf(supremeTp) + upPreset[EquipSlot.BOOTS].orEmpty().filter { it.affixKey != "teleport" }.take(4)
                val underpoweredSave = underpoweredBase.copy(gemPresets = listOf(upPreset))
                val res = runBatch(targetStage, underpoweredSave, 5, 5_000_000L + srcStage * 100L)
                println("ANTI_STEAMROLL S%03d(src=S%02d) | wins=%d/%d".format(targetStage, srcStage, res.wins, res.runs))
                assertEquals(
                    "Underpowered S$srcStage build with Supreme Instakill+Teleport MUST NOT steamroll S$targetStage!",
                    0, res.wins
                )
            }
            // Isolate the execution tiers. With maximum-HP burn active both builds can win
            // every run, so that result cannot distinguish an incorrect cap from a correct one.
            fun tierFixture(quality: Int): PlayerSaveState {
                val full = buildSaveForStage(100, withTpAndIk = true, overrideIkRarity = quality)
                return full.copy(gemPresets = full.gemPresets.map { preset ->
                    preset.mapValues { (_, gems) -> gems.filterNot { it.affixKey == "thermo_pct" } }
                })
            }
            val yellow = tierFixture(5)
            val supreme = tierFixture(7)
            val yBon = StarportCatalog.computeBonuses(yellow)
            val sBon = StarportCatalog.computeBonuses(supreme)
            assertEquals(0f, yBon.pctHpThermo, 0f)
            assertEquals(0f, sBon.pctHpThermo, 0f)
            assertEquals(sBon.panelAttack(), yBon.panelAttack(), .001f)
            assertEquals(2_500f, yBon.instantKillAtkCapMul, 0f)
            assertEquals(10_000f, sBon.instantKillAtkCapMul, 0f)
            val yellowRuns = runBatch(100, yellow, 20, 3_550_000L)
            val supremeRuns = runBatch(100, supreme, 20, 3_550_000L)
            println("TIER_CAP_CHECK S100 NO_THERMO Yellow=${yellowRuns.wins}/20 Supreme=${supremeRuns.wins}/20")
            assertTrue(
                "S100 Yellow 2,500x Instakill must underperform Supreme 10,000x on matched seeds",
                yellowRuns.wins < supremeRuns.wins
            )
        } finally {
            pool.shutdown()
        }
    }

    @Test
    fun eachWallHasItsOwnModelPortraitAndMetaBounds() {
        val assets = java.io.File("src/main/assets")
        val metaText = java.io.File(assets, "models/model-meta.json").readText(Charsets.UTF_8)
        val walls = StarportCatalog.cosmetics.filter { it.category == CosmeticCategory.WALL }
        assertEquals(28, walls.size)
        assertEquals(28, walls.map { it.id }.distinct().size)
        val portraits = mutableSetOf<List<Byte>>()
        for (wall in walls) {
            assertEquals(wall, StarportCatalog.wallSkin(wall.id))
            assertEquals(wall.id, wall.modelId)
            assertEquals("art/skins/${wall.modelId}.png", wall.assetPath)
            val glb = java.io.File(assets, "models/${wall.modelId}.glb")
            val png = java.io.File(assets, wall.assetPath)
            assertTrue("Missing 3D wall GLB: ${glb.path}", glb.isFile && glb.length() > 100_000L)
            assertTrue("Missing 2D wall portrait: ${png.path}", png.isFile && png.length() > 10_000L)
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(png.readBytes())
            assertTrue("Duplicate portrait: ${wall.id}", portraits.add(digest.toList()))
            assertTrue("Missing model-meta.json entry for ${wall.modelId}", "\"${wall.modelId}\"" in metaText)
        }
        // Invalid wallSkinId safely falls back to default wall_titan
        assertEquals("wall_titan", StarportCatalog.wallSkin("nonexistent_wall").id)
    }
}
