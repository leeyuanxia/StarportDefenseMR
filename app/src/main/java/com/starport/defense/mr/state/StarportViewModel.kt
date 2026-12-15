package com.starport.defense.mr.state

import android.content.Context
import com.starport.defense.mr.BuildConfig
import com.starport.defense.mr.audio.StarportAudioEngine
import com.starport.defense.mr.data.LocalProfile
import com.starport.defense.mr.data.LocalSaveStore
import com.starport.defense.mr.data.OnlineClient
import com.starport.defense.mr.domain.catalog.CollectionCopies
import com.starport.defense.mr.domain.catalog.CollectionLoot
import com.starport.defense.mr.domain.catalog.CollectionExchange
import com.starport.defense.mr.domain.catalog.TreasureDraw
import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.FreePacks
import com.starport.defense.mr.domain.catalog.WeeklyActivity
import com.starport.defense.mr.domain.catalog.CollectionBoxes
import com.starport.defense.mr.domain.catalog.GemQuery
import com.starport.defense.mr.domain.catalog.GemInventory
import com.starport.defense.mr.domain.catalog.stackKey
import com.starport.defense.mr.domain.catalog.GemSynthesis
import com.starport.defense.mr.domain.catalog.SortieRoute
import com.starport.defense.mr.domain.catalog.SkillFragmentDrops
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.FogMazeRules
import com.starport.defense.mr.domain.engine.GlobalRescue
import com.starport.defense.mr.domain.engine.GearForging
import com.starport.defense.mr.domain.engine.RewardRules
import com.starport.defense.mr.domain.model.*
import com.starport.defense.mr.ui.theme.AppColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * Unidirectional application state holder driving BOTH:
 * - The full 6-tab SpatialUI Command Console (Planar AttachmentPanel)
 * - The real-time 3D ECS Progressive Stage Tabletop Sandtable (`BattleSimulation`)
 * - The real Node.js + TypeScript Online Backend (`OnlineClient`)
 */
class StarportViewModel(context: Context) {

    enum class ModalKind {
        NONE,
        PLAYER_STATS,
        PATROL,
        GEM_FILTER, GEM_DETAIL,
        MERGE_ALL_CONFIRM,
        REFINE_GUARD_CONFIRM,
        REFINE_COMPARE,
        GACHA_RESULT,
        MONSTER_DOSSIER,
        LEAVE_ROOM_CONFIRM,
        SETTINGS,
    }

    // The simulation only knows base drops. Keep a receipt of the actual inventory changes
    // so subsequent HUD snapshots cannot mask first-clear or side-mode rewards.
    data class BattlePayout(
        val diamonds: Int,
        val potions: Int,
        val gems: Int,
        val details: String,
        val skillFragments: Map<String, Int> = emptyMap(),
    )

    data class UiState(
        val appMode: AppMode = AppMode.LOBBY,
        val profile: LocalProfile = LocalProfile.MAIN,
        val activeTab: ConsoleTab = ConsoleTab.SORTIE,
        val sortieMode: SortieMode = SortieMode.CAMPAIGN,
        val rescueDifficulty: Int = 1,
        val armorySub: Int = 0, // 0 = matrix, 1 = levels, 2 = grade, equipment & salvage, 3 = gem inventory
        val arsenalSub: Int = 0, // 0 = 15 skills, 1 = wall tech
        val vanguardSub: CosmeticCategory = CosmeticCategory.COMMANDER,
        val treasureFocusId: String? = null,
        val supplySub: Int = 0, // 0 chests, 1 codex, 2 daily, 3 forge, 4 achievements, 5 free packs, 6 treasure
        val networkSub: Int = 0, // 0 = 2P room, 1 = leaderboards
        val briefOpenInBattle: Boolean = false,
        val gemQuery: GemQuery = GemQuery(),
        val gemFocus: String? = null,
        val inspectingGem: GemItem? = null,
        val selectedGemSlot: EquipSlot = EquipSlot.HELMET,
        val selectedGemCol: Int = 0,
        val selectedGearSlot: EquipSlot = EquipSlot.HELMET,
        val selectedSkillId: String = "gun",
        val skillElemFilter: ElementType? = null,
        val selectedCosmeticId: String = "cmd_dawn",
        val selectedMazeNodeId: String = "n2a",
        val selectedTrialElement: ElementType = ElementType.FIRE,
        val activeBattleMode: SortieMode = SortieMode.CAMPAIGN,
        val practice: Boolean = false,
        val activePractice: Boolean = false,
        val lastSortieHint: String? = null,
        val activeMazeNodeId: String? = null,
        val battlePayout: BattlePayout? = null,
        val codexFactionFilter: Faction? = null,
        val codexQuery: String = "",
        val dossierEnemyId: String = "vd_boss_lord",
        val coopDifficulty: Int = 10,
        val coopRoom: CoopRoomState? = null,
        val roomCodeInput: String = "",
        val roomErrorText: String = "",
        val matchingActive: Boolean = false,
        val activeLeaderboardId: String = "campaign",
        val leaderboardEntries: List<LeaderboardEntry> = emptyList(),
        val leaderboardLive: Boolean = false,
        val onlineConnected: Boolean = false,
        val networkErrorMode: Boolean = false,
        val rttMs: Int = 0,
        val syncLabel: String = if (BuildConfig.OFFLINE_ONLY) "💾 本地双备份" else "▲ 本地存档",
        val modal: ModalKind = ModalKind.NONE,
        val pendingMerge: GemSynthesis.Plan? = null,
        val refineGuardGem: GemItem? = null,
        val pendingRefine: PendingRefine? = null,
        val gachaResults: List<GachaPullResult> = emptyList(),
        val gachaBannerId: String = "gem",
        val gachaModalTitle: String = "星核补给箱开启",
        val gachaAnimNonce: Int = 0,
        val gachaMaxRarity: Int = 0,
        val toastMessage: String? = null,
        val power: Int = 0,
        val save: PlayerSaveState = StarportCatalog.defaultSaveState(),
        val battle: BattleHudSnapshot = BattleHudSnapshot(),
        val recenterNonce: Int = 0,
        val holoPulseNonce: Int = 0,
        val immersionLevel: Int = 0,
    ) {
        val lobbyModalOpen: Boolean get() = appMode == AppMode.LOBBY && modal != ModalKind.NONE
        val battleControlsActive: Boolean
            get() = appMode != AppMode.LOBBY && battle.overlay == BattleOverlay.NONE && !briefOpenInBattle
        val backgroundBlocked: Boolean
            get() = if (appMode == AppMode.LOBBY) lobbyModalOpen else !battleControlsActive

        internal fun withBattleSnapshot(next: BattleHudSnapshot): UiState = copy(
            battle = next,
            // An arriving selection or result has priority over the optional reference panel.
            briefOpenInBattle = briefOpenInBattle && next.overlay == BattleOverlay.NONE,
        )

        // A lobby tap cannot act as a repeat, and a repeat belongs to a single result.
        internal fun canRequestReward(banner: String, shownNonce: Int?): Boolean {
            if (appMode != AppMode.LOBBY) return false
            return if (shownNonce == null) modal == ModalKind.NONE
            else modal == ModalKind.GACHA_RESULT && gachaBannerId == banner && gachaAnimNonce == shownNonce
        }

        internal fun canSwitchTo(target: LocalProfile): Boolean =
            lobbyModalOpen && modal == ModalKind.SETTINGS && target != profile

        internal fun canRepeatRefine(shown: PendingRefine): Boolean =
            lobbyModalOpen && modal == ModalKind.REFINE_COMPARE && pendingRefine === shown

        internal fun canConfirmRefine(shown: GemItem): Boolean =
            lobbyModalOpen && modal == ModalKind.REFINE_GUARD_CONFIRM && refineGuardGem === shown

        internal fun canStartRefine(shown: GemItem, fromInventory: Boolean): Boolean {
            if (appMode != AppMode.LOBBY || modal != ModalKind.NONE || activeTab != ConsoleTab.ARMORY) return false
            return fromInventory && armorySub == 3 && shown.uid.isNotBlank() &&
                !GemInventory.isEquipped(save, shown.uid) && save.gemBag.singleOrNull { it.uid == shown.uid } == shown
        }
    }

    private val appContext = context.applicationContext
    private val profilePrefs = appContext.getSharedPreferences("starport_profile", Context.MODE_PRIVATE)
    private var store = LocalSaveStore(appContext, LocalProfile.MAIN)
    private val client = OnlineClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val simulation = BattleSimulation()
    val audioEngine = StarportAudioEngine(context)

    private val _ui = MutableStateFlow(buildInitialUi())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var toastClearCounter = 0

    init {
        simulation.onBattleFinished = { summary -> handleBattleFinished(summary) }
        simulation.onFeedbackEvent = { msg -> showToast(msg) }
        val initSave = _ui.value.save
        audioEngine.syncConfig(initSave.bgmEnabled, initSave.sfxEnabled, initSave.bgmVolume, initSave.sfxVolume)
        audioEngine.setBgmTrack(StarportAudioEngine.BgmTrack.LOBBY)
        if (!BuildConfig.OFFLINE_ONLY) {
            refreshCloudStatus()
            loadLeaderboard("campaign")
        }
    }

    private fun applyStaminaRegen(save: PlayerSaveState): PlayerSaveState {
        val nowSec = System.currentTimeMillis() / 1000L
        if (save.lastStaminaEpochSec <= 0L) {
            return save.copy(lastStaminaEpochSec = nowSec)
        }
        if (save.stamina >= save.maxStamina) {
            return if (nowSec - save.lastStaminaEpochSec > 60L) save.copy(lastStaminaEpochSec = nowSec) else save
        }
        val elapsed = (nowSec - save.lastStaminaEpochSec).coerceAtLeast(0L)
        val ticks = (elapsed / 360L).toInt() // +1 stamina every 6 minutes
        if (ticks <= 0) return save
        val newStamina = (save.stamina + ticks).coerceAtMost(save.maxStamina)
        val newEpoch = if (newStamina >= save.maxStamina) nowSec else save.lastStaminaEpochSec + ticks * 360L
        return save.copy(stamina = newStamina, lastStaminaEpochSec = newEpoch)
    }

    private fun buildInitialUi(source: LocalSaveStore = store, save: PlayerSaveState = source.load()): UiState {
        val raw = DailyForge.refresh(applyStaminaRegen(save))
        val safeStageId = if (StarportCatalog.isStageUnlocked(raw, raw.selectedStageId)) {
            raw.selectedStageId.coerceIn(1, StarportCatalog.stages.size)
        } else {
            StarportCatalog.highestUnlockedStageId(raw)
        }
        val loaded = if (safeStageId != raw.selectedStageId) raw.copy(selectedStageId = safeStageId) else raw
        source.save(loaded)
        return UiState(
            profile = source.profile,
            save = loaded,
            power = StarportCatalog.computePower(loaded),
            selectedCosmeticId = loaded.commanderSkinId,
        )
    }

    fun dispose() {
        audioEngine.release()
        scope.cancel()
    }

    private fun updateSave(transform: (PlayerSaveState) -> PlayerSaveState) {
        val cur = _ui.value
        val regened = DailyForge.refresh(applyStaminaRegen(cur.save))
        val transformed = DailyForge.refresh(transform(regened))
        val next = transformed.copy(
            mergeableBagGems = transformed.gemBag.size,
            saveVersion = cur.save.saveVersion + 1,
        )
        store.save(next)
        _ui.value = cur.copy(save = next, power = StarportCatalog.computePower(next))
        syncSaveInBackground(next)
    }

    /** Defense-in-depth guard: blocks all lobby-only progression, gacha, stage select, and reward actions mid-battle. */
    private fun isLockedDuringBattle(): Boolean {
        if (_ui.value.appMode != AppMode.LOBBY) {
            showToast("⚔ 战斗进行中，请返回指挥台后再执行养成/选关/抽卡操作")
            return true
        }
        return false
    }

    fun buyStamina() {
        if (isLockedDuringBattle()) return
        val s = applyStaminaRegen(_ui.value.save)
        if (s.staminaBuyLeft <= 0) {
            showToast("今日星钻补体力次数已用完（每日 2 次）")
            return
        }
        if (s.diamonds < 50) {
            showToast("星钻不足（需 50 💎 兑换 +30 体力）")
            return
        }
        updateSave {
            it.copy(
                diamonds = it.diamonds - 50,
                stamina = (it.stamina + 30).coerceAtMost(it.maxStamina + 30),
                staminaBuyLeft = it.staminaBuyLeft - 1,
            )
        }
        showToast("⚡ 已兑换体力 +30（剩余次数 ${_ui.value.save.staminaBuyLeft}）")
    }

    private fun syncSaveInBackground(save: PlayerSaveState) {
        if (BuildConfig.OFFLINE_ONLY) return
        if (!_ui.value.onlineConnected || save.authToken.isBlank()) return
        scope.launch {
            val res = client.pushSave(save.serverUrl, save.authToken, store.toJson(save), save.saveVersion)
            _ui.value = _ui.value.copy(
                onlineConnected = res.ok,
                rttMs = if (res.rttMs > 0) res.rttMs else _ui.value.rttMs,
                syncLabel = res.message,
            )
        }
    }

    fun refreshCloudStatus() {
        if (BuildConfig.OFFLINE_ONLY) {
            _ui.value = _ui.value.copy(onlineConnected = false, networkErrorMode = false, syncLabel = "💾 本地双备份")
            return
        }
        val s = _ui.value.save
        scope.launch {
            val ping = client.healthCheck(s.serverUrl)
            if (ping.online) {
                val auth = if (s.authToken.isBlank()) client.guestAuth(s.serverUrl, s.nickname, s.userId)
                else OnlineClient.AuthResult(true, s.userId, s.authToken, "ok")
                val updated = if (auth.ok && auth.token != s.authToken) s.copy(userId = auth.userId, authToken = auth.token).also(store::save) else s
                _ui.value = _ui.value.copy(
                    save = updated,
                    onlineConnected = auth.ok,
                    networkErrorMode = false,
                    rttMs = ping.rttMs,
                    syncLabel = if (auth.ok) "✓ 云端已同步" else "▲ 离线缓存",
                )
            } else {
                _ui.value = _ui.value.copy(
                    onlineConnected = false,
                    syncLabel = "▲ 离线缓存",
                )
            }
        }
    }

