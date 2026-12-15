package com.starport.defense.mr.scene

import com.starport.defense.mr.domain.engine.BattleSimulation

/** Metres relative to the centre of the playable plane. Only the terrain stretches in co-op. */
internal object FieldLayout {
    const val BOARD_DEPTH_M = 1.50f
    const val GATE_LANE = .300f
    const val GATE_Z = -.713f
    // Preserve the rampart and attack poses. Map all remaining march distance to the gate line.
    private const val FRONT_ORIGIN = BOARD_DEPTH_M * .43f
    private const val FRONT_SCALE = BOARD_DEPTH_M * .87f / BattleSimulation.ARENA_DEPTH
    private const val FRONT_LIMIT = BattleSimulation.WALL_CONTACT_Z + .21f // Boss at the wall
    private const val FRONT_Z = FRONT_ORIGIN - FRONT_SCALE * FRONT_LIMIT
    const val FIELD_SCALE = (FRONT_Z - GATE_Z) / (BattleSimulation.SPAWN_Z - FRONT_LIMIT)

    fun localZ(z: Float): Float = if (z <= FRONT_LIMIT) FRONT_ORIGIN - z * FRONT_SCALE
        else GATE_Z + (BattleSimulation.SPAWN_Z - z) * FIELD_SCALE

    fun logicalZ(metres: Float): Float = if (metres >= FRONT_Z) (FRONT_ORIGIN - metres) / FRONT_SCALE
        else BattleSimulation.SPAWN_Z - (metres - GATE_Z) / FIELD_SCALE

    fun scaleAt(z: Float) = if (z <= FRONT_LIMIT) FRONT_SCALE else FIELD_SCALE

    fun gateScale(lane: Int) = if (lane == 0) .925f else .400f
}
