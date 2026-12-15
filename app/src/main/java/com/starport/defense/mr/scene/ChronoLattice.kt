package com.starport.defense.mr.scene

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/** Stateless, in table space. No persistent entities or timers survive a target change. */
internal object ChronoLattice {
    const val CYAN = 0xFF64EEFFL
    private const val VIOLET = 0xFFAE89FFL
    private const val ICE = 0xFFE5FFFFL
    private const val TAU = 6.2831855f

    fun link(vfx: StarportVfxEngine, start: Vector3, end: Vector3, slot: Int, time: Float) {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val dz = end.z - start.z
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len < .001f) return
        val mid = Vector3(start.x + dx * .5f, start.y + dy * .5f, start.z + dz * .5f)
        val rot = EulerAngles(-90f + atan2(dy, hypot(dx, dz)) * 57.29578f, -atan2(dx, -dz) * 57.29578f, 0f)
        val ink = if (slot == 1) VIOLET else CYAN
        val pulse = 1f + .13f * sin(time * 13f + slot * 2f)
        vfx.drawCylinder(mid, rot, .00155f * pulse, len, if (vfx.budget.crowded) ink else ICE, 1f)
        if (!vfx.budget.crowded) vfx.drawCylinder(mid, rot, .0036f * pulse, len, ink, .50f)
        if (!vfx.budget.busy) {
            val u = (time * 1.9f + slot * .33f) % 1f
            val spark = Vector3(start.x + dx * u, start.y + dy * u, start.z + dz * u)
            vfx.drawCylinder(spark, rot, .0041f, min(.046f, len * min(u, 1f-u) * 2f).coerceAtLeast(.001f),
                if (slot == 1) CYAN else VIOLET, .88f)
        }
        if (!vfx.budget.swarm) vfx.drawSphere(end, .006f * pulse, ink, .875f)
    }

    fun dial(vfx: StarportVfxEngine, hit: Vector3, height: Float, seconds: Float, time: Float) {
        if (seconds <= 0f) return
        val left = (seconds / 3f).coerceIn(0f, 1f)
        val phase = (1f - left) * TAU
        val pulse = 1f + sin(time * (if (seconds < 1f) 18f else 8f)) * .07f
        val radius = (height * .39f).coerceIn(.021f, .049f) * pulse
        val pos = Vector3(hit.x, hit.y + height * .26f, hit.z + height * .19f)
        val ink = if (seconds < 1f) VIOLET else CYAN
        vfx.drawTorus(pos, EulerAngles(0f, 0f, 0f), radius, .64f, ink, .875f)
        // A clockwise sweep over the remaining three seconds, independent of the laser lifetime.
        val hand = radius * .94f
        val tip = Vector3(pos.x + sin(phase) * hand, pos.y + .001f, pos.z - cos(phase) * hand)
        vfx.drawBox(Vector3((pos.x + tip.x) * .5f, tip.y, (pos.z + tip.z) * .5f),
            EulerAngles(0f, -phase * 57.29578f, 0f), Vector3(.0032f, .0025f, hand), ICE)
        if (!vfx.budget.busy) {
            vfx.drawSphere(tip, .0036f, ICE)
            vfx.drawTorus(pos, EulerAngles(0f, 0f, 0f), radius * (.32f + left * .46f), .45f, VIOLET, .5f)
        }
    }
}
