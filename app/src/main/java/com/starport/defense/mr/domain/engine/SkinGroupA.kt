package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.CRAWLER_SPEED_SCALE
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.SKIN_PROC_SCALE
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.SPAWN_Z
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.WALL_Z
import com.starport.defense.mr.domain.engine.BattleSimulation.EffectKind
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveBullet
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveCrawler
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEffect
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.LivePool
import com.starport.defense.mr.domain.engine.BattleSimulation.PoolKind
import com.starport.defense.mr.domain.model.ControlType
import com.starport.defense.mr.domain.model.ElementType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** State belongs to one battle. A secondary attack never credits its own cast/hit counter. */
internal class SkinGroupA(private val sim: BattleSimulation) {
    private class Sequence(
        var wait: Float, val every: Float, val count: Int, val pulse: (Int) -> Unit,
        var emitted: Int = 0,
    )
    private val queued = ArrayList<Sequence>()
    private val clocks = FloatArray(7)
    private val rounds = IntArray(7)
    private var crystals = 0
    private var spheres = 0
    private var contacts = 0
    private var charges = 0
    private val beetles = ArrayList<Pair<Float, Float>>()
    var markedTarget = -1
        private set

    fun reset() {
        queued.clear()
        clocks.fill(0f)
        rounds.fill(0)
        crystals = 0
        spheres = 0
        contacts = 0
        charges = 0
        beetles.clear()
        markedTarget = -1
    }

    private fun every(period: Float, count: Int, action: (Int) -> Unit) {
        queued.add(Sequence(period, period, count, action))
    }

    private fun star(id: String) = if (sim.hasSkin(id)) sim.skinStar(id) else 0
    private fun LiveEnemy.alive() = hp > 0f && revivingSec <= 0f && !burrowed
    private inline fun each(action: (LiveEnemy) -> Unit) {
        for (e in sim.enemies) if (e.alive()) action(e)
    }
    private inline fun around(x: Float, z: Float, radius: Float, action: (LiveEnemy) -> Unit) {
        each { e ->
            val dx = e.x - x
            val dz = e.z - z
            val r = radius + e.hitRadius
            if (dx * dx + dz * dz <= r * r) action(e)
        }
    }
    private fun flash(kind: EffectKind, x: Float, z: Float, color: Long, radius: Float,
                      x2: Float = x, z2: Float = z, seconds: Float = .25f) {
        if (sim.effects.size < BattleSimulation.MAX_PENDING_VFX) {
            sim.effects.add(LiveEffect(sim.skinEffectId(), kind, x, z, x2, z2, radius, color, seconds, seconds))
        }
    }
    private fun hit(e: LiveEnemy, amount: Float, element: ElementType, skill: String, crit: Boolean = false) =
        sim.applyDamage(e, amount, element, skill, allowProc = crit, triggerSkillHit = false)
    private fun vulnerable(e: LiveEnemy, seconds: Float, power: Float) {
        e.vulnerableTimer = maxOf(e.vulnerableTimer, sim.negativeDuration(e, seconds))
        e.vulnerablePct = maxOf(e.vulnerablePct, power)
    }
    private fun lock(e: LiveEnemy, seconds: Float) {
        if (!e.alive()) return
        e.absoluteLockSec = maxOf(e.absoluteLockSec, sim.negativeDuration(e, seconds))
        e.channel = 0f
        e.windupTimer = 0f
    }
    private fun ignite(e: LiveEnemy, seconds: Float, dps: Float) {
        if (e.spec.immuneFire || !e.alive()) return
        e.burnTimer = maxOf(e.burnTimer, sim.negativeDuration(e, seconds))
        e.burnDps = maxOf(e.burnDps, dps)
    }

    fun aim(x: Float, target: LiveEnemy) {
        if (star("skin_gun_g1") == 0) return
        markedTarget = target.id
        flash(EffectKind.BEAM, x, WALL_Z, 0xFFFF3565, .012f, target.x, target.z, .14f)
    }