    fun showToast(msg: String) {
        val token = ++toastClearCounter
        _ui.value = _ui.value.copy(toastMessage = msg)
        scope.launch {
            kotlinx.coroutines.delay(2400)
            if (toastClearCounter == token) {
                _ui.value = _ui.value.copy(toastMessage = null)
            }
        }
    }

    /** Called by 3D ECS BattleSystem / Compose frame observer at ~12–15Hz to refresh HUD without recomposing 3D! */
    fun publishBattleSnapshot() {
        val cur = _ui.value
        if (cur.appMode == AppMode.LOBBY) return
        _ui.value = cur.withBattleSnapshot(simulation.snapshot(cur.rttMs))
    }

    // ── Navigation ──
    fun selectTab(tab: ConsoleTab) {
        if (_ui.value.backgroundBlocked) return
        if (isLockedDuringBattle()) return
        audioEngine.playSfx(StarportAudioEngine.SfxId.UI_CLICK)
        _ui.value = _ui.value.copy(activeTab = tab, treasureFocusId = null, networkErrorMode = false, matchingActive = false)
        if (tab == ConsoleTab.NETWORK && _ui.value.networkSub == 1) loadLeaderboard(_ui.value.activeLeaderboardId)
    }

    fun selectSortieMode(mode: SortieMode) {
        if (isLockedDuringBattle()) return
        val s = _ui.value
        if (mode == SortieMode.ELITE && !GlobalRescue.canChallengeElite(s.save, s.save.selectedStageId)) {
            showToast("请先通关该关普通难度")
            return
        }
        _ui.value = s.copy(sortieMode = mode, practice = s.practice && mode.supportsPractice)
    }

    fun selectRescueDifficulty(difficulty: Int) {
        if (isLockedDuringBattle() || difficulty !in GlobalRescue.difficulties) return
        _ui.value = _ui.value.copy(rescueDifficulty = difficulty)
    }

    fun openRescueCheckpoint(difficulty: Int) {
        if (isLockedDuringBattle() || difficulty !in GlobalRescue.difficulties) return
        val stage = GlobalRescue.checkpoint(difficulty)
        val save = _ui.value.save
        if (!StarportCatalog.isStageUnlocked(save, stage)) {
            showToast("请先通关主线第 ${stage - 1} 关")
            return
        }
        selectStage(stage)
        openSortie(if (GlobalRescue.canChallengeElite(save, stage)) SortieMode.ELITE else SortieMode.CAMPAIGN)
    }

    fun openRescueTask() {
        if (isLockedDuringBattle()) return
        val save = _ui.value.save
        val tier = StarportCatalog.sideModeTier(save)
        val recent = tier downTo (tier - 1).coerceAtLeast(1)
        val unlocked = recent.firstOrNull { GlobalRescue.unlocked(save, it) }
        if (unlocked != null) {
            selectRescueDifficulty(unlocked)
            openSortie(SortieMode.RESCUE)
        } else {
            openRescueCheckpoint(recent.firstOrNull {
                GlobalRescue.canChallengeElite(save, GlobalRescue.checkpoint(it))
            } ?: tier)
        }
    }
    fun selectArmorySub(idx: Int) {
        if (_ui.value.backgroundBlocked) return
        if (isLockedDuringBattle() || idx !in 0..3) return
        _ui.value = _ui.value.copy(armorySub = idx)
    }
    fun selectArsenalSub(idx: Int) { if (isLockedDuringBattle()) return; _ui.value = _ui.value.copy(arsenalSub = idx) }
    fun selectVanguardSub(cat: CosmeticCategory) {
        if (isLockedDuringBattle()) return
        if (BuildConfig.OFFLINE_ONLY && cat == CosmeticCategory.MECH) return
        val state = _ui.value
        val selectedId = when (cat) {
            CosmeticCategory.COMMANDER -> StarportCatalog.commanderSkin(state.save.commanderSkinId).id
            CosmeticCategory.GUN -> StarportCatalog.gunSkin(state.save.gunSkinId).id
            CosmeticCategory.WALL -> StarportCatalog.wallSkin(state.save.wallSkinId).id
            CosmeticCategory.CORE -> state.save.coreSkinId.ifEmpty { "core_thermo" }
            else -> StarportCatalog.cosmetics.first { it.category == cat }.id
        }
        _ui.value = state.copy(vanguardSub = cat, selectedCosmeticId = selectedId)
    }
    fun selectSupplySub(idx: Int) { if (isLockedDuringBattle()) return; _ui.value = _ui.value.copy(supplySub = idx, treasureFocusId = null) }
    fun selectNetworkSub(idx: Int) {
        if (isLockedDuringBattle()) return
        _ui.value = _ui.value.copy(networkSub = idx)
        if (idx == 1) loadLeaderboard(_ui.value.activeLeaderboardId)
    }

    fun selectStage(stageId: Int) {
        if (isLockedDuringBattle()) return
        audioEngine.playSfx(StarportAudioEngine.SfxId.UI_CLICK)
        val clamped = stageId.coerceIn(1, StarportCatalog.stages.size)
        if (!StarportCatalog.isStageUnlocked(_ui.value.save, clamped)) {
            showToast("🔒 请先通关第 ${clamped - 1} 关解锁第 $clamped 关")
            return
        }
        updateSave { it.copy(selectedStageId = clamped) }
        _ui.value = _ui.value.copy(
            sortieMode = SortieMode.CAMPAIGN, practice = false, holoPulseNonce = _ui.value.holoPulseNonce + 1,
        )
    }

    fun selectMazeNode(nodeId: String) { _ui.value = _ui.value.copy(selectedMazeNodeId = nodeId) }

    fun selectTrialElement(element: ElementType) {
        if (element !in RewardRules.trialElements || isLockedDuringBattle()) return
        _ui.value = _ui.value.copy(selectedTrialElement = element)
    }

    private fun fragmentSummary(drops: Map<String, Int>, prefix: String = " · "): String =
        if (drops.isEmpty()) "" else "${prefix}技能碎片×${drops.values.sum()}（${drops.size}种）"

    /** Claims a Chapter 5★ / 10★ / 15★ milestone chest (15★ triggers golden 3D reveal!). */
    fun claimChapterChest(chapterIndex: Int, threshold: Int) {
        if (isLockedDuringBattle()) return
        val spec = StarportCatalog.chapterStarChests.firstOrNull { it.threshold == threshold } ?: return
        val key = "ch${chapterIndex}_${threshold}"
        val s = _ui.value.save
        if (key in s.claimedChapterChests) { showToast("该章节星级宝箱已领取"); return }
        val earned = StarportCatalog.chapterStars(s, chapterIndex)
        if (earned < threshold) { showToast("当前第 $chapterIndex 章累计 $earned/$threshold ★，星数不足"); return }
        val bonusGem = StarportCatalog.rollGem(spec.guaranteedGemRarity)
        val fragments = SkillFragmentDrops.rollChapter(s, chapterIndex, spec)
        updateSave { cur ->
            cur.copy(
                gold = cur.gold + spec.gold,
                diamonds = cur.diamonds + spec.diamonds,
                manuals = cur.manuals + spec.manuals,
                skillFragments = SkillFragmentDrops.add(cur.skillFragments, fragments),
                blueprints = cur.blueprints + spec.blueprints,
                wallMaterials = cur.wallMaterials + spec.wallMaterials,
                potions = cur.potions + spec.potions,
                brilliantKeys = cur.brilliantKeys + spec.brilliantKeys,
                gemBag = cur.gemBag + bonusGem,
                claimedChapterChests = cur.claimedChapterChests + key,
            )
        }
        val pullVisuals = buildList {
            add(GachaPullResult("${AppColors.rarityName(bonusGem.rarity)}·${bonusGem.displayLabel}", bonusGem.rarity, "art/gems/r${bonusGem.rarity}.png", "${bonusGem.slot.displayName} · ${bonusGem.fullName}"))
            if (spec.brilliantKeys > 0) add(GachaPullResult("璀璨钥匙×${spec.brilliantKeys}", 5, "art/chests/gem.png", "免费开启璀璨宝石箱"))
            if (spec.potions > 0) add(GachaPullResult("洗练水×${spec.potions}", 4, "art/chests/gear.png", "黄/红/至尊宝石洗练必需"))
            add(GachaPullResult("星钻×${spec.diamonds} · 星币×${spec.gold}", 4, "art/chests/skin.png", "基建耗材+${spec.wallMaterials} · 手册+${spec.manuals}${fragmentSummary(fragments)}"))
        }
        if (spec.guaranteedGemRarity >= 5) {
            audioEngine.playSfx(StarportAudioEngine.SfxId.GACHA_LEGEND)
            _ui.value = _ui.value.copy(
                gachaResults = pullVisuals,
                gachaBannerId = "gem",
                gachaModalTitle = "第 $chapterIndex 章 · ${spec.title}",
                gachaAnimNonce = _ui.value.gachaAnimNonce + 1,
                gachaMaxRarity = bonusGem.rarity,
                modal = ModalKind.GACHA_RESULT,
            )
        } else {
            audioEngine.playSfx(StarportAudioEngine.SfxId.UPGRADE)
            showToast("★ 领取第 $chapterIndex 章 ${spec.title}：💎+${spec.diamonds} · ${bonusGem.displayLabel}已入背包${fragmentSummary(fragments)}")
        }
    }

    /** Claim ready star chests across all chapters. */
    fun claimAllChapterChests() {
        if (isLockedDuringBattle()) return
        val summary = StarportCatalog.claimAllChapterChests(_ui.value.save)
        if (summary.claimedCount <= 0) {
            showToast("暂无可领取的章节星级宝箱")
            return
        }
        updateSave { summary.updatedSave }
        presentBatchClaimFeedback("★ 一键领取 ${summary.chapterChestCount} 个章节星级宝箱", summary)
    }

    /** Unavailable nodes may be previewed, but every action checks the connected route. */
    fun interactMazeNode(nodeId: String) {
        if (isLockedDuringBattle()) return
        val node = StarportCatalog.fogMazeNodes.firstOrNull { it.id == nodeId } ?: return
        val s = _ui.value.save
        _ui.value = _ui.value.copy(selectedMazeNodeId = nodeId)
        FogMazeRules.blockReason(s, nodeId)?.let {
            showToast(it)
            return
        }
        when (node.kind) {
            "relic" -> {
                updateSave {
                    it.copy(
                        mazeRelicAtkBonus = (it.mazeRelicAtkBonus + 0.18f).coerceAtMost(0.90f),
                        mazeClearedNodes = it.mazeClearedNodes + node.id,
                    )
                }
                showToast("✦ 获得星舰遗物：本轮迷雾战斗全局攻击 +18%！")
            }
            "heal" -> {
                updateSave {
                    it.copy(
                        mazeHpRatio = (it.mazeHpRatio + 0.35f).coerceAtMost(1.0f),
                        mazeClearedNodes = it.mazeClearedNodes + node.id,
                    )
                }
                showToast("✚ 纳米维修完成：迷雾防线耐久恢复至 ${(_ui.value.save.mazeHpRatio * 100).toInt()}%")
            }
            "shop" -> {
                val purchase = FogMazeRules.buy(s, node.id, _ui.value.practice) ?: return
                updateSave { purchase.save }
                val bought = purchase.gem
                showToast("获得${if (bought.rarity == 5) "黄色" else "紫色"}宝石【${bought.displayLabel}】")
            }
            "elite", "boss" -> startBattle(coop = false, overrideMode = SortieMode.FOG_MAZE)
        }
    }

    fun resetFogMaze() {
        if (isLockedDuringBattle()) return
        updateSave {
            it.copy(
                mazeCoins = 0,
                mazeEliteTier = 0,
                mazeHpRatio = 1.0f,
                mazeRelicAtkBonus = 0f,
                mazeClearedNodes = setOf("start"),
            )
        }
        _ui.value = _ui.value.copy(selectedMazeNodeId = "n2a")
        showToast("已重置雾境迷宫星图，可重新探索整张星区！")
    }

    fun openModal(kind: ModalKind) {
        if (_ui.value.appMode != AppMode.LOBBY || _ui.value.lobbyModalOpen) return
        _ui.value = _ui.value.copy(modal = kind)
    }
    fun closeModal() {
        _ui.value = _ui.value.copy(
            modal = ModalKind.NONE, inspectingGem = null, pendingMerge = null, refineGuardGem = null, pendingRefine = null,
        )
    }
    fun openMonsterDossier(enemyId: String) {
        if (_ui.value.appMode != AppMode.LOBBY || _ui.value.lobbyModalOpen) return
        _ui.value = _ui.value.copy(dossierEnemyId = enemyId, modal = ModalKind.MONSTER_DOSSIER)
    }

    // ── Spatial Tabletop Recenter, Lock & Scale ──
    fun toggleTableTransformLock() {
        if (_ui.value.backgroundBlocked) return
        val next = !_ui.value.save.tableTransformLocked
        updateSave { it.copy(tableTransformLocked = next) }
        showToast(if (next) "🔒 沙盘已锁定：禁止误触移动与缩放（点击沙盘锁定集火）" else "🔓 沙盘已解锁：可拖拽两侧握把移动或双手缩放")
    }

    fun cycleTableScale() {
        if (_ui.value.backgroundBlocked) return
        if (_ui.value.save.tableTransformLocked) {
            showToast("🔒 沙盘已锁定，请先点击右侧握把解锁后再缩放")
            return
        }
        val steps = listOf(0.60f, 0.85f, 1.00f, 1.25f, 1.50f)
        val cur = _ui.value.save.tableScale
        val next = steps.firstOrNull { it > cur + 0.04f } ?: steps.first()
        setTableScale(next, showFeedback = true)
    }

    /** Persists a new tabletop scale (from two-hand pinch gesture or HUD scale button). */
    fun setTableScale(scale: Float, showFeedback: Boolean = true) {
        if (!scale.isFinite()) return
        val clamped = (kotlin.math.round(scale.coerceIn(0.38f, 1.65f) * 100f) / 100f)
        val prev = _ui.value.save.tableScale
        if (kotlin.math.abs(clamped - prev) >= 0.005f) {
            updateSave { it.copy(tableScale = clamped) }
        }
        if (showFeedback && kotlin.math.abs(clamped - prev) >= 0.015f) {
            val baseW = if (_ui.value.appMode == AppMode.COOP_BATTLE) 1.48f else 1.10f
            showToast("⊞ 沙盘缩放：${(clamped * 100).toInt()}%（${String.format("%.2f×%.2f", baseW * clamped, 1.50f * clamped)} m）")
        }
    }

