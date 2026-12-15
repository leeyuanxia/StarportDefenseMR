package com.starport.defense.mr.data

import android.content.Context
import com.starport.defense.mr.domain.catalog.CollectionCopies
import com.starport.defense.mr.domain.catalog.TreasureDraw
import com.starport.defense.mr.domain.catalog.GemInventory
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.StarportCosmeticsCatalog
import com.starport.defense.mr.domain.catalog.StarportGemData
import com.starport.defense.mr.domain.engine.GearForging
import com.starport.defense.mr.domain.engine.RewardRules
import com.starport.defense.mr.domain.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Atomic dual-backup persistent local save store for standalone 150-stage offline play:
 * Writes `save_primary.json.tmp` -> atomically replaces `save_primary.json` -> mirrors `save_backup.json` + SharedPreferences,
 * automatically recovering from backup if primary file is ever interrupted by power loss.
 */
class LocalSaveStore(context: Context, val profile: LocalProfile = LocalProfile.MAIN) {
    private val appCtx = context.applicationContext
    private val prefs = appCtx.getSharedPreferences(profile.prefsName, Context.MODE_PRIVATE)
    private val primaryFile: File get() = profile.primary(appCtx.filesDir)
    private val backupFile: File get() = profile.backup(appCtx.filesDir)
    private val tempFile: File get() = profile.temp(appCtx.filesDir)

    fun load(): PlayerSaveState = readSaved() ?: profile.initial(null)

    fun readSaved(): PlayerSaveState? {
        val candidates = listOf(
            { if (primaryFile.exists()) primaryFile.readText(Charsets.UTF_8) else null },
            { if (backupFile.exists()) backupFile.readText(Charsets.UTF_8) else null },
            { prefs.getString("save_json", null) },
        )
        for (reader in candidates) {
            val raw = runCatching { reader() }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val parsed = runCatching { fromJson(JSONObject(raw)) }.getOrNull()
                if (parsed != null) return profile.restoreSaved(parsed)
            }
        }
        return null
    }

    fun save(state: PlayerSaveState) {
        val text = toJson(state).toString()
        runCatching {
            if (primaryFile.exists()) {
                primaryFile.copyTo(backupFile, overwrite = true)
            }
            tempFile.writeText(text, Charsets.UTF_8)
            if (!tempFile.renameTo(primaryFile)) {
                primaryFile.writeText(text, Charsets.UTF_8)
                tempFile.delete()
            }
            if (!backupFile.exists()) {
                backupFile.writeText(text, Charsets.UTF_8)
            }
        }
        prefs.edit().putString("save_json", text).apply()
    }

    fun reset(): PlayerSaveState {
        runCatching { primaryFile.delete(); backupFile.delete(); tempFile.delete() }
        prefs.edit().remove("save_json").apply()
        return profile.initial(null).also(::save)
    }

    fun toJson(s: PlayerSaveState): JSONObject = PlayerSaveCodec.toJson(s)
    fun fromJson(o: JSONObject): PlayerSaveState = PlayerSaveCodec.fromJson(o)
}

