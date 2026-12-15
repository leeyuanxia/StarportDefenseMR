package com.starport.defense.mr.scene

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.appliedDebuffs
import com.starport.defense.mr.domain.model.EnemyDebuff
import kotlin.math.abs
import kotlin.math.sin

/** One authored contact per skill. Dimensions are in table metres, spin is total degrees. */
internal enum class ContactArt(
    val glyph: SkillGlyph, val life: Float, val diameter: Float,
    val spin: Float, val lift: Float, val pitch: Float,
    val interval: Float = .091f,
) {
    PULSE(SkillGlyph.GUN, .145f, .060f, 29f, .004f, -47f, .043f),
    SOLAR(SkillGlyph.THERMO, .32f, .131f, 92f, .019f, -57f),
    LANCE(SkillGlyph.CRYO, .28f, .107f, -18f, .015f, -49f),
    FORK(SkillGlyph.ARC, .22f, .126f, 16f, .006f, -63f),
    TREAD(SkillGlyph.CRAWLER, .30f, .132f, 0f, .001f, -90f, .168f),
    SPLIT(SkillGlyph.ANTIMATTER, .24f, .146f, 12f, .006f, -44f),
    SPLASH(SkillGlyph.NAPALM, .36f, .114f, -24f, .009f, -77f, .20f),
    LOCK(SkillGlyph.ORBITAL, .31f, .142f, 67f, .003f, -90f),
    PULL(SkillGlyph.VORTEX, .38f, .151f, -205f, .018f, -78f, .18f),
    RIME(SkillGlyph.FROST, .38f, .121f, -32f, .009f, -88f, .19f),
    SEEK(SkillGlyph.DRONE, .19f, .078f, 56f, .004f, -48f, .072f),
    QUANTA(SkillGlyph.ORB, .29f, .106f, 116f, .013f, -57f),
    SLICE(SkillGlyph.BLADE, .23f, .132f, -107f, .011f, -50f),
    STELLA(SkillGlyph.BARRAGE, .34f, .155f, 53f, .015f, -70f);

    val texture = "art/vfx/contact/hit_${glyph.id}.png"
}

/**
 * Coalesce simultaneous hits per skill. Round-robin delivery keeps a channelled skill
 * from starving later ones. No unconsumed contacts survive a frame or a battle reset.
 */
internal class SkillContacts : BattleSimulation.SkillContactSink {
    internal class Hit(val art: ContactArt) {
        var x = 0f
        var z = 0f
        var base = 0f
        var height = 0f
        var critical = false
        var angle = 0f
        var rank = 0
        var readyAt = 0f
    }

    private val hits = ContactArt.entries.map { Hit(it) }
    private val bySource = hits.associateBy { it.art.glyph.id }
    private var cursor = 0
    private var time = 0f

    fun begin(now: Float) {
        for (i in hits.indices) {
            hits[i].rank = 0
            if (now < time) hits[i].readyAt = 0f
        }
        time = now
    }

    fun clear() {
        cursor = 0
        for (i in hits.indices) hits[i].readyAt = 0f
        begin(0f)
    }

    override fun contact(enemy: BattleSimulation.LiveEnemy, sourceSkill: String, critical: Boolean) {
        val hit = bySource[sourceSkill] ?: return
        if (time < hit.readyAt || enemy.burrowed) return
        val rank = (if (enemy.isBoss) 5 else if (enemy.isElite) 3 else 1) + (if (critical) 1 else 0)
        if (rank <= hit.rank) return
        hit.rank = rank
        hit.x = enemy.x
        hit.z = enemy.z
        hit.base = enemy.y.coerceAtLeast(0f) * .38f
        hit.height = enemy.spec.tier.heightMeters
        hit.critical = critical
        hit.angle = ((enemy.id * 41 + (time * 127).toInt()) and 255).toFloat()
    }

    fun drain(busy: Boolean, limit: Int = if (busy) 3 else 6, show: (Hit) -> Unit) {
        var left = limit
        for (i in hits.indices) {
            val h = hits[cursor]
            cursor = (cursor + 1) % hits.size
            if (h.rank == 0) continue
            h.readyAt = time + h.art.interval * if (busy) 1.65f else 1f
            show(h)
            h.rank = 0
            if (--left == 0) break
        }
    }
}

internal fun BattleSimulation.LiveEnemy.visibleStatusMask(shieldMutator: Boolean): Int {
    var mask = appliedDebuffs()
    if (shield > 0f && !isBoss && !isElite && (spec.id == "ae_shield" || shieldMutator)) {
        mask = mask and EnemyDebuff.FREEZE.bit.inv()
    }
    return mask
}

/** Sample the same battle clocks used by periodic damage. A stack burst has one accent,
 * independent of how many damage/proc calculations are scheduled inside the tick. */