    // Timers retain sub-frame remainder. Consecutive activations never share one global cooldown.
    fun step(dt: Float) {
        if (queued.isNotEmpty()) {
            val end = queued.size
            for (i in 0 until end) {
                val task = queued[i]
                task.wait -= dt
                while (task.wait <= .0001f && task.emitted < task.count) {
                    task.pulse(++task.emitted)
                    task.wait += task.every
                }
            }
            queued.removeAll { it.emitted == it.count }
        }
        if (sim.enemies.isEmpty()) return
        fun due(i: Int, s: Int, seconds: Float, skill: String? = null): Boolean {
            if (s == 0 || (skill != null && skill !in sim.activeSkills)) return false
            clocks[i] += dt
            if (clocks[i] + .0001f < seconds) return false
            clocks[i] -= seconds
            rounds[i]++
            return true
        }
        val atk = sim.effectiveAtk() * SKIN_PROC_SCALE
        val dart = star("skin_cryo_g3")
        if (due(0, dart, 11f - dart)) {
            var fired = 0
            for (e in sim.enemies) {
                if (!e.alive() || e.frostbiteStacks <= 0) continue
                flash(EffectKind.WIND_BLADE, 0f, WALL_Z, 0xFF8EEFFF, .07f, e.x, e.z)
                hit(e, atk * (.5f + dart * .1f), ElementType.ICE, "cryo")
                if (++fired == 3 + dart) break
            }
        }
        val lava = star("skin_prism_phoenix")
        if (due(1, lava, 18f, "thermo")) {
            val enhanced = rounds[1] % 4 == 0
            val seen = HashSet<Int>()
            every(.2f, 5) { n ->
                val edge = 1f - n * .2f
                for (x in listOf(-edge, edge)) flash(EffectKind.BEAM, x, WALL_Z, 0xFFF55F22, .16f, x, SPAWN_Z)
                each { e ->
                    if (abs(e.x) >= edge - e.hitRadius && seen.add(e.id)) {
                        if (sim.applyControl(e, ControlType.SLOW, 4f)) {
                            e.skinSlow = if (e.skinSlowUntil > sim.elapsedSec) maxOf(.30f, e.skinSlow) else .30f
                            e.skinSlowUntil = maxOf(e.skinSlowUntil, sim.elapsedSec + sim.negativeDuration(e, 4f))
                        }
                        ignite(e, 4f, atk * (2f + .5f * lava + if (enhanced) 1f else 0f))
                        if (enhanced && sim.canApplyControl(e, ControlType.PULL)) e.x *= .25f
                    }
                }
            }
        }
        val crown = star("skin_prism_valkyrie")
        if (due(2, crown, 14f, "cryo")) {
            val full = rounds[2] % 3 == 0
            val count = 3 + (crown - 1) / 2
            repeat(count) { i ->
                val x = (i + .5f) * 2f / count - 1f
                flash(EffectKind.BEAM, x, WALL_Z, 0xFF81EBFF, .16f, x, SPAWN_Z, .6f)
                each { e ->
                    if (abs(e.x - x) <= .16f + e.hitRadius || (full && (e.x + 1f).times(count / 2f).toInt() == i)) {
                        hit(e, atk * (15f + crown * 3f), ElementType.ICE, "cryo")
                        sim.applyControl(e, ControlType.DEEP_FREEZE, if (full) 5f else 1.5f + crown * .5f)
                    }
                }
            }
        }
        val shock = star("skin_prism_starlord")
        if (due(3, shock, 15f, "arc")) {
            val group = sim.enemies.filter { it.alive() }.sortedByDescending { it.maxHp }.take(5 + shock)
            group.forEach { e -> sim.applyControl(e, ControlType.STUN, 2f) }
            every(.4f, 5) {
                for (e in group) if (e.alive()) {
                    flash(EffectKind.LIGHTNING, e.x, e.z, 0xFFAC80FF, .2f)
                    hit(e, atk * (3.2f + shock * .8f), ElementType.ELECTRIC, "arc")
                    if (e.paralyzeTimer > 0f) sim.applyNonGemPercent(e, e.maxHp * (.005f + shock * .001f), ElementType.ELECTRIC, "arc")
                }
            }
        }
        val train = star("skin_crawler_p")
        if (due(4, train, 20f, "crawler")) {
            for (x in listOf(-.4f, .4f)) vehicle(x, 5, atk * (2.5f + train * .5f))
            if (rounds[4] % 3 == 0) {
                flash(EffectKind.SHOCKWAVE, 0f, 1.5f, 0xFFFFB055, 1.5f)
                each { e ->
                    vulnerable(e, 5f, 1f)
                    if (train == 5) lock(e, 1f)
                }
            }
        }
        val lake = star("skin_quantum_p")
        if (due(5, lake, 85f - lake * 5f, "quantum_orb")) {
            flash(EffectKind.SHOCKWAVE, 0f, 1.5f, 0xFF69EBEE, 1f + lake * .14f, 0f, 1.5f, .9f)
            around(0f, 1.5f, 1f + lake * .14f) { e ->
                hit(e, atk * (5f + lake), ElementType.ELECTRIC, "quantum_orb")
                lock(e, 2f)
                e.x *= .3f
                e.z = maxOf(e.wallStopZ, e.z + (1.5f - e.z) * .7f)
            }
        }
        val sand = star("skin_blade_p")
        if (due(6, sand, 25f, "vibro_blade")) sandstorm(atk, sand, rounds[6] % 3 == 0)
    }

