package com.starport.defense.mr.scene

import org.json.JSONObject

/**
 * Support units have an integrated skinned prop, with no independent socket.
 * Sample its one-second clip baked by scripts/shot_origin_checks.py. Positions are
 * relative to the same bounds and stance as instantiateMercenary, before pivot yaw.
 */
internal class MercenaryTip private constructor(private val positions: FloatArray) {
    private var active = false
    private var phase = 0f
    var x = positions[0]
        private set
    var y = positions[1]
        private set
    var z = positions[2]
        private set

    fun advance(firing: Boolean, clipDelta: Float) {
        phase = if (firing && active) (phase + clipDelta) % 1f else 0f
        active = firing
        if (!firing) return
        val frame = phase * (positions.size / 3 - 1)
        val i = frame.toInt().coerceAtMost(positions.size / 3 - 2)
        val t = frame - i
        fun lerp(at: Int) = positions[at] + (positions[at + 3] - positions[at]) * t
        x = lerp(3 * i)
        y = lerp(3 * i + 1)
        z = lerp(3 * i + 2)
    }

    companion object {
        fun load(tracks: JSONObject, id: String): MercenaryTip? {
            val values = tracks.optJSONObject(id)?.optJSONArray("xyz") ?: return null
            if (values.length() < 6 || values.length() % 3 != 0) return null
            val stance = RampartLayout.mercStance(id)
            val bias = floatArrayOf(stance.x, stance.lift, stance.z)
            val xyz = FloatArray(values.length()) { i ->
                bias[i % 3] + values.optDouble(i).toFloat() * RampartLayout.MERC_HEIGHT
            }
            return if (xyz.all { it.isFinite() }) MercenaryTip(xyz) else null
        }
    }
}