internal fun BattleSimulation.LiveEnemy.statusAccent(kind: EnemyDebuff, onset: Float): Float {
    val elapsed = when (kind) {
        EnemyDebuff.FROSTBITE -> frostbiteClock % 1.0
        EnemyDebuff.BLEED -> bleedElapsed
        EnemyDebuff.ELECTRIC_BURN -> elecElapsed
        EnemyDebuff.THERMAL_BURN -> thermoElapsed
        EnemyDebuff.BURN -> if (burnDps > 0f) burnElapsed else oilElapsed
        else -> return onset
    }
    return if (elapsed > 0.0) minOf(onset,elapsed.toFloat()) else onset
}

/** Per-recycled-visual history. A change of owner cannot trigger an old monster's thaw. */
internal class StatusHistory {
    var mask = 0
        private set
    var entered = 0
        private set
    var since = 0f
        private set
    var thaw = 0f
        private set

    fun update(current: Int, time: Float, newOwner: Boolean) {
        val ice = EnemyDebuff.DEEP_FREEZE.bit or EnemyDebuff.FREEZE.bit
        if (newOwner || time < since) {
            mask = 0
            thaw = 0f
            entered = 0
        }
        if (current == mask) return
        if (mask and ice != 0 && current and ice == 0) thaw = time + .19f
        if (current and ice != 0) thaw = 0f
        entered = current and mask.inv()
        since = time
        mask = current
    }

    fun at(index: Int): EnemyDebuff {
        var bits = mask
        repeat(index) { bits = bits and (bits - 1) }
        return EnemyDebuff.entries[Integer.numberOfTrailingZeros(bits)]
    }
}

internal val statusTextures = EnemyDebuff.entries.map {
    if (it == EnemyDebuff.FEAR) SkillGlyph.VORTEX.texture
    else "art/vfx/contact/state_${it.name.lowercase()}.png"
}
internal const val RAGE_TEXTURE = "art/vfx/contact/state_enraged.png"

/** One layer per target before optional secondary layers. Keep all artwork below the HP strip. */
internal fun StarportVfxEngine.drawStatus(
    kind: EnemyDebuff, p: Vector3, h: Float, clock: Float, phase: Float, stacks: Int, onset: Float,
) {
    val beat = sin(clock * 6f + phase)
    val kick = (1f - onset / .23f).coerceIn(0f, 1f)
    val size = h * (1f + .26f * kick)
    var width = 1.56f
    var height = 1.56f
    var lift = .09f
    var pitch = -90f
    var yaw = 0f
    var roll = 0f
    var front = 0f
    when (kind) {
        EnemyDebuff.FREEZE, EnemyDebuff.DEEP_FREEZE -> {
            val deep = kind == EnemyDebuff.DEEP_FREEZE
            width = if (deep) 1.54f else 1.34f
            height = if (deep) 1.16f else 1.05f
            lift = .57f
            front = .49f
            pitch = -19f
            yaw = beat * if (deep) 10f else 5f
        }
        EnemyDebuff.STUN, EnemyDebuff.FEAR -> {
            val fear = kind == EnemyDebuff.FEAR
            width = if (fear) .85f else 1.19f
            height = width
            lift = .82f
            pitch = -82f + 6f * beat
            yaw = clock * (if (fear) -134f else 184f) + phase
        }
        EnemyDebuff.PARALYZE -> {
            lift = .55f
            pitch = -28f
            front = .49f
            height = .91f
            roll = 7f * sin(clock * 29f + phase)
            width = 1.28f + .13f * abs(beat)
        }
        EnemyDebuff.SLOW -> yaw = -clock * 53f
        EnemyDebuff.SHOCK -> {
            lift = .41f
            pitch = -68f + 18f * beat
            yaw = 113f * clock
        }
        EnemyDebuff.GRIEVOUS, EnemyDebuff.BROKEN, EnemyDebuff.NO_SPLIT -> {
            pitch = -20f
            lift = .30f
            front = .45f
            height = .63f
            width = .72f + .055f * beat
            roll = 3f * beat
        }
        EnemyDebuff.VULNERABLE -> {
            lift = .35f
            width = 1.62f - .15f * beat
            height = width
        }
        EnemyDebuff.FROSTBITE -> {
            val chill = stacks.coerceIn(0, 99) / 99f
            yaw = -clock * (67f + chill * 89f)
            width = 1.39f + .31f * chill + .05f * beat
            height = width
            lift = .17f
        }
        EnemyDebuff.BURN, EnemyDebuff.ELECTRIC_BURN, EnemyDebuff.THERMAL_BURN -> {
            val heat = abs(sin(clock * 9.6f + phase))
            height = .72f + .23f * heat
            width = 1.39f - .11f * heat
            front = .45f
            lift = height * .48f
            pitch = -12f
            yaw = 12f * beat
        }
        EnemyDebuff.BLEED -> {
            pitch = -22f
            lift = .49f - ((clock * 1.63f + phase) % 1f) * .19f
            front = .32f
            height = .72f
            width = 1.32f
        }
    }
    val local = Vector3(p.x, p.y + h * lift, p.z + h * front)
    drawTexPlane(statusTextures[kind.ordinal], local, EulerAngles(pitch,yaw,roll),
        size * width, size * height, 0xFFFFFFFFL, .875f)
}