    fun cast(sid: String, count: Int, x: Float, target: LiveEnemy, atk: Float, mul: Float) {
        val tx = target.x
        val tz = target.z
        when (sid) {
            "thermo" -> if (count % 2 == 0) {
                val pixel = star("skin_thermo_g2")
                if (pixel > 0) {
                    val closest = sim.enemies.filter { it.alive() }.minByOrNull { hypot(it.x - x, it.z - WALL_Z) } ?: target
                    shot(x, closest, atk * 1.5f * mul, minOf(pixel, 4), true)
                }
                val flame = star("skin_thermo_g4")
                if (flame > 0) {
                    repeat(3) { i ->
                        val lane = (tx + (i - 1) * .44f).coerceIn(-.95f, .95f)
                        flash(EffectKind.BEAM, lane, WALL_Z, 0xFFFF9855, .12f, lane, SPAWN_Z, 2f)
                        each { e ->
                            if (abs(e.x - lane) < .12f + e.hitRadius) hit(e, atk * (1.25f + .25f * flame), ElementType.FIRE, sid)
                        }
                        every(.2f, 10) {
                            each { e ->
                                if (abs(e.x - lane) < .12f + e.hitRadius) hit(e, atk * (1.25f + .25f * flame), ElementType.FIRE, sid)
                            }
                        }
                    }
                }
            }
            "cryo" -> {
                val frost = star("skin_cryo_g4")
                if (frost > 0) {
                    // This star bonus belongs to the original target once per cast. The trail
                    // follows each travelling cone and only applies its own slow and frostbite.
                    sim.applyNonGemPercent(target, target.maxHp * (.0025f + .0075f * frost), ElementType.ICE, sid)
                }
            }
            "crawler" -> {
                val gold = star("skin_crawler_g1")
                val magnet = star("skin_crawler_g4")
                for (lane in -2..2) {
                    if (gold > 0 && count % 8 == 0) vehicle(lane * .4f, 1, atk * (.25f + .25f * gold))
                    if (magnet > 0 && count % 4 == 0) vehicle(lane * .4f, 4, atk * (.8f + .2f * magnet))
                }
            }
            "antimatter" -> beams(count, tx, atk, mul)
            "quantum_orb" -> {
                val ripple = star("skin_quantum_g4")
                if (ripple > 0 && count % 3 == 0) repeat(3) { i ->
                    val lane = (tx + (i - 1) * .42f).coerceIn(-.95f, .95f)
                    flash(EffectKind.SHOCKWAVE, lane, tz, 0xFF49CFFF, .38f, seconds = 5f)
                    every(.5f, 10) { n ->
                        around(lane, tz, .38f) { e ->
                            hit(e, atk * (4.25f + ripple * .75f), ElementType.ELECTRIC, sid)
                            e.shockTimer = maxOf(e.shockTimer, sim.negativeDuration(e, 2f))
                        }
                        if (n % 4 == 0 && i == 1) repeat(2) {
                            chain(lane, tz, -1, 4, atk * (2f + ripple * .5f))
                        }
                    }
                }
            }
        }
    }

