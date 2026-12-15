package com.starport.defense.mr.domain.catalog

/** Arena units from the 2026-12-13 editor export. Depth starts at WALL_CONTACT_Z,
 * lead starts at the target's own attack line, and landing Z is absolute.
 * The per-rank tables are only used for equipped walls (1..5). */
internal object WallTuning {
    const val THROW_MIN_Z = 1.0f
    const val BEAM_HALF_WIDTH = 0.059f
    const val SUN_DEPTH = 2.255f
    const val PUPPET_DEPTH = 1.3f
    const val GHOST_DAMAGE_PERCENT = 800
    const val CURTAIN_DAMAGE_PERCENT = 1000
    const val EXECUTE_CHANCE_PERCENT = 50
    private val puppetBloodlines = floatArrayOf(0.5f, 1f, 2f, 4f, 6f)
    fun puppetExecutePercent(star: Int) = puppetBloodlines[star - 1]
    fun fearSeconds(star: Int) = (star + 1) * .5f

    private val triggerLeads = floatArrayOf(0.5f, 0.55f, 0.6f, 0.65f, 0.7f)
    private val landingPositions = floatArrayOf(1.3f, 1.4f, 1.5f, 1.6f, 1.7f)
    private val soundRadii = floatArrayOf(1.0f, 1.233f, 1.467f, 1.7f, 1.933f)

    fun triggerLead(star: Int) = triggerLeads[star - 1]
    fun landingZ(star: Int) = landingPositions[star - 1]
    fun soundRadius(star: Int) = soundRadii[star - 1]
    fun soundCount(star: Int) = minOf(star + 2, 5)

    // The suppression from one wave lasts exactly one base interval before duration modifiers.
    fun soundInterval(star: Int) = if (star == 5) 2 else 1
}