    fun nudgeTableHeight(deltaMeters: Float) {
        if (_ui.value.backgroundBlocked) return
        val next = ((_ui.value.save.tableHeightOffsetM + deltaMeters) * 100f).toInt() / 100f
        val clamped = next.coerceIn(-0.65f, 0.75f)
        updateSave { it.copy(tableHeightOffsetM = clamped) }
        val cm = (clamped * 100f).toInt()
        val sign = if (cm > 0) "+" else ""
        showToast("⊞ 桌面高度：${sign}${cm} cm")
    }

    fun requestRecenter() {
        if (_ui.value.backgroundBlocked) return
        _ui.value = _ui.value.copy(recenterNonce = _ui.value.recenterNonce + 1)
        showToast("⊞ 已按当前视线高度重置桌位")
    }

    fun toggleAudioMute() {
        if (_ui.value.backgroundBlocked) return
        val cur = _ui.value.save
        val anyOn = cur.bgmEnabled || cur.sfxEnabled
        val nextOn = !anyOn
        updateSave { it.copy(bgmEnabled = nextOn, sfxEnabled = nextOn) }
        audioEngine.syncConfig(nextOn, nextOn, cur.bgmVolume, cur.sfxVolume)
        if (nextOn) audioEngine.playSfx(StarportAudioEngine.SfxId.UI_CLICK)
        showToast(if (nextOn) "🔊 已开启音乐与战斗音效" else "🔇 已静音（可在设置中分别开关 BGM / 音效）")
    }

    /** Affect only the sky dome. Never persist individual dial samples or rebuild the battle. */
    fun setLocalSky(percent: Int) {
        val level = percent.coerceIn(0, 100)
        val cur = _ui.value
        if (cur.backgroundBlocked && !(cur.lobbyModalOpen && cur.modal == ModalKind.SETTINGS)) return
        if (cur.immersionLevel != level) _ui.value = cur.copy(immersionLevel = level)
    }

    private var dailyBattleId = 0L

    fun refreshDaily() {
        if (_ui.value.appMode != AppMode.LOBBY) return
        val save = _ui.value.save
        val fresh = DailyForge.refresh(save)
        if (fresh != save) updateSave { fresh }
    }

    fun openDaily(page: Int = 2) {
        if (isLockedDuringBattle()) return
        refreshDaily()
        _ui.value = _ui.value.copy(activeTab = ConsoleTab.SUPPLY, supplySub = page, treasureFocusId = null, modal = ModalKind.NONE)
    }

    fun choosePractice(enabled: Boolean) {
        if (isLockedDuringBattle()) return
        _ui.value = _ui.value.copy(practice = enabled && _ui.value.sortieMode.supportsPractice)
    }

    fun openSortie(mode: SortieMode, practice: Boolean = false) {
        if (isLockedDuringBattle()) return
        _ui.value = _ui.value.copy(
            activeTab = ConsoleTab.SORTIE, sortieMode = mode, practice = practice && mode.supportsPractice,
            modal = ModalKind.NONE,
        )
    }

    fun finishTraining() {
        if (!acceptsBattleAction(BattleOverlay.PAUSED)) return
        val s = _ui.value
        if (s.appMode == AppMode.BATTLE && s.activePractice &&
            s.battle.overlay == BattleOverlay.PAUSED && s.battle.wave >= SortieRoute.goal(s.activeBattleMode)
        ) simulation.finishTraining()
    }

    private fun applyForgeAction(action: (PlayerSaveState) -> Pair<PlayerSaveState, String>) {
        if (isLockedDuringBattle()) return
        refreshDaily()
        val s = _ui.value.save
        val (next, message) = action(s)
        if (next != s) {
            updateSave { next }
            audioEngine.playSfx(StarportAudioEngine.SfxId.UPGRADE)
        }
        showToast(message)
    }

    fun claimActivity(threshold: Int) = applyForgeAction { DailyForge.claim(it, threshold) }
    fun claimFreePacks(only: FreePack? = null) = applyForgeAction {
        val receipt = FreePacks.claim(it, only)
        receipt.save to receipt.message
    }
    fun toggleForgeTarget(id: String) = applyForgeAction { DailyForge.toggleTarget(it, id) }
    fun claimWeeklyActivity() = applyForgeAction {
        val receipt = WeeklyActivity.claim(it)
        receipt.save to receipt.detail
    }

    fun applySuggestedSlot(id: String) {
        if (isLockedDuringBattle()) return
        val pair = SortieRoute.trySlot(_ui.value.save, id) ?: return
        updateSave { pair.first }
        showToast(pair.second)
    }

    fun claimPatrol() {
        if (isLockedDuringBattle()) return
        val now = System.currentTimeMillis() / 1000L
        val patrol = RewardRules.patrol(_ui.value.save, now)
        if (!patrol.ready) { showToast("累计巡逻满 ${RewardRules.PATROL_MIN_SEC / 60} 分钟即可领取"); return }
        val reward = patrol.goods
        val fragments = SkillFragmentDrops.roll(_ui.value.save, reward.manuals)
        val dropped = List(reward.gems) { StarportCatalog.rollGem(if (Random.nextFloat() < 0.25f) 3 else 2) }
        updateSave {
            it.copy(
                gold = it.gold + reward.gold,
                gemBag = it.gemBag + dropped,
                manuals = it.manuals + reward.manuals,
                skillFragments = SkillFragmentDrops.add(it.skillFragments, fragments),
                wallMaterials = it.wallMaterials + reward.materials,
                patrolStartEpochSec = now,
                patrolClaimedCycleSec = patrol.nextCycleSec,
            ).let { credited -> DailyForge.patrol(credited, now) }
        }
        closeModal()
        showToast("巡逻收益 · 星币 +${reward.gold} · 手册×${reward.manuals} · 基建×${reward.materials} · 宝石×${reward.gems}${fragmentSummary(fragments)}")
        audioEngine.playSfx(StarportAudioEngine.SfxId.UPGRADE)
    }

    fun quickPatrol() {
        if (isLockedDuringBattle()) return
        refreshDaily()
        val s = applyStaminaRegen(_ui.value.save)
        if (!BuildConfig.OFFLINE_ONLY && (s.quickPatrolLeft <= 0 || s.stamina < 5)) { showToast("次数或体力不足"); return }
        if (BuildConfig.OFFLINE_ONLY && s.quickPatrolLeft <= 0) { showToast("快速巡逻已用完，每日补 1 次，新关首通补满"); return }
        val tier = StarportCatalog.sideModeTier(s)
        val reward = RewardRules.quickPatrol(tier)
        val fragments = SkillFragmentDrops.roll(s, reward.manuals)
        val dropped = List(reward.gems) { StarportCatalog.rollGem(RewardRules.quickGem(tier, Random.nextFloat())) }
        updateSave {
            it.copy(
                stamina = if (BuildConfig.OFFLINE_ONLY) it.stamina else (it.stamina - 5).coerceAtLeast(0),
                quickPatrolLeft = it.quickPatrolLeft - 1,
                gold = it.gold + reward.gold,
                manuals = it.manuals + reward.manuals,
                skillFragments = SkillFragmentDrops.add(it.skillFragments, fragments),
                wallMaterials = it.wallMaterials + reward.materials,
                gemBag = it.gemBag + dropped,
            ).let { credited -> DailyForge.patrol(credited, System.currentTimeMillis() / 1000L) }
        }
        showToast("快速巡逻 T$tier · 星币 +${reward.gold} · 手册×${reward.manuals} · 基建×${reward.materials} · 宝石×${reward.gems}${fragmentSummary(fragments)}")
        audioEngine.playSfx(StarportAudioEngine.SfxId.UPGRADE)
    }

    // ── Armory: 6×5 Gem Matrix, Real Gem Bag & Equipment Forge ──
    fun selectPreset(index: Int) {
        if (_ui.value.backgroundBlocked) return
        if (isLockedDuringBattle()) return
        updateSave { it.copy(activePreset = index.coerceIn(0, 2)) }
        _ui.value = _ui.value.copy(holoPulseNonce = _ui.value.holoPulseNonce + 1)
        showToast("已切换宝石预设方案 ${index + 1}")
    }

    fun filterGemBag(query: GemQuery) {
        val state = _ui.value
        if (state.activeTab != ConsoleTab.ARMORY || state.appMode != AppMode.LOBBY ||
            state.modal !in listOf(ModalKind.GEM_FILTER, ModalKind.NONE)) return
        _ui.value = state.copy(gemQuery = query, gemFocus = null, modal = ModalKind.NONE,
            selectedGearSlot = query.slot ?: state.selectedGearSlot)
    }

    fun inspectGem(gem: GemItem) {
        val state = _ui.value
        if (state.appMode != AppMode.LOBBY || state.activeTab != ConsoleTab.ARMORY ||
            state.modal !in listOf(ModalKind.NONE, ModalKind.GEM_DETAIL)) return
        if (GemInventory.collect(state.save).none { it.gem == gem }) return
        _ui.value = state.copy(armorySub = 3, gemFocus = gem.uid, inspectingGem = gem.copy(), modal = ModalKind.GEM_DETAIL)
    }

    /** Removing one preset can leave the item at a different column in another preset. */
    internal fun reopenGem(uid: String) {
        if (uid.isBlank()) return
        val current = GemInventory.collect(_ui.value.save).singleOrNull { it.gem.uid == uid } ?: return
        inspectGem(current.gem)
    }

    /** Only a button on this exact inspector can release its modal and commit a gem action. */
    internal fun useGemDetail(shown: GemItem, action: () -> Unit) {
        val state = _ui.value
        if (state.modal != ModalKind.GEM_DETAIL || state.inspectingGem !== shown || isLockedDuringBattle()) return
        if (GemInventory.collect(state.save).none { it.gem == shown }) {
            closeModal()
            showToast("宝石状态已改变，请重新选择")
            return
        }
        closeModal()
        action()
    }

    fun selectGem(slot: EquipSlot, col: Int) {
        if (_ui.value.backgroundBlocked) return
        _ui.value = _ui.value.copy(selectedGemSlot = slot, selectedGemCol = col.coerceIn(0, 4))
    }

    fun selectedGem(): GemItem? {
        val s = _ui.value.save
        return s.gemPresets.getOrNull(s.activePreset)?.get(_ui.value.selectedGemSlot)?.getOrNull(_ui.value.selectedGemCol)
    }

    fun toggleGemLock() {
        if (_ui.value.backgroundBlocked || isLockedDuringBattle()) return
        val uid = selectedGem()?.uid ?: return
        updateSave { GemSynthesis.toggleLock(it, uid) }
    }

    /** A single UID can also appear in an inactive preset. Never change the active preset here. */
    fun toggleOwnedGemLock(uid: String) {
        if (_ui.value.backgroundBlocked || isLockedDuringBattle() || uid.isBlank()) return
        val save = _ui.value.save
        if (save.gemBag.none { it.uid == uid } &&
            save.gemPresets.none { preset -> preset.values.any { row -> row.any { it.uid == uid } } }
        ) return
        updateSave { GemSynthesis.toggleLock(it, uid) }
    }

    fun toggleBagGemLock(uid: String) = toggleOwnedGemLock(uid)

    private fun applyGemChange(change: GemInventory.Change) {
        updateSave { it.copy(gemPresets = change.save.gemPresets, gemBag = change.save.gemBag) }
        _ui.value = _ui.value.copy(
            selectedGemSlot = change.gem.slot,
            selectedGemCol = change.gem.colIndex.coerceIn(0, 4),
            holoPulseNonce = _ui.value.holoPulseNonce + 1,
        )
    }

    fun equipBagGem(uid: String) {
        val state = _ui.value
        if (state.backgroundBlocked || isLockedDuringBattle()) return
        val change = GemInventory.equip(state.save, uid, state.selectedGemCol) ?: return
        applyGemChange(change)
        val old = change.replaced
        val gem = change.gem
        val action = when {
            old != null && old.affixKey == gem.affixKey -> "已替换同词条【${old.displayLabel}】"
            old != null -> "已替换【${old.displayLabel}】"
            else -> "已镶嵌至${gem.slot.displayName}"
        }
        showToast("【${gem.displayLabel}】$action" + if (change.shared) " · 与其他方案共用" else "")
    }

    fun unequipSelectedGem() {
        val state = _ui.value
        if (state.backgroundBlocked || isLockedDuringBattle()) return
        val change = GemInventory.unequip(state.save, state.selectedGemSlot, state.selectedGemCol) ?: return
        applyGemChange(change)
        showToast("已卸下【${change.gem.displayLabel}】" + if (change.shared) " · 其他方案仍在使用" else " · 已放回背包")
    }

    fun unequipGemFromAll(shown: GemItem): Boolean {
        val state = _ui.value
        if (state.backgroundBlocked || state.appMode != AppMode.LOBBY || state.activeTab != ConsoleTab.ARMORY ||
            state.armorySub !in setOf(0, 3) || isLockedDuringBattle()) return false
        if (state.armorySub == 0 && selectedGem() != shown) return false
        val change = GemInventory.unequipAll(state.save, shown) ?: return false
        applyGemChange(change)
        showToast("已从全部方案卸下【${change.gem.displayLabel}】，放回背包")
        return true
    }

    /** Count and commit use the same per-slot, per-grade bag groups. */
    fun mergeableGroupCount(save: PlayerSaveState = _ui.value.save): Int =
        GemSynthesis.preview(save).count

    fun requestMergeAllGems(shownNonce: Int? = null) {
        val state = _ui.value
        if (!state.canRequestReward(GemSynthesis.RESULT_ID, shownNonce)) return
        val plan = GemSynthesis.preview(state.save)
        if (plan.count == 0) {
            showToast("同部位同品质的未锁定背包宝石不足 3 颗")
            return
        }
        if (plan.protectedGems.isNotEmpty()) {
            _ui.value = state.copy(pendingMerge = plan, modal = ModalKind.MERGE_ALL_CONFIRM)
        } else {
            mergeOnePass(plan, confirmRare = false)
        }
    }