    private fun shot(x: Float, target: LiveEnemy, damage: Float, pierce: Int, pixel: Boolean) {
        val origin = WALL_Z + .08f
        val dx = target.x - x
        val dz = maxOf(.02f, target.z - origin)
        val scale = 1.5f / hypot(dx, dz)
        sim.emitSkinShot(LiveBullet(sim.skinEffectId(), x, origin, .2f, dx * scale, dz * scale,
            damage = damage, element = ElementType.FIRE, colorHex = if (pixel) 0xFFF472B6 else 0xFFFF8028,
            pierceLeft = pierce, canSplit = false, visualScale = if (pixel) 1.45f else 1.1f,
            sourceSkill = "thermo", life = 2.5f, hitWidth = .09f, aoeRadius = .38f, isSuper = pixel,
            isSplitChild = true, skillMetaLv = sim.skillLevels["thermo"] ?: 1))
    }

    fun blastMark(target: LiveEnemy) {
        val star = star("skin_thermo_g3")
        if (star == 0 || !target.alive()) return
        target.skinMarks = target.skinMarks xor 1
        if (target.skinMarks and 1 != 0) return
        val x = target.x
        val z = target.z
        flash(EffectKind.METEOR, x, z, 0xFFFF952E, .49f)
        val damage = sim.effectiveAtk() * SKIN_PROC_SCALE * (2f + star)
        around(x, z, .49f) { e ->
            hit(e, damage, ElementType.FIRE, "thermo")
            sim.applyControl(e, ControlType.STUN, .3f * star - .1f)
        }
    }

    private inline fun segment(x: Float, z: Float, endX: Float, endZ: Float, width: Float, proc: (LiveEnemy) -> Unit) {
        val dx = endX - x
        val dz = endZ - z
        val len2 = maxOf(.0001f, dx * dx + dz * dz)
        each { e ->
            val f = (((e.x - x) * dx + (e.z - z) * dz) / len2).coerceIn(0f, 1f)
            val rx = e.x - (x + dx * f)
            val rz = e.z - (z + dz * f)
            if (rx * rx + rz * rz <= (width + e.hitRadius) * (width + e.hitRadius)) proc(e)
        }
    }

    private fun beams(count: Int, center: Float, atk: Float, mul: Float) {
        val parallel = star("skin_antimatter_g1")
        val pull = star("skin_antimatter_g2")
        val reflect = star("skin_antimatter_g3")
        val ray = star("skin_antimatter_g4")
        val dragon = star("skin_prism_dragon")
        if (pull > 0) each { e ->
            if (abs(e.x - center) < .22f + .05f * pull + e.hitRadius && sim.canApplyControl(e, ControlType.PULL)) e.x += (center - e.x) * .8f
        }
        fun beam(x: Float, z: Float, endX: Float, endZ: Float, scale: Float) {
            flash(EffectKind.BEAM, x, z, 0xFFFFDB74, .13f, endX, endZ)
            segment(x, z, endX, endZ, .13f) { hit(it, atk * mul * scale, ElementType.ENERGY, "antimatter") }
        }
        if (parallel > 0) {
            val factor = when (parallel) { 1 -> .6f; 2 -> .8f; 3 -> .5f; 4 -> .75f; else -> 1f }
            val side = if (center >= 0) -.27f else .27f
            val x = center + side
            beam(x, WALL_Z, x, SPAWN_Z, factor)
            if (parallel >= 3) {
                val other = (center - side).coerceIn(-.98f, .98f)
                beam(other, WALL_Z, other, SPAWN_Z, factor)
            }
        }
        if (reflect > 0) {
            var x = center
            var z = SPAWN_Z
            repeat(1 + (reflect - 1) / 2) { i ->
                val nx = if (x > 0f) -.96f else .96f
                val nz = if (z == SPAWN_Z) WALL_Z else SPAWN_Z
                beam(x, z, nx, nz, 1f + (i + 1) * (.10f + .05f * reflect))
                x = nx
                z = nz
            }
        }
        if (ray > 0) {
            flash(EffectKind.BEAM, center, WALL_Z, 0xFFFF9E54, .10f, center, SPAWN_Z, 3f)
            every(.2f, 15) {
                each { e ->
                    if (abs(e.x - center) < .10f + e.hitRadius) hit(e, atk * (2.625f + .375f * ray), ElementType.ENERGY, "antimatter")
                }
            }
        }
        if (dragon == 0 || count % 3 != 0) return
        val lanes = 6 + (dragon - 1) * 3 / 2
        repeat(lanes) { i ->
            val lane = (i + .5f) * 2f / lanes - 1f
            flash(EffectKind.BEAM, lane, WALL_Z, 0xFFFACC15, .08f, lane, SPAWN_Z, .6f)
            each { e ->
                if (abs(e.x - lane) <= .08f + e.hitRadius) {
                    hit(e, atk * (10f + 2f * dragon), ElementType.ENERGY, "antimatter")
                    lock(e, .75f + .25f * dragon)
                    if (dragon == 5 && e.hp < e.maxHp * (if (e.isBoss) .02f else .05f))
                        sim.applyNonGemPercent(e, e.hp + e.shield + 1f, ElementType.ENERGY, "antimatter")
                }
            }
        }
        if (count % 9 == 0) {
            sim.emitSkinField(LivePool(sim.skinEffectId(), center, 1.5f, .92f, PoolKind.FIRE, 5f, 5f, atk, hitsFlying = true, thermoPool = true))
            every(.5f, 10) { around(center, 1.5f, .92f) { vulnerable(it, 1f, .2f) } }
        }
    }

