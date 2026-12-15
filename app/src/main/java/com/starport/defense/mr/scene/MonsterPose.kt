package com.starport.defense.mr.scene

import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.nextWindupSeconds

/** GLB strike runs at 24 fps with contact at frame 12. Align the leading half to the
 * simulation clock. A long boss warning is a hold, not multiple visible strikes. */
internal object MonsterPose {
    const val LEAD = .25f
    const val SPEED = .50f / LEAD
    const val WIDTH_LIMIT = 1.35f

    fun attackTime(e: LiveEnemy): Float {
        if (e.burrowed) return -1f
        val remaining = when {
            e.windupTimer > 0f -> e.windupTimer
            e.attackCooldown <= LEAD -> e.attackCooldown + e.nextWindupSeconds()
            else -> Float.MAX_VALUE
        }
        if (remaining <= LEAD) return (.50f - remaining * SPEED).coerceIn(0f, .50f)
        // attackAnim also marks the beginning of the warning. Only the actual hit has no windup.
        if (e.windupTimer <= 0f && e.attackAnim > .30f)
            return .50f + (1f - e.attackAnim) * SPEED / 2.8f
        return -1f
    }
}
