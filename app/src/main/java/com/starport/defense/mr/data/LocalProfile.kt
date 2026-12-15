package com.starport.defense.mr.data

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.PlayerSaveState
import java.io.File

/** Keep the original save paths, including its recovery copies, exclusive to the main account. */
enum class LocalProfile(val label: String, private val suffix: String) {
    MAIN("主号", ""),
    FULL("满配体验号", "_full"),
    // Leave the previous gifted rookie and its recovery files untouched.
    ROOKIE("新兵号", "_rookie_zero");

    internal val prefsName get() = "starport_defense_save_v2$suffix"
    internal fun primary(dir: File) = File(dir, "starport_save${suffix}_primary.json")
    internal fun backup(dir: File) = File(dir, "starport_save${suffix}_backup.json")
    internal fun temp(dir: File) = File(dir, "starport_save${suffix}_primary.json.tmp")

    /** Only backfill the new mercenary in the dedicated showcase slot. Keep the saved squad. */
    internal fun restoreSaved(save: PlayerSaveState): PlayerSaveState {
        val id = "merc_chrono"
        if (this != FULL || (save.cosmeticStars[id] == 5 && save.mercAdvanceLevels[id] == 11)) return save
        return save.copy(
            cosmeticStars = save.cosmeticStars + (id to 5),
            mercAdvanceLevels = save.mercAdvanceLevels + (id to 11),
        )
    }

    internal fun initial(settings: PlayerSaveState?): PlayerSaveState {
        val fresh = when (this) {
            MAIN -> return StarportCatalog.defaultSaveState()
            FULL -> StarportCatalog.fullExperienceSaveState()
            ROOKIE -> StarportCatalog.emptyRookieSaveState()
        }
        if (settings == null) return fresh
        // Reuse comfort settings only. Progress, resources and login details stay separate.
        return fresh.copy(
            tableScale = settings.tableScale,
            tableHeightOffsetM = settings.tableHeightOffsetM,
            tableTransformLocked = settings.tableTransformLocked,
            hapticsEnabled = settings.hapticsEnabled,
            bgmEnabled = settings.bgmEnabled, sfxEnabled = settings.sfxEnabled,
            bgmVolume = settings.bgmVolume, sfxVolume = settings.sfxVolume,
        )
    }

    companion object {
        fun selected(name: String?, allowTestAccounts: Boolean): LocalProfile =
            if (allowTestAccounts) entries.firstOrNull { it.name == name } ?: MAIN else MAIN
    }
}