    private fun vehicle(x: Float, variant: Int, power: Float) {
        sim.emitSkinVehicle(LiveCrawler(sim.skinEffectId(), x.coerceIn(-.90f, .90f), WALL_Z + .04f,
            1.05f * CRAWLER_SPEED_SCALE, power, leavesFire = variant == 2).also { it.skinVariant = variant })
    }

    fun crush(c: LiveCrawler, target: LiveEnemy) {
        val flame = star("skin_crawler_g2")
        if (flame == 0) return
        val contactsHere = c.contacts ?: HashSet<Int>().also { c.contacts = it }
        if (!contactsHere.add(target.id) || ++contacts % 48 != 0) return
        val lane = c.x
        val power = sim.effectiveSkillAtk(ElementType.PHYSICAL) * SKIN_PROC_SCALE * (.15f + .03f * flame)
        // The live crawler list is currently being iterated.
        every(.001f, 1) { vehicle(lane, 2, power) }
    }

    fun auxiliaryCrawler(c: LiveCrawler, dt: Float) {
        c.fireTrailTick -= dt
        if (c.fireTrailTick > 0f) return
        c.fireTrailTick += .5f
        if (c.leavesFire) sim.emitSkinField(LivePool(sim.skinEffectId(), c.x, c.z, .2f, PoolKind.FIRE, 5f, 5f,
            c.damagePerSec * 2f, thermoPool = true))
        each { e ->
            if (!e.aboveGround && abs(e.x - c.x) < .23f + e.hitRadius && abs(e.z - c.z) < .24f + e.hitRadius) {
                if (c.skinVariant == 5 && e.shield > 0f && sim.skinRoll() < .30f) e.preciseShield = 0.0
                hit(e, c.damagePerSec, ElementType.PHYSICAL, "crawler")
                if (c.leavesFire) ignite(e, 5f, c.damagePerSec * 2f)
                else sim.applyControl(e, ControlType.KNOCKBACK, if (c.skinVariant == 1) .35f else .15f)
            }
        }
    }

