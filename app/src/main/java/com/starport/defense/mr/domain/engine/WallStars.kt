package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.model.CombatBonuses

/** Compatibility for scripted single-wall battles, never for explicitly empty slots. */
fun CombatBonuses.wallStar(id: String): Int {
    val walls = activeWallStars
    return when {
        id.isBlank() -> 0
        walls != null -> walls[id] ?: 0
        id == wallSkinId -> wallSkinStar
        else -> 0
    }.coerceIn(0, 5)
}