/** Shared local/cloud payload, independent of Android storage and Context. */
internal object PlayerSaveCodec {
    fun toJson(s: PlayerSaveState): JSONObject = JSONObject().apply {
        put("nickname", s.nickname)
        put("commanderLevel", s.commanderLevel)
        put("userId", s.userId)
        put("authToken", s.authToken)
        put("serverUrl", s.serverUrl)
        put("saveVersion", s.saveVersion)
        put("stamina", s.stamina)
        put("maxStamina", s.maxStamina)
        put("lastStaminaEpochSec", s.lastStaminaEpochSec)
        put("staminaBuyLeft", s.staminaBuyLeft)
        put("gold", s.gold)
        put("diamonds", s.diamonds)
        put("potions", s.potions)
        put("blueprints", s.blueprints)
        put("manuals", s.manuals)
        put("wallMaterials", s.wallMaterials)
        put("supplyKeys", s.supplyKeys)
        put("brilliantKeys", s.brilliantKeys)
        put("mergeableBagGems", s.gemBag.size)
        put("gemBag", JSONArray().apply {
            s.gemBag.forEach { g ->
                put(JSONObject().apply {
                    put("uid", g.uid)
                    put("slot", g.slot.id)
                    put("rarity", g.rarity)
                    put("affixKey", g.affixKey)
                    put("shortLabel", g.shortLabel)
                    put("fullName", g.fullName)
                    put("value", g.value.toDouble())
                    put("secondaryValue", g.secondaryValue.toDouble())
                    put("isCore", g.isCore)
                    put("rollTier", g.rollTier.name)
                    put("locked", g.locked)
                })
            }
        })
        put("wallLevel", s.wallLevel)
        put("wallTechs", JSONArray(s.wallTechs.toList()))
        put("wallMechLevels", JSONObject().apply { s.wallMechLevels.forEach { (k, v) -> put(k, v) } })
        put("wallSkinId", s.wallSkinId)
        put("activeWallId", s.activeWallId)
        put("additionalWallIds", JSONArray(s.additionalWallIds))
        put("stageStars", JSONObject().apply { s.stageStars.forEach { (k, v) -> put(k.toString(), v) } })
        put("claimedFirstClearStages", JSONArray(s.claimedFirstClearStages.toList()))
        put("claimedChapterChests", JSONArray(s.claimedChapterChests.toList()))
        put("claimedMilestoneChests", JSONArray(s.claimedMilestoneChests.toList()))
        put("selectedStageId", s.selectedStageId)
        put("activePreset", s.activePreset)
        put("skillLevels", JSONObject().apply { s.skillLevels.forEach { (k, v) -> put(k, v) } })
        put("skillFragments", JSONObject().apply { s.skillFragments.forEach { (k, v) -> put(k, v) } })
        put("equipSlots", JSONObject().apply {
            s.equipSlots.forEach { (slot, st) ->
                put(slot.id, JSONObject().put("level", st.level).put("rarity", st.rarity).put("tier", st.tier))
            }
        })
        put("forgeStones", s.forgeStones)
        put("stageStoneRewardsV2", true)
        put("mazeEliteTier", s.mazeEliteTier)
        put("freePackDays", JSONObject().apply {
            s.freePackDays.forEach { (pack, day) -> put(pack.name, day) }
        })
        put("spareGear", JSONObject().apply {
            s.spareGear.forEach { (slot, stock) ->
                put(slot.id, JSONObject().apply { stock.forEach { (tier, count) -> put(tier.toString(), count) } })
            }
        })
        put("rescueCleared", JSONArray(s.rescueCleared.toList()))
        put("eliteClearedStages", JSONArray(s.eliteClearedStages.toList()))
        put("gemPresets", JSONArray().apply {
            s.gemPresets.forEach { preset ->
                put(JSONObject().apply {
                    preset.forEach { (slot, list) ->
                        put(slot.id, JSONArray().apply {
                            list.forEach { g ->
                                put(JSONObject().apply {
                                    put("uid", g.uid)
                                    put("colIndex", g.colIndex)
                                    put("rarity", g.rarity)
                                    put("affixKey", g.affixKey)
                                    put("shortLabel", g.shortLabel)
                                    put("fullName", g.fullName)
                                    put("value", g.value.toDouble())
                                    put("secondaryValue", g.secondaryValue.toDouble())
                                    put("isCore", g.isCore)
                                    put("rollTier", g.rollTier.name)
                                    put("locked", g.locked)
                                })
                            }
                        })
                    }
                })
            }
        })
        put("commanderSkinId", s.commanderSkinId)
        put("gunSkinId", s.gunSkinId)
        put("coreSkinId", s.coreSkinId)
        put("equippedCoreGroups", JSONArray().apply {
            s.equippedCoreGroups.forEach { g ->
                put(JSONObject().apply {
                    put("skillId", g.skillId)
                    put("regularIds", JSONArray(g.regularIds))
                })
            }
        })
        put("equippedPrismaticCoreIds", JSONArray(s.equippedPrismaticCoreIds))
        put("equippedSkinGroups", JSONArray().apply {
            s.equippedSkinGroups.forEach { g ->
                put(JSONObject().apply {
                    put("skillId", g.skillId)
                    put("regularIds", JSONArray(g.regularIds))
                })
            }
        })
        put("equippedPrismaticSkinIds", JSONArray(s.equippedPrismaticSkinIds))
        put("mercLeftId", s.mercLeftId)
        put("mercRightId", s.mercRightId)
        put("mechId", s.mechId)
        put("equippedMechs", JSONArray(s.equippedMechs))
        put("equippedChipSet", s.equippedChipSet)
        put("gunResearchLevel", s.gunResearchLevel)
        put("mercAdvanceLevels", JSONObject().apply { s.mercAdvanceLevels.forEach { (k, v) -> put(k, v) } })
        put("starterCollectionGranted", s.starterCollectionGranted)
        put("rookieDawnGift", s.rookieDawnGift)
        put("cosmeticStars", JSONObject().apply { s.cosmeticStars.forEach { (k, v) -> put(k, v) } })
        put("cosmeticShards", JSONObject().apply { s.cosmeticShards.forEach { (k, v) -> put(k, v) } })
        put("pityLegendary", s.pityLegendary)
        put("pityMythic", s.pityMythic)
        put("chestPity", JSONObject().apply {
            s.chestPity.forEach { (id, pair) -> put(id, JSONArray().put(pair.first).put(pair.second)) }
        })
        put("patrolStartEpochSec", s.patrolStartEpochSec)
        put("patrolClaimedCycleSec", s.patrolClaimedCycleSec)
        put("quickPatrolLeft", s.quickPatrolLeft)
        put("dailyForge", DailyForgeCodec.encode(s.dailyForge))
        put("encounteredEnemyIds", JSONArray(s.encounteredEnemyIds.toList()))
        put("claimedCodexIds", JSONArray(s.claimedCodexIds.toList()))
        put("claimedTaskIds", JSONArray(s.claimedTaskIds.toList()))
        put("battlesPlayed", s.battlesPlayed)
        put("chestsOpened", s.chestsOpened)
        put("skinDrawProgress", s.skinDrawProgress)
        put("mercChoiceShards", s.mercChoiceShards)
        put("cosmeticCopies", JSONObject(s.cosmeticCopies))
        put("universalStarCores", s.universalStarCores)
        put("treasureTickets", s.treasureTickets)
        put("treasurePity", s.treasurePity)
        put("redCrystals", s.redCrystals)
        put("totalKills", s.totalKills)
        put("endlessBestWave", s.endlessBestWave)
        put("eliteRunsLeft", s.eliteRunsLeft)
        put("trialRunsLeft", s.trialRunsLeft)
        put("mazeCoins", s.mazeCoins)
        put("mazeHpRatio", s.mazeHpRatio.toDouble())
        put("mazeRelicAtkBonus", s.mazeRelicAtkBonus.toDouble())
        put("mazeClearedNodes", JSONArray(s.mazeClearedNodes.toList()))
        put("safeMergeSkipLocked", s.safeMergeSkipLocked)
        put("refineCoreGuard", s.refineCoreGuard)
        put("hapticsEnabled", s.hapticsEnabled)
        put("bgmEnabled", s.bgmEnabled)
        put("sfxEnabled", s.sfxEnabled)
        put("bgmVolume", s.bgmVolume.toDouble())
        put("sfxVolume", s.sfxVolume.toDouble())
        put("passthroughEnabled", s.passthroughEnabled)
        put("tableTransformLocked", s.tableTransformLocked)
        put("tableScale", s.tableScale.toDouble())
        put("tableHeightOffsetM", s.tableHeightOffsetM.toDouble())
    }