    fun throwCargo(c: LiveCrawler, dt: Float) {
        val st = star("skin_crawler_g3")
        if (st == 0) return
        c.sprayIn -= dt
        if (c.sprayIn > 0f) return
        c.sprayIn += 1.35f
        val x = c.x
        val z = c.z
        val atk = sim.effectiveSkillAtk(ElementType.PHYSICAL) * SKIN_PROC_SCALE
        when ((sim.skinRoll() * 3).toInt()) {
            0 -> {
                sim.emitCoalescedBoom(x, z, .42f, 0xFFFF793D, .35f)
                around(x, z, .42f) { e ->
                    hit(e, atk * (.7f + st * .3f), ElementType.PHYSICAL, "crawler")
                }
            }
            1 -> {
                flash(EffectKind.SHOCKWAVE, x, z, 0xFFBF8D59, .45f, seconds = 3f)
                var ignited = false
                every(.5f, 6) {
                    around(x, z, .45f) { e ->
                        if (!e.aboveGround) {
                            sim.applyControl(e, ControlType.SLOW, 1f)
                            if (!ignited && e.burnTimer > 0f) {
                                sim.emitSkinField(LivePool(sim.skinEffectId(), x, z, .45f, PoolKind.FIRE, 3f, 3f, atk, thermoPool = true))
                                ignited = true
                            }
                        }
                    }
                }
            }
            else -> {
                flash(EffectKind.SHOCKWAVE, x, z, 0xFF795CFF, .64f, seconds = 1.5f + st * .5f)
                every(.25f, 6 + st * 2) {
                    around(x, z, .64f) { e ->
                        if (!e.aboveGround && sim.canApplyControl(e, ControlType.PULL)) {
                            e.x += (x - e.x) * .22f
                            e.z = maxOf(e.wallStopZ, e.z + (z - e.z) * .22f)
                        }
                    }
                }
            }
        }
    }

    fun hit(skill: String, target: LiveEnemy, hits: Int, atk: Float) {
        when (skill) {
            "thermo" -> {
                val volley = star("cmd_crimson")
                if (volley > 0 && hits % 12 == 0) {
                    // Appending inside bullet collision would mutate the traversal and refire on a child hit.
                    every(.08f, volley) {
                        val focus = if (target.alive()) target else sim.enemies.firstOrNull { it.alive() }
                        if (focus != null) for (x in listOf(-.18f, .18f)) shot(x, focus, atk * 1.5f, 1, false)
                    }
                }
            }
            "cryo" -> {
                val storm = star("cmd_glacier")
                if (storm > 0 && hits % 32 == 0) {
                    val center = sim.enemies.filter { it.alive() }.map { it.z }.average()
                    val z = if (center.isFinite()) center.toFloat() else target.z
                    sim.emitSkinField(LivePool(sim.skinEffectId(), 0f, z, .66f, PoolKind.ICE, 4.2f, 4.2f,
                        atk * (.7f + storm * .25f), hitsFlying = true))
                    around(0f, z, .66f) { sim.applyIceFreeze(it, .75f + .25f * storm) }
                }
                val gem = star("skin_cryo_g2")
                if (gem > 0 && crystals < 3) {
                    val index = crystals++
                    val x = target.x
                    val z = target.z
                    every(.2f, 10) { n ->
                        val angle = index * 2.094395f + n * .628319f
                        val cx = (if (target.alive()) target.x else x) + .14f * cos(angle)
                        val cz = (if (target.alive()) target.z else z) + .14f * sin(angle)
                        flash(EffectKind.PING, cx, cz, 0xFFB2EDFF, .06f)
                        around(cx, cz, .09f) { e ->
                            if (hit(e, atk * (.05f * gem), ElementType.ICE, skill) != 0f) sim.applyFrostbite(e, 2)
                        }
                        if (n == 10) crystals--
                    }
                }
            }
            "arc" -> thunder(target, hits, atk)
            "quantum_orb" -> sphere(target, hits, atk)
            "vibro_blade" -> blade(target, hits, atk)
        }
    }

