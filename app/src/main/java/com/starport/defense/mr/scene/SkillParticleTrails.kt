package com.starport.defense.mr.scene

import com.pico.spatial.core.math.Vector3
import com.starport.defense.mr.domain.engine.BattleSimulation
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Local XY artwork. The nose of each oriented sprite points towards the top of its image. */
internal enum class SkillGlyph(
    val id: String,
    val modelId: String,
    val width: Float,
    val height: Float,
    val lifetime: Float,
    val pitch: Float,
    val spin: Float,
    val lift: Float,
    val forward: Float,
) {
    GUN("gun", "skill_gun_pulse", .034f, .079f, .14f, -90f, 0f, .002f, -.018f),
    THERMO("thermo", "skill_thermo_missile", .045f, .068f, .23f, -55f, 12f, .026f, -.045f),
    CRYO("cryo", "skill_cryo_lance", .037f, .086f, .28f, -82f, -18f, -.021f, -.019f),
    ARC("arc", "skill_arc_pylon", .070f, .090f, .15f, -42f, -12f, .035f, .003f),
    CRAWLER("crawler", "skill_crawler", .094f, .064f, .54f, -90f, 0f, 0f, 0f),
    ANTIMATTER("antimatter", "skill_antimatter_lens", .042f, .108f, .21f, -90f, 0f, .002f, .067f),
    NAPALM("napalm", "skill_napalm_flask", .060f, .066f, .40f, -50f, -10f, .056f, .006f),
    ORBITAL("orbital_laser", "skill_laser_emitter", .071f, .071f, .34f, -90f, 90f, .067f, 0f),
    VORTEX("singularity", "skill_vortex_core", .088f, .088f, .42f, -83f, 187f, .055f, 0f),
    FROST("zero_field", "skill_zero_crystal", .062f, .062f, .41f, -76f, -24f, -.025f, .008f),
    DRONE("swarm_drone", "skill_drone", .039f, .039f, .21f, -88f, -72f, -.028f, -.009f),
    ORB("quantum_orb", "skill_quantum_orb", .052f, .048f, .26f, -52f, 118f, .010f, 0f),
    BLADE("vibro_blade", "skill_wind_blade", .087f, .060f, .22f, -84f, 158f, .004f, -.024f),
    BARRAGE("star_barrage", "skill_barrage_bomb", .067f, .077f, .32f, -52f, -16f, .056f, .018f);

    val texture = "art/vfx/skill_${id}.png"
}

/**
 * Sample moving sources on battle time. Six rotating lists share five emissions per sample.
 * Missed frames select the latest positions instead of stacking duplicate trails at one point.
 */
internal class SkillParticleTrails {
    private var remainder = 0f
    private var tick = 0
    private var lastPoolSample = -1
    private var lastCrawlerSample = -1

    fun clear() {
        remainder = 0f
        tick = 0
        lastPoolSample = -1
        lastCrawlerSample = -1
    }

