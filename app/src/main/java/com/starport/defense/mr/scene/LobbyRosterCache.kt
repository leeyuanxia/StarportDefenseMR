package com.starport.defense.mr.scene

import com.starport.defense.mr.domain.model.StageSpec

/** Only the lobby can release templates. By then the battle pool and previous lobby
 * clones have been destroyed. Keep one return trip warm, including double bosses. */
internal class LobbyRosterCache(private val species: Set<String>) {
    private var current: StageSpec? = null
    private var previous: StageSpec? = null
    private var lastLoad = -1

    fun changed(stage: StageSpec, loadVersion: Int): Boolean {
        if (stage.id != current?.id) {
            previous = current
            current = stage
        } else if (lastLoad == loadVersion) {
            return false
        }
        lastLoad = loadVersion
        return true
    }

    fun canRelease(id: String): Boolean =
        id in species && current?.fullLineup?.contains(id) == false &&
            previous?.fullLineup?.contains(id) != true
}
