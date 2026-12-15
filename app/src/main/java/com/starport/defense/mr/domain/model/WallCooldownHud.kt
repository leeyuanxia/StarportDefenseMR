package com.starport.defense.mr.domain.model

/** A slotted wall's actual timer, including any cooldown reduction. Zero remaining means ready. */
data class WallCooldownHud(
    val wallId: String,
    val remainingSec: Float,
    val totalSec: Float,
)