    fun confirmMergeAllGems(shown: GemSynthesis.Plan, spareRare: Boolean = false) {
        if (isLockedDuringBattle()) return
        val state = _ui.value
        if (state.modal != ModalKind.MERGE_ALL_CONFIRM || state.pendingMerge !== shown) return
        val plan = shown
        if (spareRare && plan != GemSynthesis.preview(state.save)) {
            closeModal()
            showToast("宝石状态已改变或成品没有可用词条，未消耗材料")
            return
        }
        mergeOnePass(
            if (spareRare) GemSynthesis.preview(state.save, spareRare = true) else plan,
            confirmRare = !spareRare,
            spareRare = spareRare,
        )
    }

    private fun mergeOnePass(plan: GemSynthesis.Plan, confirmRare: Boolean, spareRare: Boolean = false) {
        val result = GemSynthesis.merge(_ui.value.save, plan, confirmRare, spareRare)
        if (result == null) {
            closeModal()
            showToast("宝石状态已改变，请重新合成")
            return
        }
        updateSave { it.copy(gemBag = result.save.gemBag) }
        val pulls = result.created.sortedByDescending { it.rarity }.map { gem ->
            GachaPullResult(
                gem.displayLabel, gem.rarity, gem.assetPath,
                "${gem.slot.displayName} · ${AppColors.rarityName(gem.rarity)} · ${if (GemSynthesis.requiresConfirmation(gem)) "★ 稀有词条" else "普通词条"}",
            )
        }
        _ui.value = _ui.value.copy(
            pendingMerge = null,
            holoPulseNonce = _ui.value.holoPulseNonce + 1,
            gachaResults = pulls,
            gachaBannerId = GemSynthesis.RESULT_ID,
            gachaModalTitle = "宝石 3 合 1 · 已放入背包",
            gachaAnimNonce = _ui.value.gachaAnimNonce + 1,
            gachaMaxRarity = pulls.first().rarity,
            modal = ModalKind.GACHA_RESULT,
        )
    }

    fun requestRefineGem(shown: GemItem, fromInventory: Boolean = false) {
        if (_ui.value.canStartRefine(shown, fromInventory)) {
            _ui.value = _ui.value.copy(gemFocus = shown.uid)
            refineGem(shown)
        }
    }

    fun continueRefineRoll(shown: PendingRefine) {
        val state = _ui.value
        // A queued click from the previous result must not charge the next roll.
        if (!state.canRepeatRefine(shown)) return
        refineGem(shown.committedGem, previous = shown)
    }

    fun confirmRefineGem(shown: GemItem) {
        val state = _ui.value
        if (!state.canConfirmRefine(shown)) return
        refineGem(shown, previous = state.pendingRefine, confirmed = true)
    }

    private fun refineGem(shown: GemItem, previous: PendingRefine? = null, confirmed: Boolean = false) {
        if (isLockedDuringBattle()) return
        val state = _ui.value
        val outcome = StarportCatalog.refineOwnedGem(state.save, shown, previous, confirmed)
        if (outcome.guardGem != null) {
            _ui.value = state.copy(
                refineGuardGem = outcome.guardGem, pendingRefine = previous, modal = ModalKind.REFINE_GUARD_CONFIRM,
            )
            return
        }
        if (!outcome.success || outcome.pendingRefine == null) {
            closeRefineModal()
            showToast(outcome.errorMessage ?: "无法洗练该宝石")
            return
        }
        // Keep time-based refreshes made by updateSave. Only commit the paid gem transaction.
        updateSave { it.copy(
            gemBag = outcome.updatedSave.gemBag,
            potions = outcome.updatedSave.potions,
        ) }
        _ui.value = _ui.value.copy(
            refineGuardGem = null,
            pendingRefine = outcome.pendingRefine,
            modal = ModalKind.REFINE_COMPARE,
            holoPulseNonce = _ui.value.holoPulseNonce + 1,
        )
    }

    fun closeRefineModal() = closeModal()

    fun selectGearSlot(slot: EquipSlot) { _ui.value = _ui.value.copy(selectedGearSlot = slot) }

    fun upgradeGearGrade(slot: EquipSlot) {
        if (isLockedDuringBattle()) return
        val save = _ui.value.save
        GearForging.upgradeBlockReason(save, slot)?.let { showToast(it); return }
        val old = save.equipSlots.getValue(slot)
        updateSave { GearForging.upgrade(it, slot) }
        val item = _ui.value.save.equipSlots.getValue(slot)
        if (item.rarity != old.rarity) {
            showToast("${slot.displayName}升至${AppColors.rarityName(item.rarity)}，角色攻击 +${StarportCatalog.gearAttack(_ui.value.save) - StarportCatalog.gearAttack(save)}，消耗 ${GearForging.upgradeCost(old)} 枚锻造石")
        }
    }

    fun equipSpareGear(slot: EquipSlot, tier: Int) {
        if (isLockedDuringBattle()) return
        val save = _ui.value.save
        GearForging.equipBlockReason(save, slot, tier)?.let { showToast(it); return }
        val old = save.equipSlots.getValue(slot)
        updateSave { GearForging.equip(it, slot, tier) }
        val item = _ui.value.save.equipSlots.getValue(slot)
        if (item.tier != old.tier) {
            showToast("已穿戴 ${item.tier} 阶${slot.displayName}，角色攻击 +${StarportCatalog.gearAttack(_ui.value.save) - StarportCatalog.gearAttack(save)}，原装备已放入备件")
        }
    }

    fun salvageGear(slot: EquipSlot, tier: Int, count: Int) {
        if (isLockedDuringBattle()) return
        val save = _ui.value.save
        val result = GearForging.salvage(save, slot, tier, count)
        if (result === save) { showToast("备件数量已变化，请重新选择"); return }
        updateSave { GearForging.salvage(it, slot, tier, count) }
        showToast("已分解 $count 件 $tier 阶${slot.displayName}，获得 ${result.forgeStones - save.forgeStones} 枚锻造石")
    }

    fun upgradeSelectedGear() {
        if (isLockedDuringBattle()) return
        val slot = _ui.value.selectedGearSlot
        val s = _ui.value.save
        val eq = s.equipSlots[slot] ?: return
        DailyForge.levelBlock(s, eq.level)?.let { showToast(it); return }
        if (s.dailyForge.forgeBalance < DailyForge.upgradeCost(eq.level)) {
            showToast("90 至 100 级每次消耗 2 点打造进度，去每日活跃领取")
            openDaily()
            return
        }
        if (s.gold < eq.upgradeCostGold || s.blueprints < eq.upgradeCostBlueprint) {
            showToast("星币或装备图纸不足（需 ${eq.upgradeCostGold} 星币 / ${eq.upgradeCostBlueprint} 图纸）")
            return
        }
        updateSave {
            val map = it.equipSlots.toMutableMap()
            map[slot] = eq.copy(level = eq.level + 1)
            val paid = DailyForge.spend(it, eq.level) ?: return@updateSave it
            paid.copy(gold = paid.gold - eq.upgradeCostGold, blueprints = paid.blueprints - eq.upgradeCostBlueprint, equipSlots = map)
        }
        showToast("${slot.displayName} 强化至 +${eq.level + 1}")
    }

    /** One-tap smart upgrade of the lowest-level gear piece to hit Full-6 Resonance quickly! */
    fun upgradeLowestGear() {
        if (isLockedDuringBattle()) return
        val s = _ui.value.save
        val lowest = EquipSlot.entries.minByOrNull { s.equipSlots[it]?.level ?: 0 } ?: return
        _ui.value = _ui.value.copy(selectedGearSlot = lowest)
        upgradeSelectedGear()
    }

    // ── Arsenal: 15 Skills & Wall Tech ──
    fun setSkillElemFilter(elem: ElementType?) { _ui.value = _ui.value.copy(skillElemFilter = elem) }
    fun selectSkill(id: String) { _ui.value = _ui.value.copy(selectedSkillId = id) }

    fun upgradeSelectedSkill() {
        if (isLockedDuringBattle()) return
        val sid = _ui.value.selectedSkillId
        val s = _ui.value.save
        val spec = StarportCatalog.skillMap[sid] ?: return
        if (!StarportCatalog.isSkillUnlocked(s.commanderLevel, sid)) {
            showToast("🔒 ${spec.name} 需指挥官 Lv.${spec.unlockLevel} 解锁")
            return
        }
        val lv = s.skillLevels[sid] ?: 0
        if (lv >= 31) { showToast("该技能已满级 Lv.31"); return }
        if (!StarportCatalog.canUpgradeSkill(s, sid)) {
            val fragments = s.skillFragments[sid] ?: 0
            val cost = StarportCatalog.skillUpgradeFragmentCost(lv)
            if (fragments < cost) {
                showToast("${spec.name}碎片不足（$fragments/$cost），可通过战斗和巡逻获取")
            } else {
                val goldCost = StarportCatalog.skillUpgradeGoldCost(lv)
                val manualCost = StarportCatalog.skillUpgradeManualCost(lv)
                showToast("星币或技能手册不足（需 $goldCost 星币 / $manualCost 手册）")
            }
            return
        }
        val nextLv = lv + 1
        updateSave { StarportCatalog.upgradeSkill(it, sid) }
        val milestone = when (nextLv) {
            6 -> " · 激活 Lv.6 进阶特性！"
            14 -> " · 解锁 Lv.14 质变机制！"
            22 -> " · 激活 Lv.22 双倍/高阶爆发！"
            31 -> " · 觉醒 Lv.31 终极破免！"
            else -> ""
        }
        showToast("⚡ ${spec.name} 升级至 Lv.$nextLv$milestone")
    }

    fun upgradeWall() {
        if (isLockedDuringBattle()) return
        val s = _ui.value.save
        if (s.wallLevel >= 108) { showToast("星港城墙已达满级 Lv.108"); return }
        val goldCost = StarportCatalog.wallUpgradeGoldCost(s.wallLevel)
        val matCost = StarportCatalog.wallUpgradeMatCost(s.wallLevel)
        if (s.gold < goldCost || s.wallMaterials < matCost) {
            showToast("星币或基建耗材不足（需 $goldCost 星币 / $matCost 耗材）")
            return
        }
        val nextLv = s.wallLevel + 1
        updateSave {
            it.copy(
                gold = it.gold - goldCost,
                wallMaterials = it.wallMaterials - matCost,
                wallLevel = nextLv,
            )
        }
        val unlockedMech = StarportCatalog.wallMechanisms.firstOrNull { it.unlockWallLevel == nextLv }
        showToast(if (unlockedMech != null) "★ 城墙 Lv.$nextLv！解锁机关【${unlockedMech.name}】" else "星港城墙加固至 Lv.$nextLv")
    }

    /** Upgrades one of the 4 real Wall Defense Mechanisms (shield / repair / thorns / repulsor, Lv.0..10). */
    fun upgradeWallMech(mechId: String) {
        if (isLockedDuringBattle()) return
        val spec = StarportCatalog.wallMechanisms.firstOrNull { it.id == mechId } ?: return
        val s = _ui.value.save
        if (s.wallLevel < spec.unlockWallLevel) {
            showToast("🔒 【${spec.name}】需城墙 Lv.${spec.unlockWallLevel} 解锁")
            return
        }
        val curLv = s.wallMechLevels[mechId] ?: 0
        if (curLv >= spec.maxLevel) { showToast("【${spec.name}】已达满级 Lv.${spec.maxLevel}"); return }
        val goldCost = StarportCatalog.wallMechUpgradeGoldCost(curLv)
        val matCost = StarportCatalog.wallMechUpgradeMatCost(curLv)
        if (s.gold < goldCost || s.wallMaterials < matCost) {
            showToast("升级需 $goldCost 星币 + $matCost 基建耗材")
            return
        }
        val nextLv = curLv + 1
        updateSave {
            val map = it.wallMechLevels.toMutableMap()
            map[mechId] = nextLv
            it.copy(
                gold = it.gold - goldCost,
                wallMaterials = it.wallMaterials - matCost,
                wallMechLevels = map,
                wallTechs = it.wallTechs + mechId,
            )
        }
        _ui.value = _ui.value.copy(holoPulseNonce = _ui.value.holoPulseNonce + 1)
        showToast("🛡 【${spec.name}】升至 Lv.$nextLv")
    }

    /** Kept only for legacy calls; routes to real upgradeWallMech so zero free toggles remain! */
    fun toggleWallTech(techId: String) = upgradeWallMech(techId)

    // ── Vanguard: Skins / Sci-Fi Guns / Core / Wall Skins / 6 Mercs / 3 Mechs ──
    fun selectCosmetic(id: String) { _ui.value = _ui.value.copy(selectedCosmeticId = id) }

    /** Bind confirmation to the displayed rank so a duplicate click cannot spend two cores. */
    fun unlockOrStarUpCosmetic(id: String, confirmCoreForStar: Int? = null) {
        if (isLockedDuringBattle()) return
        val item = StarportCatalog.cosmetics.firstOrNull { it.id == id } ?: return
        val s = _ui.value.save
        val curStar = StarportCatalog.cosmeticStar(s, id)
        if (curStar >= 5) { showToast("【${item.name}】已满 5★"); return }
        val blockers = StarportCatalog.prismaticBlockers(s, id)
        if (blockers.isNotEmpty()) {
            showToast("前置星级不足  " + blockers.joinToString(" · "))
            return
        }
        val whole = CollectionCopies.applies(item)
        val useCore = CollectionCopies.canSubstitute(s, item)
        if (confirmCoreForStar != null && (confirmCoreForStar != curStar || !useCore)) return
        if (useCore && confirmCoreForStar == null) {
            showToast("请先确认消耗 1 颗升星晶核")
            return
        }
        val needed = if (whole) CollectionCopies.need(curStar) else StarportCatalog.shardsRequiredForNextStar(curStar)
        val owned = (if (whole) s.cosmeticCopies else s.cosmeticShards).getOrDefault(id, 0)
        if (!useCore && owned < needed) {
            if (whole) {
                showToast(if (item in CollectionBoxes.yellowWalls) "每周活跃满 ${WeeklyActivity.TARGET} 可随机领取 1 件黄色城墙"
                    else "缺少同名整件，可通过「先锋宝藏 · 赤晶兑换」获取")
                return
            }
            val source = when (item.category) {
                CosmeticCategory.GUN -> "每日或每周活跃、里程碑自选箱或先锋幻形秘藏"
                CosmeticCategory.MERC -> "先锋幻形秘藏或佣兵自选碎片"
                else -> "先锋宝藏"
            }
            showToast("碎片不足（当前 $owned/$needed，可通过${source}获取）")
            return
        }
        val nextStar = curStar + 1
        updateSave { StarportCatalog.spendCosmeticShards(it, id, confirmCore = useCore) }
        _ui.value = _ui.value.copy(holoPulseNonce = _ui.value.holoPulseNonce + 1)
        val actionWord = if (curStar == 0) "已解锁 1★" else "升星至 $nextStar★"
        val gain = if (item.category == CosmeticCategory.GUN) {
            "，枪伤系数 +${StarportCatalog.GUN_SKIN_PERCENT_PER_STAR}%，战力 +${StarportCatalog.GUN_SKIN_POWER_PER_STAR}"
        } else if (StarportCatalog.isCollectionSkin(item.category)) {
            "，皮肤图鉴攻击 +${if (curStar == 0) 18 else 10}"
        } else ""
        showToast("★ 【${item.name}】$actionWord$gain！")
    }