    private fun thunder(t: LiveEnemy, hits: Int, atk: Float) {
        val chain = star("cmd_volt")
        if (chain > 0 && hits % 12 == 0) each { e ->
            flash(EffectKind.LIGHTNING, e.x, e.z, 0xFF8EA4FF, .15f)
            val damage = atk * (1.2f + .4f * chain)
            e.loseShield(damage * 2f)
            hit(e, damage, ElementType.ELECTRIC, "arc")
            sim.applyControl(e, ControlType.PARALYZE, 1f)
        }
        if (!t.alive()) return
        val ring = star("skin_arc_g2")
        if (ring > 0) {
            t.skinMarks = t.skinMarks xor 2
            if (t.skinMarks and 2 == 0) {
                val x = t.x
                val z = t.z
                flash(EffectKind.SHOCKWAVE, x, z, 0xFF90CBFF, .32f)
                repeat(2) {
                    around(x, z, .32f) { hit(it, atk * .05f * ring, ElementType.ELECTRIC, "arc", crit = true) }
                }
            }
        }
        val mark = star("skin_arc_g3")
        if (mark > 0) {
            if (t.skinMarks and 4 != 0) {
                t.skinMarks = t.skinMarks and 4.inv()
                every(.1f, 6) {
                    if (t.alive()) {
                        flash(EffectKind.LIGHTNING, t.x, t.z, 0xFFAC81FF, .14f)
                        hit(t, atk * (.5f + .1f * mark), ElementType.ELECTRIC, "arc")
                    }
                }
            } else if (sim.skinRoll() < .3f) t.skinMarks = t.skinMarks or 4
        }
        val drum = star("skin_arc_g4")
        if (drum > 0) {
            vulnerable(t, 12f, when (drum) { 1 -> .20f; 2 -> .24f; 3 -> .28f; 4 -> .32f; else -> .35f })
            around(t.x, t.z, .42f) { sim.applyControl(it, ControlType.PARALYZE, .9f) }
        }
    }

    private fun chain(x: Float, z: Float, from: Int, jumps: Int, damage: Float) {
        var px = x
        var pz = z
        var last = from
        repeat(jumps) {
            var candidate: LiveEnemy? = null
            var best = Float.POSITIVE_INFINITY
            each { e ->
                val dx = px - e.x
                val dz = pz - e.z
                val dist = dx * dx + dz * dz
                if (e.id != last && dist < best) {
                    candidate = e
                    best = dist
                }
            }
            val next = candidate ?: return
            flash(EffectKind.BEAM, px, pz, 0xFF9A9CFF, .055f, next.x, next.z)
            hit(next, damage, ElementType.ELECTRIC, "quantum_orb")
            sim.applyControl(next, ControlType.PARALYZE, .55f)
            px = next.x
            pz = next.z
            last = next.id
        }
    }

    fun orbChain(target: LiveEnemy, remaining: Int) {
        val st = star("skin_quantum_g3")
        if (st > 0 && remaining > 0) chain(target.x, target.z, target.id, remaining,
            sim.effectiveAtk() * SKIN_PROC_SCALE * (3f + st))
    }

    private fun sphere(target: LiveEnemy, hits: Int, atk: Float) {
        val x = target.x
        val z = target.z
        val grid = star("skin_quantum_g1")
        if (grid > 0 && hits % 30 == 0) {
            for (e in sim.enemies.filter { it.alive() }.take(10)) {
                flash(EffectKind.BEAM, x, z, 0xFFBD95FF, .06f, e.x, e.z)
                hit(e, atk * (1f + grid * .5f), ElementType.ELECTRIC, "quantum_orb")
                sim.applyControl(e, ControlType.PARALYZE, when (grid) { 1 -> 1f; 2 -> 1.4f; 3 -> 1.8f; 4 -> 2.15f; else -> 2.5f })
            }
        }
        val globe = star("skin_quantum_g2")
        if (globe > 0 && spheres < 3 && sim.skinRoll() < .2f) {
            spheres++
            sim.emitCoalescedBoom(x, z, .36f, 0xFF60A5FA, .34f)
            every(1f, 3) { i ->
                flash(EffectKind.LIGHTNING, x, z, 0xFF60A5FA, .36f)
                around(x, z, .36f) { e ->
                    hit(e, atk * 3f * globe, ElementType.ELECTRIC, "quantum_orb")
                    sim.applyControl(e, ControlType.PARALYZE, .5f)
                }
                if (i == 3) spheres--
            }
        }
        val fish = star("skin_quantum_p")
        if (fish > 0) {
            around(x, z, .32f) { hit(it, atk * (5f + fish), ElementType.ELECTRIC, "quantum_orb") }
            if (sim.skinRoll() < .30f) {
                every(.25f, 12) {
                    if (target.alive()) around(target.x, target.z, .36f) { e ->
                        if (fish >= 5) e.netSec = .4f
                        sim.applyControl(e, ControlType.SLOW, .4f)
                    }
                }
            }
        }
    }