    fun sample(
        dt: Float,
        sim: BattleSimulation,
        toLocal: (Float, Float, Float) -> Vector3,
        shots: ShotProjection,
        emit: (SkillGlyph, Vector3, Float, Float, Float) -> Unit,
        limit: Int = 5,
    ) {
        if (dt <= 0f || sim.paused) return
        remainder += dt
        val ticks = (remainder / .045f).toInt()
        if (ticks == 0) return
        remainder %= .045f
        tick = (tick + ticks) and 0x3fffffff
        var remaining = limit
        val tau = (2 * PI).toFloat()
        fun mark(glyph: SkillGlyph, p: Vector3, heading: Float, id: Int, scale: Float = 1f) {
            val phase = ((id % 71) * .83f + tick * 2.399963f) % tau
            emit(glyph, p, heading, phase, scale)
            remaining--
        }
        for (offset in 0 until 6) {
            if (remaining == 0) break
            when ((tick + offset) % 6) {
                0 -> {
                    val n = sim.bullets.size
                    for (i in 0 until min(n, 6)) {
                        val b = sim.bullets[(tick + i) % n]
                        val glyph = when (b.sourceSkill) {
                            "gun" -> SkillGlyph.GUN
                            "thermo" -> SkillGlyph.THERMO
                            "cryo" -> SkillGlyph.CRYO
                            "vibro_blade" -> SkillGlyph.BLADE
                            else -> continue
                        }
                        val dtTrail = .025f
                        val offset = if (b.launch == null) null else shots.current(b)
                        val previousWeight = if (offset == null) 0f else offset.trailWeight(dtTrail) ?: continue
                        val p = toLocal(b.x, b.z, b.y)
                        val lastY = if (offset == null) b.y else b.y - b.vy * dtTrail
                        val raw = toLocal(b.x - b.vx * dtTrail, b.z - b.vz * dtTrail, lastY)
                        val prev = if (offset == null) raw else Vector3(
                            raw.x + offset.x * previousWeight,
                            raw.y + offset.y * previousWeight,
                            raw.z + offset.z * previousWeight,
                        )
                        val dx = prev.x - p.x - (if (offset == null) 0f else offset.x * offset.weight)
                        val dz = prev.z - p.z - (if (offset == null) 0f else offset.z * offset.weight)
                        val yaw = atan2(dx, dz) * 180f / PI.toFloat()
                        mark(glyph, prev, yaw, b.id, b.visualScale.coerceIn(.7f, 1.6f))
                        break
                    }
                }
                1 -> {
                    val n = sim.pools.size
                    val sample = tick / 2
                    if (n == 0 || lastPoolSample == sample) continue
                    lastPoolSample = sample
                    val pool = sim.pools[sample % n]
                    val a = (tick * 2.399963f + pool.id) % tau
                    // Use logical radii before transforming, including the nonuniform board depth.
                    val radial = if (pool.kind == BattleSimulation.PoolKind.VORTEX) .42f else .66f
                    val px = pool.x + cos(a) * radial * pool.radius
                    val pz = pool.z + sin(a) * radial * pool.radius
                    val glyph = when (pool.kind) {
                        BattleSimulation.PoolKind.FIRE -> SkillGlyph.NAPALM
                        BattleSimulation.PoolKind.ICE -> SkillGlyph.FROST
                        BattleSimulation.PoolKind.VORTEX -> SkillGlyph.VORTEX
                    }
                    val y = when (glyph) {
                        SkillGlyph.FROST -> .087f
                        SkillGlyph.VORTEX -> .070f
                        else -> .036f
                    }
                    mark(glyph, toLocal(px, pz, y), a * 180f / PI.toFloat(), pool.id)
                }
                2 -> {
                    val n = sim.effects.size
                    for (i in 0 until n) {
                        val fx = sim.effects[(tick + i) % n]
                        val age = 1f - fx.life / fx.maxLife.coerceAtLeast(.01f)
                        when (fx.kind) {
                            BattleSimulation.EffectKind.LIGHTNING ->
                                mark(SkillGlyph.ARC, toLocal(fx.x, fx.z, .07f), (fx.id % 4 - 1.5f) * 18f, fx.id)
                            BattleSimulation.EffectKind.SKY_LASER ->
                                mark(SkillGlyph.ORBITAL, toLocal(fx.x, fx.z, .11f), age * 80f, fx.id)
                            BattleSimulation.EffectKind.BEAM -> {
                                // Ordinary ally beams and chains share this effect kind with the main blade.
                                if (fx.z != BattleSimulation.WALL_Z || fx.colorHex != 0xFFFDE047L) continue
                                val z = fx.z + (fx.z2 - fx.z) * age.coerceIn(0f, 1f)
                                mark(SkillGlyph.ANTIMATTER, toLocal(fx.x2, z, .12f), 0f, fx.id)
                            }
                            BattleSimulation.EffectKind.METEOR -> {
                                if (fx.colorHex != 0xFFFACC15L && fx.colorHex != 0xFFFF6B35L) continue
                                // Gameplay resolves the hit immediately. Vent fragments from the impact site.
                                if (age > .55f) continue
                                mark(SkillGlyph.BARRAGE, toLocal(fx.x, fx.z, .068f), (fx.id % 7 - 3) * 12f, fx.id)
                            }
                            else -> continue
                        }
                        break
                    }
                }
                3 -> {
                    val n = sim.crawlers.size
                    val sample = tick / 3
                    if (n == 0 || lastCrawlerSample == sample) continue
                    lastCrawlerSample = sample
                    val c = sim.crawlers[sample % n]
                    val p = toLocal(c.x, c.z, .012f)
                    mark(SkillGlyph.CRAWLER, Vector3(p.x, p.y, p.z + .052f), 0f, c.id)
                }
                4 -> {
                    val n = sim.drones.size
                    if (n == 0) continue
                    val d = sim.drones[tick % n]
                    val p = toLocal(d.x, d.z, .32f)
                    val height = sin(sim.elapsedSec * 7f + d.id) * .015f
                    val side = if (tick % 2 == 0) 1f else -1f
                    mark(SkillGlyph.DRONE, Vector3(p.x + cos(d.angle) * side * .027f,
                        p.y + height - .009f, p.z - sin(d.angle) * side * .027f),
                        -d.angle * 180f / PI.toFloat(), d.id)
                }
                5 -> {
                    val n = sim.orbs.size
                    if (n == 0) continue
                    val o = sim.orbs[tick % n]
                    mark(SkillGlyph.ORB, toLocal(o.x, o.z, .14f), (o.jumpsDone % 7) * 29f, o.id)
                }
            }
        }
    }
}