    fun equipCosmetic(id: String, rightMercSlot: Boolean = false) {
        if (isLockedDuringBattle()) return
        val item = StarportCatalog.cosmetics.firstOrNull { it.id == id } ?: return
        val s = _ui.value.save
        if (!StarportCatalog.isCosmeticUnlocked(s, id)) {
            showToast("🔒 请先解锁【${item.name}】后再装配")
            return
        }
        val (updated, feedback) = when (item.category) {
            CosmeticCategory.COMMANDER -> StarportCatalog.toggleCommanderSkinSlot(s, item)
            CosmeticCategory.CORE -> StarportCatalog.toggleCoreSlot(s, item)
            CosmeticCategory.WALL -> StarportCatalog.equipWallEffect(s, item)
            CosmeticCategory.GUN -> StarportCatalog.equipAppearance(s, id) to "已更换枪械皮肤 · ${item.name}"
            CosmeticCategory.MERC -> {
                val next = StarportCatalog.equipMercenary(s, id, rightMercSlot)
                val slot = if (rightMercSlot) "右副官" else "左副官"
                next to "${item.name}已担任$slot"
            }
            CosmeticCategory.MECH -> {
                if (BuildConfig.OFFLINE_ONLY) return
                val next = StarportCatalog.sanitizeEquippedMechs(listOf(id) + s.equippedMechs)
                s.copy(mechId = next.first(), equippedMechs = next) to "机甲已出战 · ${item.name}"
            }
        }
        if (updated != s) updateSave { updated }
        _ui.value = _ui.value.copy(selectedCosmeticId = id, holoPulseNonce = _ui.value.holoPulseNonce + 1)
        showToast(feedback)
    }

    fun hideCoreAppearance() {
        if (isLockedDuringBattle()) return
        updateSave { it.copy(coreSkinId = "") }
        showToast("已隐藏核心，装配效果不变")
    }

    /** Visible models are selected independently of the combat effect slots. */
    fun setDisplayCosmetic(id: String) {
        if (isLockedDuringBattle()) return
        val item = StarportCatalog.cosmetics.firstOrNull { it.id == id } ?: return
        if (item.category !in setOf(CosmeticCategory.COMMANDER, CosmeticCategory.CORE, CosmeticCategory.WALL)) return
        if (!StarportCatalog.isCosmeticUnlocked(_ui.value.save, id)) {
            showToast("请先解锁【${item.name}】后再穿戴")
            return
        }
        updateSave { StarportCatalog.equipAppearance(it, id) }
        _ui.value = _ui.value.copy(selectedCosmeticId = id, holoPulseNonce = _ui.value.holoPulseNonce + 1)
        showToast("已穿戴【${item.name}】，装配效果不变")
    }

    /** Rule 9: Toggle a mech in the 3-slot loadout (disabled in Free Trial edition). */
    fun toggleEquipMech(mechId: String) {
        if (isLockedDuringBattle() || BuildConfig.OFFLINE_ONLY) return
        val item = StarportCatalog.cosmetics.firstOrNull { it.id == mechId && it.category == CosmeticCategory.MECH } ?: return
        val s = _ui.value.save
        if (!StarportCatalog.isCosmeticUnlocked(s, mechId)) {
            showToast("🔒 请先集齐碎片解锁【${item.name}】")
            return
        }
        val cur = s.equippedMechs.toMutableList()
        if (mechId in cur) {
            if (cur.size <= 1) {
                showToast("至少保留 1 台出战机甲")
                return
            }
            cur.remove(mechId)
            val safe = StarportCatalog.sanitizeEquippedMechs(cur)
            updateSave { it.copy(equippedMechs = safe, mechId = safe.first()) }
            showToast("已下阵机甲：${item.name}（当前 ${safe.size}/3）")
            return
        }
        if (item.isPrismatic && cur.any { id -> StarportCatalog.cosmetics.firstOrNull { it.id == id }?.isPrismatic == true }) {
            // Swap existing prismatic mech cleanly so max-1-prismatic rule always holds!
            cur.removeAll { id -> StarportCatalog.cosmetics.firstOrNull { it.id == id }?.isPrismatic == true }
        }
        if (cur.size >= 3) cur.removeAt(cur.lastIndex)
        cur.add(0, mechId)
        val safe = StarportCatalog.sanitizeEquippedMechs(cur)
        updateSave { it.copy(equippedMechs = safe, mechId = safe.first()) }
        showToast("★ 机甲编队更新：${safe.size}/3 台（主战：${item.name}）")
    }

    /** Rule 9: Switch active 2pc/4pc Mech Chip Set (disabled in Free Trial edition). */
    fun selectChipSet(chipId: String) {
        if (isLockedDuringBattle() || BuildConfig.OFFLINE_ONLY) return
        val spec = StarportCatalog.mechChipSets.firstOrNull { it.id == chipId } ?: return
        updateSave { it.copy(equippedChipSet = spec.id) }
        showToast("✦ 已切换机甲芯片套装：${spec.name}")
    }

    /** Rule 3 Zone A: Upgrade Gun Research Lv.1..150 (+1.36% per level up to +205% independent Zone A!). */
    fun upgradeGunResearch() {
        if (isLockedDuringBattle()) return
        val s = _ui.value.save
        if (s.gunResearchLevel >= 150) { showToast("枪械研发已达满级 Lv.150"); return }
        val goldCost = 450 + s.gunResearchLevel * 180
        if (s.gold < goldCost) { showToast("星币不足（需 $goldCost 星币）"); return }
        updateSave { it.copy(gold = it.gold - goldCost, gunResearchLevel = it.gunResearchLevel + 1) }
        val lv = _ui.value.save.gunResearchLevel
        val pct = StarportCatalog.gunResearchBonus(lv) * 100f
        showToast("⚡ 枪械研发升至 Lv.$lv（研究增伤 +${String.format("%.2f", pct)}%）")
    }

    /** Rule 8: Upgrade independent Mercenary Advance Level (0..11), increasing mercenary ATK only. */
    fun advanceMerc(mercId: String) {
        if (isLockedDuringBattle()) return
        val item = StarportCatalog.cosmetics.firstOrNull { it.id == mercId && it.category == CosmeticCategory.MERC } ?: return
        val s = _ui.value.save
        if (!StarportCatalog.isCosmeticUnlocked(s, mercId)) { showToast("🔒 请先解锁【${item.name}】"); return }
        val curAdv = s.mercAdvanceLevels[mercId] ?: 0
        if (curAdv >= 11) { showToast("${item.name} 已达最高 11 阶"); return }
        val goldCost = 1200 + curAdv * 900
        if (s.gold < goldCost) { showToast("星币不足（需 $goldCost 星币）"); return }
        updateSave { cur ->
            val next = cur.mercAdvanceLevels.toMutableMap()
            next[mercId] = curAdv + 1
            cur.copy(gold = cur.gold - goldCost, mercAdvanceLevels = next)
        }
        showToast("★ ${item.name} 进阶至 ${curAdv + 1}/11 阶（佣兵专属攻击 +12）！")
    }

    fun findTreasureItem(id: String) {
        val state = _ui.value
        if (!state.canRequestReward("treasure", null)) return
        val item = StarportCatalog.cosmeticOrNull(id) ?: return
        if (!CollectionCopies.applies(item)) return
        _ui.value = state.copy(activeTab = ConsoleTab.SUPPLY, supplySub = 6, treasureFocusId = id)
    }

    private fun canUseTreasure() = _ui.value.run {
        activeTab == ConsoleTab.SUPPLY && supplySub == 6 && canRequestReward("treasure", null)
    }

    fun drawTreasure(count: Int, useTickets: Boolean): List<Int> {
        if (!canUseTreasure() || count !in listOf(1, 5)) return emptyList()
        val save = _ui.value.save
        if ((if (useTickets) save.treasureTickets else save.diamonds) < TreasureDraw.cost(count, useTickets)) {
            showToast(if (useTickets) "宝藏券不足" else "星钻不足")
            return emptyList()
        }
        var results = emptyList<Int>()
        updateSave { current ->
            val draw = TreasureDraw.draw(current, count, useTickets) ?: return@updateSave current
            results = draw.indices
            draw.save
        }
        audioEngine.playSfx(if (0 in results) StarportAudioEngine.SfxId.GACHA_LEGEND else StarportAudioEngine.SfxId.UPGRADE)
        return results
    }

    fun exchangeTreasure(boxId: String): String? {
        if (!canUseTreasure()) return null
        var message: String? = null
        updateSave { current ->
            val result = CollectionExchange.exchange(current, boxId) ?: return@updateSave current
            message = result.message
            result.save
        }
        if (message == null) showToast("赤晶不足或该组已集齐")
        else audioEngine.playSfx(StarportAudioEngine.SfxId.GACHA_LEGEND)
        return message
    }

    // ── Supply: Gacha Chests (Diamonds & Keys — supports both 1-key & 10-key pulls!), 24 Codex, Tasks ──
    fun pullGacha(bannerId: String, count: Int, useKey: Boolean = false, shownNonce: Int? = null) {
        if (!_ui.value.canRequestReward(bannerId, shownNonce)) return
        val banner = StarportCatalog.gachaBanners.firstOrNull { it.id == bannerId } ?: return
        val actualCount = if (count >= 10) 10 else 1
        val s = _ui.value.save
        val useBrilliant = useKey && RewardRules.acceptsBrilliantKey(bannerId)
        val diamondCost = if (useKey) 0 else if (actualCount >= 10) banner.tenCost else banner.singleCost
        if (useKey) {
            if (useBrilliant && s.brilliantKeys < actualCount) {
                showToast("璀璨钥匙不足（需 $actualCount 把，当前 ${s.brilliantKeys} 把）")
                return
            }
            if (!useBrilliant && s.supplyKeys < actualCount) {
                showToast("普通补给钥匙不足（需 $actualCount 把，当前 ${s.supplyKeys} 把）")
                return
            }
        } else if (s.diamonds < diamondCost) {
            showToast("星钻不足（需 $diamondCost 💎）")
            return
        }

        var (pityLeg, pityMyth) = RewardRules.counters(s, bannerId)
        var potionGain = 0; var bpGain = 0; var manualGain = 0; var matGain = 0
        val newlyRolledGems = mutableListOf<GemItem>()
        var collection = s
        var skillFragments = s.skillFragments
        val out = (0 until actualCount).map {
            val pull = RewardRules.pullChest(pityLeg, pityMyth, useBrilliant, gem = bannerId == "gem") { Random.nextFloat() }
            pityLeg = pull.pityLegendary
            pityMyth = pull.pityMythic
            val rarity = pull.rarity
            when (bannerId) {
                "gem" -> {
                    val rolled = StarportCatalog.rollGem(rarity, uid = "g_${System.currentTimeMillis()}_${it}_${Random.nextInt(99999)}")
                    newlyRolledGems.add(rolled)
                    GachaPullResult("${AppColors.rarityName(rarity)}·${rolled.displayLabel}", rarity, "art/gems/r$rarity.png", "${rolled.slot.displayName} · ${rolled.fullName}")
                }
                "gear" -> {
                    val blueprints = when (rarity) { 7 -> 12; 6 -> 8; 5 -> 5; else -> 3 }
                    val materials = when (rarity) { 7 -> 14; 6 -> 9; 5 -> 6; else -> 3 }
                    val manuals = when (rarity) { 7 -> 8; 6 -> 5; 5, 4 -> 3; else -> 2 }
                    bpGain += blueprints
                    matGain += materials
                    manualGain += manuals
                    val fragments = SkillFragmentDrops.roll(s.copy(skillFragments = skillFragments), manuals)
                    skillFragments = SkillFragmentDrops.add(skillFragments, fragments)
                    potionGain += when (rarity) { 7 -> 4; 6 -> 2; 5 -> 1; else -> 0 }
                    val slot = EquipSlot.entries[Random.nextInt(EquipSlot.entries.size)]
                    GachaPullResult(
                        "通用图纸×$blueprints", rarity, slot.assetPath,
                        "手册+$manuals${fragmentSummary(fragments)} · 基建+$materials",
                    )
                }
                else -> {
                    val draw = CollectionLoot.draw(collection, rarity)
                    collection = draw.save
                    val first = draw.parts.firstOrNull()
                    val detail = buildList {
                        if (draw.choice > 0) add("佣兵自选 +${draw.choice}")
                        if (draw.converted > 0) add("已集齐转 ${draw.converted} 洗练水")
                        if (draw.bonusStones > 0) add("洗练水 +${draw.bonusStones}")
                        for (part in draw.parts.drop(1)) add("${part.item.name} +${part.count}")
                        if (first != null) add(RewardRules.shardProgress(collection, first.item.id, 0))
                    }
                    GachaPullResult(
                        first?.let { part -> "${part.item.name}碎片×${part.count}" } ?: when {
                            draw.water > 0 -> "洗练水×${draw.water}"
                            draw.materials > 0 -> "基建材料×${draw.materials}"
                            draw.stones > 0 -> "锻造石×${draw.stones}"
                            else -> "本组已集齐"
                        },
                        rarity, first?.item?.assetPath ?: banner.chestAsset, detail.joinToString(" · "),
                    )
                }
            }
        }
        updateSave { cur ->
            val presets = cur.gemPresets.toMutableList()
            val activeMap = presets.getOrElse(cur.activePreset) { EquipSlot.entries.associateWith { emptyList() } }.toMutableMap()
            val toBag = mutableListOf<GemItem>()
            newlyRolledGems.forEach { g ->
                val list = activeMap[g.slot].orEmpty().toMutableList()
                // Enforce unique affixKind per EquipSlot: only auto-socket if slot has space AND kind not already equipped!
                if (list.size < 5 && list.none { it.affixKey == g.affixKey }) {
                    val shared = presets.asSequence().flatMap { it[g.slot].orEmpty().asSequence() }
                        .firstOrNull { it.uid.isNotBlank() && it.stackKey() == g.stackKey() }
                    list.add((shared ?: g).copy(colIndex = list.size))
                    if (shared != null) toBag.add(g.copy(colIndex = -1))
                    activeMap[g.slot] = list
                } else {
                    toBag.add(g.copy(colIndex = -1))
                }
            }
            if (presets.size > cur.activePreset) presets[cur.activePreset] = activeMap
            cur.copy(
                diamonds = cur.diamonds - diamondCost,
                supplyKeys = if (useKey && !useBrilliant) (cur.supplyKeys - actualCount).coerceAtLeast(0) else cur.supplyKeys,
                brilliantKeys = if (useKey && useBrilliant) (cur.brilliantKeys - actualCount).coerceAtLeast(0) else cur.brilliantKeys,
                pityLegendary = 0, pityMythic = 0,
                chestPity = cur.chestPity + (bannerId to (pityLeg to pityMyth)),
                gemPresets = presets,
                gemBag = cur.gemBag + toBag,
                potions = if (bannerId == "skin") collection.potions else cur.potions + potionGain,
                blueprints = cur.blueprints + bpGain,
                manuals = cur.manuals + manualGain,
                skillFragments = skillFragments,
                wallMaterials = if (bannerId == "skin") collection.wallMaterials else cur.wallMaterials + matGain,
                forgeStones = collection.forgeStones,
                cosmeticShards = collection.cosmeticShards,
                mercChoiceShards = collection.mercChoiceShards,
                skinDrawProgress = collection.skinDrawProgress,
                chestsOpened = cur.chestsOpened + actualCount,
            )
        }
        val maxRar = out.maxOfOrNull { it.rarity } ?: 2
        audioEngine.playSfx(if (maxRar >= 5) StarportAudioEngine.SfxId.GACHA_LEGEND else StarportAudioEngine.SfxId.UPGRADE)
        _ui.value = _ui.value.copy(
            gachaResults = out,
            gachaBannerId = bannerId,
            gachaModalTitle = banner.name,
            gachaAnimNonce = _ui.value.gachaAnimNonce + 1,
            gachaMaxRarity = maxRar,
            modal = ModalKind.GACHA_RESULT,
        )
    }