    fun consumeBladeCharge(): Boolean {
        if (charges <= 0) return false
        charges--
        return true
    }

    private fun blade(target: LiveEnemy, hits: Int, atk: Float) {
        val gust = star("skin_blade_g1")
        if (gust > 0 && hits % 36 == 0) {
            every(.12f, gust) {
                repeat(3) { n ->
                    val x = (n - 1) * .65f
                    flash(EffectKind.WIND_BLADE, x, WALL_Z, 0xFF62EDFF, .34f, x, SPAWN_Z)
                    each { e ->
                        if (abs(e.x - x) < .34f + e.hitRadius) {
                            hit(e, atk * (1.2f + gust * .4f), ElementType.WIND, "vibro_blade")
                            sim.applyGrievous(e, 5f)
                        }
                    }
                }
            }
        }
        val tide = star("skin_blade_g2")
        if (tide > 0) {
            val victims = sim.enemies.filter { it.alive() && it.id != target.id }
                .sortedBy { abs(it.x - target.x) + abs(it.z - target.z) }.take(3)
            repeat(3) { i ->
                val e = if (victims.isEmpty()) target else victims[i % victims.size]
                flash(EffectKind.WIND_BLADE, target.x, target.z, 0xFF62E9FB, .08f, e.x, e.z)
                hit(e, atk * (.42f + tide * .18f), ElementType.WIND, "vibro_blade")
            }
        }
        val rabbit = star("skin_blade_g3")
        if (rabbit > 0 && hits % (17 - rabbit * 2) == 0) charges++
        val beetle = star("skin_blade_g4")
        if (beetle > 0) {
            beetles.add(target.x to target.z)
            val need = when (beetle) { 1 -> 15; 2 -> 14; 3 -> 12; 4 -> 11; else -> 10 }
            if (beetles.size < need) return
            for ((x, z) in beetles) {
                flash(EffectKind.WIND_BLADE, x, z, 0xFFFFD356, .07f, 0f, WALL_Z)
                segment(x, z, 0f, WALL_Z, .07f) { e ->
                    hit(e, atk * 10f, ElementType.WIND, "vibro_blade")
                    sim.applyControl(e, ControlType.STUN, 1f)
                }
            }
            beetles.clear()
            sim.replenishWallShield(when (beetle) { 1 -> .05f; 2 -> .06f; 3 -> .07f; 4 -> .085f; else -> .10f }, 1f)
        }
    }

    private fun sandstorm(atk: Float, st: Int, river: Boolean) {
        val waves = 11 + st
        repeat(waves) { i ->
            val angle = 6.283185f * i / waves
            val x = cos(angle)
            val z = 1.5f + 1.35f * sin(angle)
            flash(EffectKind.WIND_BLADE, x, z, 0xFFFFD184, .12f, 0f, 1.5f)
            segment(x, z, 0f, 1.5f, .12f) { e ->
                hit(e, atk * (1f + st * .25f), ElementType.WIND, "vibro_blade")
                if (e.grievousTimer > 0f)
                    sim.applyNonGemPercent(e, e.maxHp * (.0075f + st * .0025f), ElementType.WIND, "vibro_blade")
            }
        }
        if (river) {
            flash(EffectKind.BEAM, 0f, WALL_Z, 0xFFFFBE45, .44f, 0f, SPAWN_Z, 15f)
            each { if (abs(it.x) < .44f + it.hitRadius) it.sandSec = .51f }
            every(.5f, 30) { n ->
                each { e ->
                    if (abs(e.x) < .44f + e.hitRadius) {
                        if (n == 30) sim.applyNonGemPercent(e, e.maxHp * .03f, ElementType.WIND, "vibro_blade")
                        else e.sandSec = .51f
                    }
                }
            }
        }
    }
}