    private fun readClears(o: JSONObject, key: String, valid: IntProgression): Set<Int> {
        val records = o.optJSONArray(key) ?: return emptySet()
        return buildSet {
            for (index in 0 until records.length()) {
                val id = records.optLong(index, 0L)
                if (id in 1L..valid.last.toLong() && id.toInt() in valid) add(id.toInt())
            }
        }
    }

    fun fromJson(o: JSONObject): PlayerSaveState {
        val base = if (o.optBoolean("starterCollectionGranted", true)) StarportCatalog.defaultSaveState()
            else StarportCatalog.emptyRookieSaveState()
        val techs = mutableSetOf<String>()
        o.optJSONArray("wallTechs")?.let { a -> for (i in 0 until a.length()) techs.add(a.getString(i)) }
        val stars = mutableMapOf<Int, Int>()
        o.optJSONObject("stageStars")?.let { so -> so.keys().forEach { k -> stars[k.toInt()] = so.getInt(k) } }
        val skLvs = base.skillLevels.toMutableMap()
        o.optJSONObject("skillLevels")?.let { so -> so.keys().forEach { k -> skLvs[k] = so.getInt(k) } }
        val commanderLevel = o.optInt("commanderLevel", base.commanderLevel).coerceAtLeast(1)
        // Only a missing key marks a legacy save. A spent or empty inventory stays empty.
        val skillFragments = if (!o.has("skillFragments")) {
            StarportCatalog.initialSkillFragments(commanderLevel, skLvs)
        } else {
            val inventory = o.optJSONObject("skillFragments") ?: JSONObject()
            buildMap {
                inventory.keys().forEach { id ->
                    if (id in StarportCatalog.skillMap) {
                        put(id, inventory.optLong(id, 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
                    }
                }
            }
        }
        val eqs = base.equipSlots.toMutableMap()
        o.optJSONObject("equipSlots")?.let { eo ->
            EquipSlot.entries.forEach { slot ->
                eo.optJSONObject(slot.id)?.let { jo ->
                    eqs[slot] = EquipSlotState(
                        slot, jo.optInt("level", 0).coerceAtLeast(0), jo.optInt("rarity", 0).coerceIn(0, GearForging.MAX_RARITY),
                        tier = jo.optInt("tier", 1).coerceIn(1, GearForging.MAX_TIER),
                    )
                }
            }
        }
        val spareGear = buildMap<EquipSlot, Map<Int, Int>> {
            val stock = o.optJSONObject("spareGear") ?: return@buildMap
            for (slot in EquipSlot.entries) {
                val items = stock.optJSONObject(slot.id) ?: continue
                val counts = buildMap {
                    for (tier in 1..GearForging.MAX_TIER) {
                        val count = items.optLong(tier.toString(), 0L)
                        if (count in 1L..Int.MAX_VALUE.toLong()) put(tier, count.toInt())
                    }
                }
                if (counts.isNotEmpty()) put(slot, counts)
            }
        }
        val presets = mutableListOf<Map<EquipSlot, List<GemItem>>>()
        o.optJSONArray("gemPresets")?.let { pa ->
            for (p in 0 until pa.length()) {
                val po = pa.getJSONObject(p)
                val map = EquipSlot.entries.associateWith { slot ->
                    val arr = po.optJSONArray(slot.id)
                    if (arr == null) {
                        emptyList()
                    } else {
                        // Keep overflow until all three schemes and the bag can be reconciled by UID.
                        (0 until arr.length()).map { c ->
                            val g = arr.getJSONObject(c)
                            val rawKey = g.optString("affixKey", "gun_coeff_h")
                            val key = StarportGemData.legacyAffixMigration[rawKey] ?: rawKey
                            val r = g.optInt("rarity", 1).coerceIn(1, 7)
                            val uid = g.optString("uid", "g_${p}_${slot.id}_$c")
                            val locked = g.optBoolean("locked", false)
                            val tmpl = StarportCatalog.affixByKey[key]?.takeIf { it.slot == slot }
                                ?: StarportCatalog.affixPool.firstOrNull { it.slot == slot && r in it.minRarity..it.maxRarity }
                            if (tmpl != null) {
                                StarportCatalog.createGemFromTemplate(tmpl, r, uid, colIndex = c, locked = locked)
                            } else {
                                GemItem(
                                    uid = uid,
                                    slot = slot,
                                    colIndex = c,
                                    rarity = r,
                                    affixKey = key,
                                    shortLabel = g.optString("shortLabel", "枪系+5%"),
                                    fullName = g.optString("fullName", "脉冲磁轨枪伤害系数+5%"),
                                    value = g.optDouble("value", 0.05).toFloat(),
                                    secondaryValue = g.optDouble("secondaryValue", 0.0).toFloat(),
                                    isCore = g.optBoolean("isCore", false),
                                    rollTier = runCatching { GemRollTier.valueOf(g.optString("rollTier", "NORMAL")) }.getOrDefault(GemRollTier.NORMAL),
                                    locked = locked,
                                )
                            }
                        }
                    }
                }
                presets.add(map)
            }
        }
        val claimedCodex = mutableSetOf<String>()
        o.optJSONArray("claimedCodexIds")?.let { a -> for (i in 0 until a.length()) claimedCodex.add(a.getString(i)) }
        val claimedTasks = mutableSetOf<String>()
        o.optJSONArray("claimedTaskIds")?.let { a -> for (i in 0 until a.length()) claimedTasks.add(a.getString(i)) }
        val claimedFirst = mutableSetOf<Int>()
        o.optJSONArray("claimedFirstClearStages")?.let { a -> for (i in 0 until a.length()) claimedFirst.add(a.getInt(i)) }
        val claimedCh = mutableSetOf<String>()
        o.optJSONArray("claimedChapterChests")?.let { a -> for (i in 0 until a.length()) claimedCh.add(a.getString(i)) }
        val claimedMs = mutableSetOf<Int>()
        o.optJSONArray("claimedMilestoneChests")?.let { a -> for (i in 0 until a.length()) claimedMs.add(a.getInt(i)) }
        val wallMechs = base.wallMechLevels.toMutableMap()
        o.optJSONObject("wallMechLevels")?.let { wm -> wm.keys().forEach { k -> wallMechs[k] = wm.getInt(k).coerceIn(0, 10) } }
        fun migrateCosmeticId(id: String): String =
            StarportCosmeticsCatalog.legacyIdMigrationMap[id] ?: id

        val cStars = base.cosmeticStars.toMutableMap()
        o.optJSONObject("cosmeticStars")?.let { cs ->
            cs.keys().forEach { k ->
                val mk = migrateCosmeticId(k)
                cStars[mk] = maxOf(cStars[mk] ?: 0, cs.getInt(k).coerceIn(0, 5))
            }
        }
        val cShards = mutableMapOf<String, Int>()
        o.optJSONObject("cosmeticShards")?.let { cs ->
            cs.keys().forEach { k ->
                val mk = migrateCosmeticId(k)
                cShards[mk] = (cShards[mk] ?: 0) + cs.getInt(k).coerceAtLeast(0)
            }
        }
        val copies = mutableMapOf<String, Int>()
        o.optJSONObject("cosmeticCopies")?.let { block ->
            block.keys().forEach { key ->
                val id = migrateCosmeticId(key)
                val count = block.optInt(key, 0).coerceAtLeast(0)
                if (count > 0) copies[id] = Math.addExact(copies[id] ?: 0, count)
            }
        }
        val bag = mutableListOf<GemItem>()
        o.optJSONArray("gemBag")?.let { ba ->
            for (i in 0 until ba.length()) {
                val g = ba.getJSONObject(i)
                val sl = EquipSlot.entries.firstOrNull { it.id == g.optString("slot") } ?: EquipSlot.HELMET
                val rawKey = g.optString("affixKey", "gun_coeff_h")
                val key = StarportGemData.legacyAffixMigration[rawKey] ?: rawKey
                val r = g.optInt("rarity", 1).coerceIn(1, 7)
                val uid = g.optString("uid", "bag_$i")
                val locked = g.optBoolean("locked", false)
                val tmpl = StarportCatalog.affixByKey[key]?.takeIf { it.slot == sl }
                    ?: StarportCatalog.affixPool.firstOrNull { it.slot == sl && r in it.minRarity..it.maxRarity }
                bag.add(
                    if (tmpl != null) {
                        StarportCatalog.createGemFromTemplate(tmpl, r, uid, colIndex = -1, locked = locked)
                    } else {
                        GemItem(
                            uid = uid,
                            slot = sl,
                            colIndex = -1,
                            rarity = r,
                            affixKey = key,
                            shortLabel = g.optString("shortLabel", "枪系+5%"),
                            fullName = g.optString("fullName", "脉冲磁轨枪伤害系数+5%"),
                            value = g.optDouble("value", 0.05).toFloat(),
                            secondaryValue = g.optDouble("secondaryValue", 0.0).toFloat(),
                            isCore = g.optBoolean("isCore", false),
                            rollTier = runCatching { GemRollTier.valueOf(g.optString("rollTier", "NORMAL")) }.getOrDefault(GemRollTier.NORMAL),
                            locked = locked,
                        )
                    }
                )
            }
        }
        val mazeCleared = mutableSetOf<String>()
        o.optJSONArray("mazeClearedNodes")?.let { a -> for (i in 0 until a.length()) mazeCleared.add(a.getString(i)) }

        val legacyCorePrisms = mutableListOf<String>()
        val loadedCoreGroups = o.optJSONArray("equippedCoreGroups")?.let { arr ->
            val raw = (0 until arr.length()).map { i ->
                val jo = arr.getJSONObject(i)
                val regs = jo.optJSONArray("regularIds")?.let { ra -> (0 until ra.length()).map { migrateCosmeticId(ra.getString(it)) } } ?: emptyList()
                if (jo.has("prismaticId") && !jo.isNull("prismaticId")) {
                    jo.optString("prismaticId").takeIf { it.isNotBlank() }?.let { legacyCorePrisms.add(migrateCosmeticId(it)) }
                }
                SkillCosmeticSlotGroup(jo.optString("skillId"), regs)
            }
            StarportCatalog.sanitizeCosmeticSlotGroups(raw, CosmeticCategory.CORE)
        } ?: base.equippedCoreGroups
        val loadedPrismCores = o.optJSONArray("equippedPrismaticCoreIds")?.let { arr ->
            StarportCatalog.sanitizeIndependentPrismaticSlot((0 until arr.length()).map { migrateCosmeticId(arr.getString(it)) }, CosmeticCategory.CORE)
        } ?: if (legacyCorePrisms.isNotEmpty()) {
            StarportCatalog.sanitizeIndependentPrismaticSlot(legacyCorePrisms, CosmeticCategory.CORE)
        } else {
            base.equippedPrismaticCoreIds
        }

        val legacySkinPrisms = mutableListOf<String>()
        val loadedSkinGroups = o.optJSONArray("equippedSkinGroups")?.let { arr ->
            val raw = (0 until arr.length()).map { i ->
                val jo = arr.getJSONObject(i)
                val regs = jo.optJSONArray("regularIds")?.let { ra -> (0 until ra.length()).map { migrateCosmeticId(ra.getString(it)) } } ?: emptyList()
                if (jo.has("prismaticId") && !jo.isNull("prismaticId")) {
                    jo.optString("prismaticId").takeIf { it.isNotBlank() }?.let { legacySkinPrisms.add(migrateCosmeticId(it)) }
                }
                SkillCosmeticSlotGroup(jo.optString("skillId"), regs)
            }
            StarportCatalog.sanitizeCosmeticSlotGroups(raw, CosmeticCategory.COMMANDER)
        } ?: base.equippedSkinGroups
        val loadedPrismSkins = o.optJSONArray("equippedPrismaticSkinIds")?.let { arr ->
            StarportCatalog.sanitizeIndependentPrismaticSlot((0 until arr.length()).map { migrateCosmeticId(arr.getString(it)) }, CosmeticCategory.COMMANDER)
        } ?: if (legacySkinPrisms.isNotEmpty()) {
            StarportCatalog.sanitizeIndependentPrismaticSlot(legacySkinPrisms, CosmeticCategory.COMMANDER)
        } else {
            base.equippedPrismaticSkinIds
        }

        val decoded = PlayerSaveState(
            starterCollectionGranted = base.starterCollectionGranted,
            rookieDawnGift = !base.starterCollectionGranted &&
                ((o.optJSONObject("cosmeticStars")?.optInt("cmd_dawn", 0) ?: 0) <= 0 ||
                    o.optBoolean("rookieDawnGift", false)),
            nickname = o.optString("nickname", base.nickname),
            commanderLevel = commanderLevel,
            userId = o.optString("userId", base.userId),
            authToken = o.optString("authToken", ""),
            serverUrl = o.optString("serverUrl", base.serverUrl),
            saveVersion = o.optInt("saveVersion", base.saveVersion),
            stamina = o.optInt("stamina", base.stamina),
            maxStamina = o.optInt("maxStamina", base.maxStamina),
            lastStaminaEpochSec = o.optLong("lastStaminaEpochSec", System.currentTimeMillis() / 1000L),
            staminaBuyLeft = o.optInt("staminaBuyLeft", base.staminaBuyLeft).coerceAtLeast(0),
            gold = o.optInt("gold", base.gold),
            diamonds = o.optInt("diamonds", base.diamonds),
            potions = o.optInt("potions", base.potions),
            blueprints = o.optInt("blueprints", base.blueprints),
            manuals = o.optInt("manuals", base.manuals),
            wallMaterials = o.optInt("wallMaterials", base.wallMaterials),
            supplyKeys = o.optInt("supplyKeys", base.supplyKeys),
            brilliantKeys = o.optInt("brilliantKeys", base.brilliantKeys),
            mergeableBagGems = if (o.has("gemBag")) bag.size else o.optInt("mergeableBagGems", base.mergeableBagGems),
            gemBag = if (o.has("gemBag")) bag else base.gemBag,
            wallLevel = o.optInt("wallLevel", base.wallLevel),
            wallTechs = if (o.has("wallTechs")) techs else base.wallTechs,
            wallMechLevels = wallMechs,
            wallSkinId = o.optString("wallSkinId", base.wallSkinId),
            activeWallId = o.optString("activeWallId", base.activeWallId),
            additionalWallIds = o.optJSONArray("additionalWallIds")?.let { ids ->
                (0 until ids.length()).map { ids.optString(it) }
            }.orEmpty(),
            stageStars = if (o.has("stageStars")) stars else base.stageStars,
            claimedFirstClearStages = if (o.has("claimedFirstClearStages")) claimedFirst else stars.keys.toSet(),
            claimedChapterChests = claimedCh,
            claimedMilestoneChests = claimedMs,
            selectedStageId = o.optInt("selectedStageId", base.selectedStageId).coerceIn(1, 150),
            activePreset = o.optInt("activePreset", 0).coerceIn(0, 2),
            skillLevels = skLvs,
            skillFragments = skillFragments,
            equipSlots = eqs,
            forgeStones = (o.optLong("forgeStones", 0L).coerceIn(0L, Int.MAX_VALUE.toLong()) +
                if (o.optBoolean("stageStoneRewardsV2", false)) 0 else claimedFirst.count { it in 91..150 } * 10
            ).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            mazeEliteTier = o.optInt("mazeEliteTier", 0).takeIf { it in 1..15 } ?: 0,
            freePackDays = buildMap {
                val days = o.optJSONObject("freePackDays") ?: return@buildMap
                for (pack in FreePack.entries) {
                    val day = days.optLong(pack.name, Long.MIN_VALUE)
                    if (day in 0L..java.time.LocalDate.MAX.toEpochDay()) put(pack, day)
                }
            },
            spareGear = spareGear,
            rescueCleared = readClears(o, "rescueCleared", 1..15),
            eliteClearedStages = readClears(o, "eliteClearedStages", 1..141 step 10),
            gemPresets = List(3) { presets.getOrNull(it) ?: base.gemPresets[it] },
            commanderSkinId = migrateCosmeticId(o.optString("commanderSkinId", base.commanderSkinId)),
            gunSkinId = o.optString("gunSkinId", base.gunSkinId),
            coreSkinId = migrateCosmeticId(o.optString("coreSkinId", base.coreSkinId)),
            equippedCoreGroups = loadedCoreGroups,
            equippedPrismaticCoreIds = loadedPrismCores,
            equippedSkinGroups = loadedSkinGroups,
            equippedPrismaticSkinIds = loadedPrismSkins,
            mercLeftId = o.optString("mercLeftId", base.mercLeftId),
            mercRightId = o.optString("mercRightId", base.mercRightId),
            mechId = o.optString("mechId", base.mechId),
            equippedMechs = o.optJSONArray("equippedMechs")?.let { arr ->
                StarportCatalog.sanitizeEquippedMechs((0 until arr.length()).map { arr.getString(it) })
            } ?: base.equippedMechs,
            equippedChipSet = o.optString("equippedChipSet", base.equippedChipSet),
            gunResearchLevel = o.optInt("gunResearchLevel", base.gunResearchLevel).coerceIn(1, 150),
            mercAdvanceLevels = o.optJSONObject("mercAdvanceLevels")?.let { mo ->
                buildMap { mo.keys().forEach { k -> put(k, mo.getInt(k).coerceIn(0, 11)) } }
            } ?: base.mercAdvanceLevels,
            cosmeticStars = cStars,
            cosmeticShards = cShards,
            cosmeticCopies = copies,
            universalStarCores = o.optInt("universalStarCores", 0).coerceAtLeast(0),
            treasureTickets = o.optInt("treasureTickets", 0).coerceAtLeast(0),
            treasurePity = o.optInt("treasurePity", 0).coerceIn(0, TreasureDraw.PITY - 1),
            redCrystals = o.optInt("redCrystals", 0).coerceAtLeast(0),
            pityLegendary = o.optInt("pityLegendary", base.pityLegendary),
            pityMythic = o.optInt("pityMythic", base.pityMythic),
            chestPity = listOf("gem", "gear", "skin").mapNotNull { id ->
                o.optJSONObject("chestPity")?.optJSONArray(id)?.let { a ->
                    id to (a.optInt(0).coerceIn(0, 99) to a.optInt(1).coerceIn(0, 299))
                }
            }.toMap(),
            patrolStartEpochSec = o.optLong("patrolStartEpochSec", base.patrolStartEpochSec),
            patrolClaimedCycleSec = o.optInt("patrolClaimedCycleSec", 0)
                .takeIf { it in 0 until RewardRules.PATROL_CAP_SEC } ?: 0,
            quickPatrolLeft = o.optInt("quickPatrolLeft", base.quickPatrolLeft),
            dailyForge = DailyForgeCodec.decode(o.optJSONObject("dailyForge")),
            encounteredEnemyIds = buildSet {
                addAll(claimedCodex)
                o.optJSONArray("encounteredEnemyIds")?.let { seen ->
                    for (i in 0 until seen.length()) seen.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            },
            claimedCodexIds = if (o.has("claimedCodexIds")) claimedCodex else base.claimedCodexIds,
            claimedTaskIds = claimedTasks,
            battlesPlayed = o.optInt("battlesPlayed", base.battlesPlayed),
            chestsOpened = o.optInt("chestsOpened", base.chestsOpened),
            skinDrawProgress = o.optInt("skinDrawProgress", 0).coerceIn(0, 19),
            mercChoiceShards = o.optInt("mercChoiceShards", 0).coerceAtLeast(0),
            totalKills = o.optInt("totalKills", base.totalKills),
            endlessBestWave = o.optInt("endlessBestWave", base.endlessBestWave),
            eliteRunsLeft = o.optInt("eliteRunsLeft", base.eliteRunsLeft).coerceAtLeast(0),
            trialRunsLeft = o.optInt("trialRunsLeft", base.trialRunsLeft).coerceAtLeast(0),
            mazeCoins = o.optInt("mazeCoins", base.mazeCoins),
            mazeHpRatio = o.optDouble("mazeHpRatio", 1.0).toFloat().coerceIn(0.1f, 1f),
            mazeRelicAtkBonus = o.optDouble("mazeRelicAtkBonus", 0.0).toFloat().coerceAtLeast(0f),
            mazeClearedNodes = if (mazeCleared.isNotEmpty()) mazeCleared else setOf("start"),
            safeMergeSkipLocked = o.optBoolean("safeMergeSkipLocked", true),
            refineCoreGuard = o.optBoolean("refineCoreGuard", true),
            hapticsEnabled = o.optBoolean("hapticsEnabled", true),
            bgmEnabled = o.optBoolean("bgmEnabled", true),
            sfxEnabled = o.optBoolean("sfxEnabled", true),
            bgmVolume = o.optDouble("bgmVolume", 0.55).toFloat().coerceIn(0f, 1f),
            sfxVolume = o.optDouble("sfxVolume", 0.85).toFloat().coerceIn(0f, 1f),
            passthroughEnabled = o.optBoolean("passthroughEnabled", true),
            tableTransformLocked = o.optBoolean("tableTransformLocked", false),
            tableScale = o.optDouble("tableScale", 0.85).toFloat().coerceIn(0.38f, 1.65f),
            tableHeightOffsetM = o.optDouble("tableHeightOffsetM", 0.0).toFloat().coerceIn(-0.65f, 0.75f),
        )
        return StarportCatalog.restoreCosmeticLoadout(GemInventory.reconcile(CollectionCopies.migrate(decoded)), legacy = !o.has("activeWallId"))
    }
}