    fun redeemMercShards(id: String) {
        if (isLockedDuringBattle()) return
        val item = CollectionLoot.mercenaries.firstOrNull { it.id == id } ?: return
        val s = _ui.value.save
        val next = CollectionLoot.redeem(s, id)
        val count = s.mercChoiceShards - next.mercChoiceShards
        if (count <= 0) return
        updateSave { CollectionLoot.redeem(it, id) }
        showToast("${item.name}碎片 +$count · 余 ${next.mercChoiceShards} 片自选")
    }

    fun setCodexFaction(f: Faction?) { _ui.value = _ui.value.copy(codexFactionFilter = f) }
    fun setCodexQuery(q: String) { _ui.value = _ui.value.copy(codexQuery = q) }

    fun claimCodexDiamond(enemyId: String) {
        if (isLockedDuringBattle()) return
        if (enemyId !in StarportCatalog.claimableCodexIds(_ui.value.save)) return
        updateSave { it.copy(diamonds = it.diamonds + 30, claimedCodexIds = it.claimedCodexIds + enemyId) }
        showToast("图鉴解锁奖励：💎 星钻 +30")
        audioEngine.playSfx(StarportAudioEngine.SfxId.UPGRADE)
    }

    /** One-tap Claim All unclaimed monster codex diamonds! */
    fun claimAllCodexDiamonds() {
        if (isLockedDuringBattle()) return
        val summary = StarportCatalog.claimAllCodexDiamonds(_ui.value.save)
        if (summary.claimedCount <= 0) {
            showToast("全部异星图鉴奖励均已领取")
            return
        }
        updateSave { summary.updatedSave }
        showToast("★ 一键领取 ${summary.codexCount} 项图鉴奖励：💎+${summary.diamondGain}")
        audioEngine.playSfx(StarportAudioEngine.SfxId.UPGRADE)
    }

    fun claimTask(request: TaskItem) {
        if (isLockedDuringBattle()) return
        val task = StarportCatalog.claimableTasks(_ui.value.save).firstOrNull { it.id == request.id } ?: return
        val bonusBrilliant = when (task.id) {
            "t_ach_ch25" -> 1
            "t_ach_ch50" -> 2
            "t_ach_ch75", "t_ach_ch100" -> 3
            else -> 0
        }
        val bonusPotions = when (task.id) {
            "t_daily_chest" -> 1
            "t_ach_endless30" -> 5
            else -> 0
        }
        updateSave {
            it.copy(
                gold = it.gold + task.rewardGold,
                diamonds = it.diamonds + task.rewardDiamond,
                supplyKeys = it.supplyKeys + if (task.id == "t_daily_clear") 1 else 0,
                brilliantKeys = it.brilliantKeys + bonusBrilliant,
                potions = it.potions + bonusPotions,
                wallMaterials = it.wallMaterials + if (task.id == "t_daily_kill") 8 else 0,
                claimedTaskIds = it.claimedTaskIds + task.id,
            )
        }
        showToast("已领取：${task.rewardLabel}")
        audioEngine.playSfx(StarportAudioEngine.SfxId.UPGRADE)
    }

    /** One-tap Claim All ready Daily / Rookie / Achievement tasks! */
    fun claimAllTasks() {
        if (isLockedDuringBattle()) return
        refreshDaily()
        val summary = StarportCatalog.claimAllReadyTasks(_ui.value.save)
        if (summary.claimedCount <= 0) {
            showToast(if (DailyForge.readyCount(_ui.value.save) > 0) "请到每日活跃改选技能补领" else "暂无可领取的任务奖励")
            return
        }
        updateSave { summary.updatedSave }
        presentBatchClaimFeedback("★ 一键领取 ${summary.taskCount} 项任务成就", summary)
    }

    /** Only the Hall of Fame passes an explicitly selected target. */
    fun claimMilestoneChests(targetId: String, onlyStage: Int? = null) {
        if (isLockedDuringBattle()) return
        val save = _ui.value.save
        if (RewardRules.milestoneBoxLimit(save, targetId) == 0) {
            showToast("请选择宝藏券或枪械碎片，自选箱已保留")
            return
        }
        if (StarportCatalog.claimableMilestoneStages(save).none { onlyStage == null || it == onlyStage }) {
            showToast("暂无可开启的十关里程碑自选箱")
            return
        }
        lateinit var summary: StarportCatalog.BatchClaimSummary
        updateSave { current ->
            summary = StarportCatalog.claimMilestoneChests(current, targetId, onlyStage)
            summary.updatedSave
        }
        if (summary.milestoneCount == 0) {
            showToast("目标已变更或库存已满，自选箱已保留")
            return
        }
        val label = if (onlyStage == null) "开启 ${summary.milestoneCount} 个" else "第 $onlyStage 关"
        presentBatchClaimFeedback("★ $label 里程碑自选箱", summary)
    }

    fun claimAllRewards() {
        if (isLockedDuringBattle()) return
        refreshDaily()
        val earned = StarportCatalog.claimAllAvailableRewards(_ui.value.save)
        val gifts = FreePacks.claim(earned.updatedSave)
        val summary = earned.copy(
            updatedSave = gifts.save,
            claimedCount = earned.claimedCount + gifts.packs.size,
            diamondGain = earned.diamondGain + gifts.diamonds,
            potionsGain = earned.potionsGain + gifts.potions,
        )
        val pending = StarportCatalog.claimableMilestoneStages(summary.updatedSave).size
        if (summary.claimedCount <= 0) {
            showToast(when {
                DailyForge.readyCount(_ui.value.save) > 0 -> "请到每日活跃改选技能补领"
                FreePacks.availability(earned.updatedSave).ready.isNotEmpty() -> gifts.message
                pending > 0 -> "请到荣誉殿堂选择宝藏券或碎片，另开 $pending 个十关自选箱"
                else -> "当前全部奖励均已领完"
            })
            return
        }
        updateSave { summary.updatedSave }
        val extra = if (pending > 0) " · 荣誉殿堂保留 $pending 个自选箱" else ""
        presentBatchClaimFeedback("★ 一键领取 ${summary.claimedCount} 项奖励$extra", summary, gifts)
    }

    private fun presentBatchClaimFeedback(
        title: String,
        s: StarportCatalog.BatchClaimSummary,
        gifts: FreePacks.Receipt? = null,
    ) {
        val visuals = buildList {
            if (gifts != null && gifts.packs.isNotEmpty()) {
                add(GachaPullResult("锻造石×${gifts.forgeStones}", 4, "art/chests/gear.png",
                    gifts.packs.joinToString(" · ") { it.title }))
            }
            if (s.treasureTicketGain > 0) {
                add(GachaPullResult("宝藏券 +${s.treasureTicketGain}", 5, "art/chests/skin.png", "前往先锋宝藏抽奖，未用券可保留"))
            }
            if (s.forgePointsGain > 0) {
                add(GachaPullResult("打造进度 +${s.forgePointsGain}", 4, "art/chests/gear.png", "解锁后可用于装备强化"))
            }
            s.activityWalls.firstOrNull()?.let { first ->
                val title = if (s.activityWalls.size == 1) first.name else "黄色城墙 ×${s.activityWalls.size}"
                val detail = if (s.activityCores > 0) "溢出转通用升星晶核 ×${s.activityCores}"
                    else s.activityWalls.joinToString(" · ") { it.name }
                add(GachaPullResult(title, 5, first.assetPath, detail))
            }
            if (s.activityGuns.isNotEmpty()) {
                val names = s.activityGuns.entries.joinToString(" · ") { (id, count) ->
                    "${StarportCatalog.cosmetics.firstOrNull { it.id == id }?.name} ×$count"
                }
                add(GachaPullResult("枪械碎片 ×${s.activityGuns.values.sum()}", 5, "art/chests/skin.png", names))
            }
            if (s.shardsGained > 0 && s.shardsCosmeticId != null) {
                val cos = StarportCatalog.cosmetics.firstOrNull { it.id == s.shardsCosmeticId }
                add(
                    GachaPullResult(
                        "${cos?.name ?: "收藏"}碎片×${s.shardsGained}",
                        5,
                        cos?.assetPath ?: "art/chests/skin.png",
                        RewardRules.shardProgress(s.updatedSave, s.shardsCosmeticId, 0),
                    )
                )
            }
            // Leave room for every currency on the ten-card receipt when a pack is included.
            val gemPreviewCount = (6 - size).coerceIn(0, 5)
            s.gemsGained.sortedByDescending { it.rarity }.take(gemPreviewCount).forEach { g ->
                add(
                    GachaPullResult(
                        "${AppColors.rarityName(g.rarity)}·${g.displayLabel}",
                        g.rarity,
                        "art/gems/r${g.rarity}.png",
                        "${g.slot.displayName} · ${g.fullName}",
                    )
                )
            }
            if (s.gemsGained.size > gemPreviewCount) {
                add(GachaPullResult("其余星核宝石×${s.gemsGained.size - gemPreviewCount}", 4, "art/chests/gem.png", "均已自动存入宝石背包"))
            }
            if (s.brilliantKeysGain > 0 || s.supplyKeysGain > 0) {
                add(
                    GachaPullResult(
                        buildList {
                            if (s.brilliantKeysGain > 0) add("璀璨钥匙×${s.brilliantKeysGain}")
                            if (s.supplyKeysGain > 0) add("普通钥匙×${s.supplyKeysGain}")
                        }.joinToString(" · "),
                        if (s.brilliantKeysGain > 0) 5 else 4,
                        "art/chests/gem.png",
                        "可在补给舱免费开箱",
                    )
                )
            }
            if (s.potionsGain > 0 || s.manualsGain > 0 || s.blueprintsGain > 0 || s.wallMaterialsGain > 0) {
                val parts = buildList {
                    if (s.potionsGain > 0) add("洗练水×${s.potionsGain}")
                    if (s.manualsGain > 0) add("手册×${s.manualsGain}")
                    if (s.blueprintsGain > 0) add("图纸×${s.blueprintsGain}")
                    if (s.wallMaterialsGain > 0) add("基建×${s.wallMaterialsGain}")
                }.joinToString(" · ")
                val receipt = fragmentSummary(s.skillFragmentsGained, prefix = "").ifEmpty { "养成素材已入库" }
                add(GachaPullResult(parts, 4, "art/chests/gear.png", receipt))
            }
            if (s.diamondGain > 0 || s.goldGain > 0) {
                val parts = buildList {
                    if (s.diamondGain > 0) add("💎+${String.format("%,d", s.diamondGain)}")
                    if (s.goldGain > 0) add("🪙+${String.format("%,d", s.goldGain)}")
                }.joinToString(" · ")
                add(GachaPullResult(parts, 4, "art/chests/skin.png", "资源已实时入账"))
            }
        }
        val maxR = maxOf(
            s.gemsGained.maxOfOrNull { it.rarity } ?: 3,
            if (s.shardsGained > 0 || s.brilliantKeysGain > 0 || s.activityWalls.isNotEmpty()) 5 else 3,
        )
        audioEngine.playSfx(if (maxR >= 5) StarportAudioEngine.SfxId.GACHA_LEGEND else StarportAudioEngine.SfxId.UPGRADE)
        if (s.gemsGained.isNotEmpty() || s.activityGuns.isNotEmpty() || s.milestoneCount > 0 || s.shardsGained > 0 || s.claimedCount >= 3) {
            _ui.value = _ui.value.copy(
                gachaResults = visuals.take(10),
                gachaBannerId = if (s.milestoneCount > 0 || s.shardsGained > 0) "skin" else "gem",
                gachaModalTitle = title,
                gachaAnimNonce = _ui.value.gachaAnimNonce + 1,
                gachaMaxRarity = maxR,
                modal = ModalKind.GACHA_RESULT,
            )
        } else {
            val brief = buildList {
                if (s.treasureTicketGain > 0) add("宝藏券 +${s.treasureTicketGain}")
                if (s.forgePointsGain > 0) add("打造进度 +${s.forgePointsGain}")
                if (s.goldGain > 0) add("🪙+${String.format("%,d", s.goldGain)}")
                if (s.diamondGain > 0) add("💎+${String.format("%,d", s.diamondGain)}")
                if (s.brilliantKeysGain > 0) add("🗝+${s.brilliantKeysGain}")
                if (s.potionsGain > 0) add("💧+${s.potionsGain}")
                if (gifts != null && gifts.forgeStones > 0) add("锻造石 +${gifts.forgeStones}")
            }.joinToString(" · ")
            showToast("$title：$brief")
        }
    }

