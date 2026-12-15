package com.starport.defense.mr.scene

/** Local metres in the tabletop frame. The GLB stretches only along X in co-op. */
internal data class RampartLayout(val width: Float, val coop: Boolean) {
    // All 28 GLBs and the streaming placeholder share this flat centre deck.
    val top: Float get() = PLATFORM_HEIGHT - SEAT + .010f
    val sideX: Float get() = width * if (coop) .176f else .204f
    val playerX: Float get() = if (coop) -sideX else 0f

    companion object {
        const val PLATFORM_HEIGHT = .090f
        const val SEAT = .001f
        const val WALL_HALF_DEPTH = .114f
        const val SHIELD_DEPTH = -WALL_HALF_DEPTH - .010f
        // Both generations of companion GLBs face local +X. The rampart faces the enemy at -Z.
        const val CORE_YAW_DEG = 90f
        const val CORE_SWAY_DEG = 24f
        const val HERO_SCALE = 1.70f
        const val PLAYER_HEIGHT = .111f * HERO_SCALE
        const val ALLY_HEIGHT = .108f * HERO_SCALE
        const val MERC_HEIGHT = .0855f
        const val PLAYER_PAD = .124f
        const val MERC_PAD = .104f
        const val PAD_THICKNESS = .020f
        const val PLAYER_RING = .112f
        const val MERC_RING = .096f
        const val WALL_DEPTH_FRACTION = .435f

        // Offset from the packed bounds centre to the stance pivot, at MERC_HEIGHT.
        // X/Z centre the soles inside the ring. Y absorbs the lowest idle/shoot sample.
        data class Stance(val x: Float, val lift: Float, val z: Float)
        fun mercStance(model: String): Stance = when (model) {
            "merc_iron" -> Stance(.0108f, .0048f, .0259f)
            "merc_layla" -> Stance(-.0126f, .0024f, -.0183f)
            "merc_mk4" -> Stance(.0030f, .0028f, -.0063f)
            "merc_nova" -> Stance(0f, .0040f, -.0060f)
            "merc_rex" -> Stance(-.0028f, .0026f, -.0078f)
            "merc_chrono" -> Stance(.00018f, .00030f, .00005f)
            "merc_vivi" -> Stance(-.0020f, .0029f, -.0117f)
            else -> Stance(0f, 0f, 0f)
        }
    }
}