    /** Launches pure-offline AI Wingman Dual-Lane Defense (1.48m wide MR sandtable, ZERO server needed!). */
    fun startAiWingmanBattle() {
        if (isLockedDuringBattle()) return
        val diff = _ui.value.coopDifficulty.coerceIn(1, 30)
        val stageId = (diff * 3).coerceIn(1, 100)
        val st = StarportCatalog.stageMap[stageId] ?: StarportCatalog.stages.first()
        dailyBattleId = 0
        val latest = _ui.value.save
        val bonuses = StarportCatalog.computeBonuses(latest)
        simulation.start(
            stageSpec = st,
            combatBonuses = bonuses,
            levels = latest.skillLevels,
            coop = true,
            commanderLv = latest.commanderLevel,
            battleMode = BattleModeConfig(SortieMode.CAMPAIGN),
        )
        simulation.allyAiTakeover = true
        _ui.value = _ui.value.copy(
            appMode = AppMode.COOP_BATTLE,
            activeBattleMode = SortieMode.CAMPAIGN,
            activePractice = false,
            battlePayout = null,
            matchingActive = false,
            briefOpenInBattle = false,
            modal = ModalKind.NONE,
            battle = simulation.snapshot(0),
        )
        showToast("🤖 AI 战友双防线演练开启（难度 $diff 阶 · 离线双人宽屏）")
    }

    // ── Network: 2P Co-op & Global Leaderboards ──
    fun setRoomCodeInput(code: String) { _ui.value = _ui.value.copy(roomCodeInput = code.take(6).uppercase(), roomErrorText = "") }
    fun setCoopDifficulty(diff: Int) { _ui.value = _ui.value.copy(coopDifficulty = diff.coerceIn(1, 30)) }

    fun createCoopRoom() {
        val cur = _ui.value
        scope.launch {
            val res = client.createCoopRoom(cur.save.serverUrl, cur.save.authToken, cur.save.nickname, cur.power, cur.coopDifficulty)
            if (res.ok && res.room != null) {
                _ui.value = _ui.value.copy(coopRoom = res.room, roomErrorText = "")
                showToast(res.message)
            } else {
                _ui.value = _ui.value.copy(roomErrorText = res.message)
            }
        }
    }

    fun joinCoopRoom() {
        val cur = _ui.value
        scope.launch {
            val res = client.joinCoopRoom(cur.save.serverUrl, cur.save.authToken, cur.roomCodeInput, cur.save.nickname, cur.power)
            if (res.ok && res.room != null) {
                _ui.value = _ui.value.copy(coopRoom = res.room, roomErrorText = "")
                showToast(res.message)
            } else {
                _ui.value = _ui.value.copy(roomErrorText = res.message)
            }
        }
    }

    fun toggleRoomReady() {
        val room = _ui.value.coopRoom ?: return
        _ui.value = _ui.value.copy(coopRoom = room.copy(hostReady = !room.hostReady, statusText = if (!room.hostReady) "双方已就绪，可立即开战！" else "等待房主确认就绪"))
    }

    fun requestLeaveRoom() {
        val room = _ui.value.coopRoom ?: return
        if (room.hostReady) openModal(ModalKind.LEAVE_ROOM_CONFIRM)
        else _ui.value = _ui.value.copy(coopRoom = null)
    }

    fun confirmLeaveRoom() {
        _ui.value = _ui.value.copy(coopRoom = null, modal = ModalKind.NONE)
        showToast("已退出协防房间")
    }

    fun startQuickMatch() {
        _ui.value = _ui.value.copy(matchingActive = true)
    }

    fun cancelQuickMatch() {
        _ui.value = _ui.value.copy(matchingActive = false)
    }

    fun loadLeaderboard(boardId: String) {
        _ui.value = _ui.value.copy(activeLeaderboardId = boardId)
        if (BuildConfig.OFFLINE_ONLY) return
        val cur = _ui.value
        scope.launch {
            val (live, list) = client.fetchLeaderboard(cur.save.serverUrl, boardId, cur.save.nickname, cur.power)
            _ui.value = _ui.value.copy(leaderboardEntries = list, leaderboardLive = live)
        }
    }

    // ── Settings ──
    fun saveSettings(
        nickname: String,
        serverUrl: String,
        safeMerge: Boolean,
        refineGuard: Boolean,
        haptics: Boolean,
        bgmOn: Boolean = _ui.value.save.bgmEnabled,
        sfxOn: Boolean = _ui.value.save.sfxEnabled,
        bgmVol: Float = _ui.value.save.bgmVolume,
        sfxVol: Float = _ui.value.save.sfxVolume,
    ) {
        updateSave {
            it.copy(
                nickname = nickname.trim().ifEmpty { "开普勒先锋-07" },
                serverUrl = serverUrl.trim().ifEmpty { "http://127.0.0.1:8787" },
                safeMergeSkipLocked = safeMerge,
                refineCoreGuard = refineGuard,
                hapticsEnabled = haptics,
                bgmEnabled = bgmOn,
                sfxEnabled = sfxOn,
                bgmVolume = bgmVol.coerceIn(0f, 1f),
                sfxVolume = sfxVol.coerceIn(0f, 1f),
            )
        }
        audioEngine.syncConfig(bgmOn, sfxOn, bgmVol, sfxVol)
        audioEngine.playSfx(StarportAudioEngine.SfxId.UI_CLICK)
        closeModal()
        refreshCloudStatus()
        showToast(if (BuildConfig.OFFLINE_ONLY) "✓ 偏好与音频设置已写入本地双备份存档" else "设置已保存并尝试连接云端")
    }

    /** Test-account switching is disabled for release; players always use the single starter save. */
    fun switchLocalProfile(target: LocalProfile) {
        return
    }

    /** QA stage-unlock shortcut is disabled for release. */
    fun unlockAllStagesForTesting() {
        return
    }

    // ── Battle Lifecycle (All 5 Modes + Offline AI Wingman) ──
    fun startBattle(coop: Boolean, overrideMode: SortieMode? = null) {
        if (_ui.value.lobbyModalOpen) return
        if (_ui.value.appMode != AppMode.LOBBY && _ui.value.battle.overlay != BattleOverlay.RESULT) {
            showToast("⚔ 战斗进行中，无法切换关卡")
            return
        }
        val s = applyStaminaRegen(_ui.value.save)
        val mode = if (coop) SortieMode.CAMPAIGN else (overrideMode ?: _ui.value.sortieMode)
        val route = SortieRoute.select(s, mode, _ui.value.practice, _ui.value.rescueDifficulty)
        val targetStageId = route.stage
        val st = StarportCatalog.stageMap[targetStageId] ?: StarportCatalog.stages.first()
        if (!coop) {
            when (mode) {
                SortieMode.CAMPAIGN -> {
                    if (!StarportCatalog.isStageUnlocked(s, st.id)) {
                        showToast("🔒 请先通关第 ${st.id - 1} 关解锁")
                        return
                    }
                    if (!BuildConfig.OFFLINE_ONLY) {
                        if (s.stamina < 5) {
                            showToast("体力不足（需 5 点，点顶部体力条可星钻补给）")
                            return
                        }
                        updateSave { it.copy(stamina = (it.stamina - 5).coerceAtLeast(0)) }
                    }
                }
                SortieMode.ELITE -> {
                    if (!GlobalRescue.canChallengeElite(s, targetStageId)) {
                        showToast("请先通关对应主线普通难度")
                        return
                    }
                }
                SortieMode.RESCUE -> {
                    if (!GlobalRescue.unlocked(s, route.tier)) {
                        showToast("请先通关主线第 $targetStageId 关精英难度")
                        return
                    }
                }
                SortieMode.TRIAL -> {
                    if (!BuildConfig.OFFLINE_ONLY) {
                        if (s.trialRunsLeft <= 0) {
                            showToast("今日元素试炼次数已用完（每日 2 次）")
                            return
                        }
                        updateSave { it.copy(trialRunsLeft = it.trialRunsLeft - 1) }
                    }
                }
                SortieMode.FOG_MAZE -> {
                    // A result-screen retry bypasses interactMazeNode. Recheck before opening any battle.
                    FogMazeRules.battleBlockReason(s, _ui.value.selectedMazeNodeId)?.let { reason ->
                        if (_ui.value.battle.overlay == BattleOverlay.RESULT) returnHomeFromResult()
                        showToast(reason)
                        return
                    }
                }
                SortieMode.ENDLESS -> Unit
            }
        }
        dailyBattleId = 0
        if (!coop) {
            updateSave { DailyForge.beginBattle(it, mode, targetStageId) }
            dailyBattleId = _ui.value.save.dailyForge.battleId
        }
        val latest = _ui.value.save
        val bonuses = StarportCatalog.computeBonuses(latest)
        val battleCfg = BattleModeConfig(
            mode = mode,
            trialElement = if (mode == SortieMode.TRIAL) _ui.value.selectedTrialElement else null,
            startingHpRatio = if (mode == SortieMode.FOG_MAZE) latest.mazeHpRatio else 1.0f,
            mazeRelicAtkBonus = if (mode == SortieMode.FOG_MAZE) latest.mazeRelicAtkBonus else 0f,
            draftMode = if (mode == SortieMode.FOG_MAZE) DraftMode.SPECIAL_4_2 else DraftMode.MAINLINE_3_1,
        )
        simulation.start(
            stageSpec = st,
            combatBonuses = bonuses,
            levels = latest.skillLevels,
            coop = coop,
            commanderLv = latest.commanderLevel,
            battleMode = battleCfg,
        )
        if (coop && BuildConfig.OFFLINE_ONLY) simulation.allyAiTakeover = true
        _ui.value = _ui.value.copy(
            appMode = if (coop) AppMode.COOP_BATTLE else AppMode.BATTLE,
            activeBattleMode = mode,
            activePractice = route.practice,
            activeMazeNodeId = _ui.value.selectedMazeNodeId.takeIf { mode == SortieMode.FOG_MAZE },
            battlePayout = null,
            matchingActive = false,
            briefOpenInBattle = false,
            modal = ModalKind.NONE,
            battle = simulation.snapshot(if (BuildConfig.OFFLINE_ONLY) 0 else _ui.value.rttMs),
        )
    }

    // A gaze event can arrive after a new overlay has replaced the last HUD snapshot.
    // Require both the visible panel and the live simulation to own the action.
    private fun acceptsBattleAction(expected: BattleOverlay): Boolean {
        val state = _ui.value
        return state.appMode != AppMode.LOBBY && !state.briefOpenInBattle &&
            state.battle.overlay == expected && simulation.overlay == expected
    }

    fun setBriefInBattle(open: Boolean) {
        val cur = _ui.value
        if (cur.appMode == AppMode.LOBBY || cur.briefOpenInBattle == open) return
        if (open && !acceptsBattleAction(BattleOverlay.NONE)) return
        audioEngine.playSfx(StarportAudioEngine.SfxId.UI_CLICK)
        _ui.value = cur.copy(briefOpenInBattle = open, modal = ModalKind.NONE)
    }

    fun hoverDraftCard(index: Int, shown: List<DraftOption>) {
        if (!acceptsBattleAction(BattleOverlay.DRAFT) || simulation.draftOptions !== shown ||
            index !in shown.indices) return
        simulation.hoverDraftIndex = index
        publishBattleSnapshot()
    }

    fun pickDraftCard(index: Int, shown: List<DraftOption>) {
        if (!acceptsBattleAction(BattleOverlay.DRAFT) || !simulation.pickDraft(index, shown)) return
        audioEngine.playSfx(StarportAudioEngine.SfxId.UPGRADE)
        publishBattleSnapshot()
    }

    fun refreshDraftCards(shown: List<DraftOption>) {
        if (!acceptsBattleAction(BattleOverlay.DRAFT) || simulation.draftOptions !== shown) return
        audioEngine.playSfx(StarportAudioEngine.SfxId.UI_CLICK)
        if (!simulation.refreshDraft(shown)) showToast("本局免费刷新已用完")
        publishBattleSnapshot()
    }

    fun claimAirdrop(shown: List<DraftOption>) {
        if (!acceptsBattleAction(BattleOverlay.AIRDROP) || simulation.airdropRewards !== shown) return
        audioEngine.playSfx(StarportAudioEngine.SfxId.GACHA_LEGEND)
        simulation.claimAirdrop()
        publishBattleSnapshot()
    }

    fun openPendingSupplyPod() {
        if (acceptsBattleAction(BattleOverlay.NONE) && simulation.openPendingSupplyPod()) publishBattleSnapshot()
    }

    fun toggleSpeed() {
        if (!acceptsBattleAction(BattleOverlay.NONE)) return
        simulation.toggleSpeed()
        publishBattleSnapshot()
    }

    fun summonMech() {
        if (BuildConfig.OFFLINE_ONLY || !acceptsBattleAction(BattleOverlay.NONE)) return
        if (!simulation.summonMech()) showToast("机甲能量尚未充满")
        publishBattleSnapshot()
    }

    fun pauseBattle() {
        if (!acceptsBattleAction(BattleOverlay.NONE)) return
        simulation.pauseBattle()
        publishBattleSnapshot()
    }

    fun resumeBattle() {
        if (!acceptsBattleAction(BattleOverlay.PAUSED)) return
        simulation.resumeBattle()
        publishBattleSnapshot()
    }

    fun requestRetreat() {
        if (!acceptsBattleAction(BattleOverlay.PAUSED)) return
        simulation.requestRetreatConfirm()
        publishBattleSnapshot()
    }

    fun cancelRetreat() {
        if (!acceptsBattleAction(BattleOverlay.RETREAT_CONFIRM)) return
        simulation.cancelRetreatConfirm()
        publishBattleSnapshot()
    }

    fun confirmRetreat() {
        if (!acceptsBattleAction(BattleOverlay.RETREAT_CONFIRM)) return
        if (dailyBattleId > 0L) updateSave { DailyForge.retreat(it) }
        dailyBattleId = 0L
        audioEngine.playSfx(StarportAudioEngine.SfxId.UI_CLICK)
        simulation.stopToLobby()
        audioEngine.setBgmDucked(false)
        audioEngine.setBgmTrack(StarportAudioEngine.BgmTrack.LOBBY)
        _ui.value = _ui.value.copy(appMode = AppMode.LOBBY, briefOpenInBattle = false)
        showToast("已撤退返回星港指挥台")
    }

    fun returnHomeFromResult() {
        if (!acceptsBattleAction(BattleOverlay.RESULT)) return
        audioEngine.playSfx(StarportAudioEngine.SfxId.UI_CLICK)
        simulation.stopToLobby()
        audioEngine.setBgmDucked(false)
        audioEngine.setBgmTrack(StarportAudioEngine.BgmTrack.LOBBY)
        _ui.value = _ui.value.copy(appMode = AppMode.LOBBY, briefOpenInBattle = false)
    }

    fun sendCoopSignal(sig: String) {
        if (!acceptsBattleAction(BattleOverlay.NONE)) return
        simulation.sendCoopSignal(sig)
    }

    fun toggleAllyAiDemo() {
        if (!acceptsBattleAction(BattleOverlay.NONE)) return
        simulation.allyAiTakeover = !simulation.allyAiTakeover
        publishBattleSnapshot()
    }

    private fun settleRescue(summary: BattleResultSummary, battleId: Long) {
        var receipt = GlobalRescue.Receipt(_ui.value.save)
        updateSave { cur ->
            receipt = GlobalRescue.finish(cur, battleId, summary, _ui.value.activePractice)
            receipt.save.copy(
                totalKills = cur.totalKills + summary.kills,
                battlesPlayed = cur.battlesPlayed + 1,
            )
        }
        val detail = buildList {
            receipt.gearLabel?.let { add(it) }
            if (receipt.stones > 0) add("锻造石×${receipt.stones}")
            if (receipt.gems.isNotEmpty()) {
                add(receipt.gems.joinToString(" / ") { AppColors.rarityName(it.rarity) + "宝石" })
            } else {
                add("通关后获得救援奖励")
            }
            add("今日活跃 ${receipt.save.dailyForge.activity}/100")
        }.joinToString(" · ")
        _ui.value = _ui.value.copy(battlePayout = BattlePayout(
            diamonds = 0, potions = 0, gems = receipt.gems.size, details = detail,
            skillFragments = receipt.fragments,
        ))
        publishBattleSnapshot()
    }

    private fun handleBattleFinished(summary: BattleResultSummary) {
        val battleId = dailyBattleId
        if (!summary.isCoop && battleId <= 0L) return
        dailyBattleId = 0L
        val seen = simulation.encounteredEnemyIds.toSet()
        if (seen.any { it !in _ui.value.save.encounteredEnemyIds }) {
            updateSave { it.copy(encounteredEnemyIds = it.encounteredEnemyIds + seen) }
        }
        audioEngine.setBgmDucked(true)
        audioEngine.playSfx(if (summary.victory) StarportAudioEngine.SfxId.VICTORY else StarportAudioEngine.SfxId.DEFEAT)
        val s = _ui.value.save
        val stageId = simulation.stage.id
        val mode = _ui.value.activeBattleMode
        if (mode == SortieMode.RESCUE) {
            settleRescue(summary, battleId)
            return
        }
        val isFirstClear = summary.victory && !summary.isCoop && mode == SortieMode.CAMPAIGN && (stageId !in s.claimedFirstClearStages)
        var newlyUnlockedNames = emptyList<String>()
        var updatedLv = s.commanderLevel
        val tier = minOf(StarportCatalog.sideModeTier(s), (stageId - 1) / 10 + 1)
        val trainingFinish = simulation.trainingSettlement
        val repeatWin = mode == SortieMode.CAMPAIGN && summary.victory && !summary.isCoop && !isFirstClear
        val forgeStones = if (isFirstClear || repeatWin) RewardRules.campaignForgeStones(stageId, isFirstClear) else 0
        val dropRarity = when {
            trainingFinish -> 1
            mode == SortieMode.ELITE && summary.victory ->
                RewardRules.eliteGem(tier, stageId !in s.eliteClearedStages, Random.nextFloat())
            mode == SortieMode.ENDLESS && summary.reachedWave >= 5 ->
                RewardRules.endlessGem(tier, summary.reachedWave, Random.nextFloat())
            summary.victory -> RewardRules.stageGem(stageId, isFirstClear, Random.nextFloat())
            else -> 1
        }
        val battleDroppedGems = (0 until summary.rewardGems).map {
            StarportCatalog.rollGem(if (it == 0) dropRarity else (dropRarity - 1).coerceAtLeast(1))
        }
        val firstClearGem = if (isFirstClear) {
            val fcRar = when {
                stageId >= 70 -> 5
                stageId >= 25 -> 4
                stageId >= 5 -> 3
                else -> 2
            }
            StarportCatalog.rollGem(fcRar)
        } else null
        val trialElement = if (mode == SortieMode.TRIAL && summary.victory) {
            simulation.modeConfig.trialElement ?: _ui.value.selectedTrialElement
        } else null
        val trial = trialElement?.let { RewardRules.trial(it, tier) }
        val extraManuals = trial?.manuals ?: if (summary.victory) RewardRules.victoryManuals(tier) else 1
        // This settlement can also level up the commander. Use the prior unlocks for its drops.
        val fragments = SkillFragmentDrops.roll(s, extraManuals, trialElement, dropTier = tier)
        var receipt = GlobalRescue.Receipt(s)
        updateSave { cur ->
            val starsMap = cur.stageStars.toMutableMap()
            if (summary.victory && !summary.isCoop && mode == SortieMode.CAMPAIGN) {
                starsMap[stageId] = maxOf(starsMap[stageId] ?: 0, summary.stars)
            }
            val newKills = cur.totalKills + summary.kills
            // Stepped Commander Leveling: calibrated for 1,500-kill runs (1 level per victory or per 1,500 kills, max +1/run so skills unlock progressively!)
            val clearBonusLevels = if (summary.victory && mode != SortieMode.ENDLESS) 1 else 0
            val killMilestoneLv = 1 + (newKills / 1500)
            val newLv = maxOf(cur.commanderLevel + clearBonusLevels, killMilestoneLv)
                .coerceAtMost(cur.commanderLevel + 1)
                .coerceAtMost(100)
            updatedLv = newLv
            if (newLv > cur.commanderLevel) {
                newlyUnlockedNames = StarportCatalog.skills
                    .filter { it.unlockLevel in (cur.commanderLevel + 1)..newLv }
                    .map { it.name }
            }
            val firstClearDiamonds = if (isFirstClear) RewardRules.firstClearDiamonds(stageId) else 0
            val firstClearKey = if (isFirstClear && stageId % 5 == 0) 1 else 0
            val extraWallMat = (if (summary.victory) 4 + tier / 2 else 1) + if (isFirstClear) 6 else 0
            val extraBlueprints = (if (summary.victory) RewardRules.campaignVictoryBlueprints(tier) else 1) +
                (if (mode == SortieMode.ELITE && summary.victory) 4 + tier / 2 else 0) +
                (if (mode == SortieMode.ENDLESS && !trainingFinish) (summary.reachedWave / 2).coerceAtLeast(2) else 0)
            val extraPotions = (if (mode == SortieMode.FOG_MAZE && summary.victory && _ui.value.activeMazeNodeId == "boss") RewardRules.mazeBossBonusPotions(tier) else 0) +
                if (mode == SortieMode.ELITE && summary.victory) RewardRules.eliteBonusPotions(tier) else 0
            val nextMazeCleared = if (mode == SortieMode.FOG_MAZE && summary.victory && _ui.value.activeMazeNodeId != null) {
                cur.mazeClearedNodes + _ui.value.activeMazeNodeId!!
            } else cur.mazeClearedNodes
            val nextMazeCoins = cur.mazeCoins + if (mode == SortieMode.FOG_MAZE && summary.victory) RewardRules.MAZE_COINS else 0
            val wonMazeElite = mode == SortieMode.FOG_MAZE && summary.victory &&
                StarportCatalog.fogMazeNodes.any { it.id == _ui.value.activeMazeNodeId && it.kind == "elite" }
            val nextMazeHp = if (mode == SortieMode.FOG_MAZE) (summary.hpPercent / 100f).coerceIn(0.20f, 1.0f) else cur.mazeHpRatio
            val nextEndlessBest = if (mode == SortieMode.ENDLESS && !trainingFinish) maxOf(cur.endlessBestWave, summary.reachedWave) else cur.endlessBestWave
            receipt = GlobalRescue.finish(cur, battleId, summary, _ui.value.activePractice)
            val daily = receipt.save
            daily.copy(
                commanderLevel = newLv,
                gold = cur.gold + summary.rewardGold,
                diamonds = cur.diamonds + firstClearDiamonds +
                    (if (repeatWin) RewardRules.repeatDiamonds(tier, summary.stars) else summary.rewardDiamonds),
                potions = cur.potions + extraPotions + (trial?.potions ?: 0) +
                    (if (repeatWin) RewardRules.repeatStones(tier) else summary.rewardPotions),
                forgeStones = (daily.forgeStones.toLong() + forgeStones).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                blueprints = cur.blueprints + extraBlueprints,
                manuals = cur.manuals + extraManuals,
                skillFragments = SkillFragmentDrops.add(cur.skillFragments, fragments),
                wallMaterials = cur.wallMaterials + extraWallMat,
                brilliantKeys = cur.brilliantKeys + firstClearKey,
                gemBag = cur.gemBag + battleDroppedGems + listOfNotNull(firstClearGem),
                totalKills = newKills,
                battlesPlayed = cur.battlesPlayed + 1,
                stageStars = starsMap,
                claimedFirstClearStages = if (isFirstClear) cur.claimedFirstClearStages + stageId else cur.claimedFirstClearStages,
                quickPatrolLeft = if (isFirstClear) 3 else daily.quickPatrolLeft,
                mazeCoins = nextMazeCoins,
                mazeEliteTier = if (wonMazeElite) tier else cur.mazeEliteTier,
                mazeHpRatio = nextMazeHp,
                mazeClearedNodes = nextMazeCleared,
                endlessBestWave = nextEndlessBest,
            )
        }
        val note = when {
            trainingFinish -> "练习已结算，领取基础材料"
            newlyUnlockedNames.isNotEmpty() -> "★ 指挥官 Lv.$updatedLv！解锁局内新技能：${newlyUnlockedNames.joinToString(" / ")}"
            isFirstClear -> "★ 第 $stageId 关首通！额外奖 💎+${RewardRules.firstClearDiamonds(stageId)}${if (stageId % 5 == 0) " · 璀璨钥匙×1" else ""} · 实装宝石入袋！"
            trial != null -> "★ 元素试炼通关 · 技能手册 +${trial.manuals} · 额外洗练水 +${trial.potions}"
            mode == SortieMode.ENDLESS -> "★ 无尽防线抵达第 ${summary.reachedWave} 波（历史最高 ${_ui.value.save.endlessBestWave} 波）"
            else -> null
        }
        if (note != null) showToast(note)
        val credited = _ui.value.save
        val details = buildList {
            receipt.opened?.let { add("解锁环球救援 · 难度 $it") }
            if (!summary.isCoop) add("今日活跃 ${credited.dailyForge.activity}/100")
            add("图纸×${credited.blueprints - s.blueprints}")
            add("手册×${credited.manuals - s.manuals}")
            add("基建×${credited.wallMaterials - s.wallMaterials}")
            if (credited.forgeStones > s.forgeStones) add("锻造石×${credited.forgeStones - s.forgeStones}")
            if (credited.brilliantKeys > s.brilliantKeys) add("璀璨钥匙×${credited.brilliantKeys - s.brilliantKeys}")
            if (credited.mazeCoins > s.mazeCoins) add("迷宫币×${credited.mazeCoins - s.mazeCoins}")
        }.joinToString(" · ")
        _ui.value = _ui.value.copy(
            activeMazeNodeId = null,
            rescueDifficulty = receipt.opened ?: _ui.value.rescueDifficulty,
            lastSortieHint = if (mode != SortieMode.CAMPAIGN || summary.isCoop) _ui.value.lastSortieHint else when {
                summary.victory -> null
                stageId in 96..99 || stageId in 146..150 -> "第${stageId}关 · 重伤可减半回血，感电或重伤能阻止回盾"
                summary.reachedWave >= 15 -> "第${stageId}关 · 试炼补主力技能，检查首领增伤和已装宝石"
                else -> "第${stageId}关 · 用环球救援补装备，优先强化薄弱防线"
            },
            battlePayout = BattlePayout(
                diamonds = credited.diamonds - s.diamonds,
                potions = credited.potions - s.potions,
                gems = credited.gemBag.size - s.gemBag.size,
                details = details,
                skillFragments = fragments,
            ),
        )
        publishBattleSnapshot()
        if (!BuildConfig.OFFLINE_ONLY && _ui.value.onlineConnected && s.authToken.isNotBlank()) {
            scope.launch {
                val accepted = client.reportBattle(s.serverUrl, s.authToken, stageId, _ui.value.power, summary)
                if (accepted) {
                    val b = _ui.value.battle
                    _ui.value = _ui.value.copy(battle = b.copy(result = b.result?.copy(serverValidated = true)))
                }
            }
        }
    }
}

/**
 * Process-scoped authoritative [StarportViewModel] holder so PICO OS Stage/Activity re-mounts
 * NEVER spawn a split-brain second ViewModel leaving an orphaned Lobby Console on screen!
 */
object StarportViewModelHolder {
    @Volatile
    private var instance: StarportViewModel? = null

    fun obtain(context: Context): StarportViewModel =
        instance ?: synchronized(this) {
            instance ?: StarportViewModel(context.applicationContext).also { instance = it }
        }
}
