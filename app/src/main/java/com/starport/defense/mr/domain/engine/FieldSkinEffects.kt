package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.engine.BattleSimulation.*
import com.starport.defense.mr.domain.model.ControlType
import com.starport.defense.mr.domain.model.ElementType
import kotlin.math.*

/** Skin casts share neither timers nor hit credits. Queued pulses use battle time, never render frames. */
internal class FieldSkinEffects(private val sim: BattleSimulation) {
    private class Sequence(var wait: Float, val period: Float, val count: Int, val fire: (Int) -> Unit) {
        var index = 0
    }
    private class Mine(val x: Float, val z: Float, val power: Float, var ttl: Float = 12f)
    private val sequences = ArrayList<Sequence>()
    private val mines = ArrayList<Mine>()
    private val due = mutableMapOf<String, Float>()
    private var rain = 0
    private var swords = 0
    private var windCycles = 0
    private var petals = 0
    private var orbTime = 0f
    private var orbIn = 0f
    private var orbElement = ElementType.WIND
    private var orbElements = 0
    private val atk get() = sim.effectiveAtk() * BattleSimulation.SKIN_PROC_SCALE
    private val enemies get() = sim.enemies
    private fun star(id: String) = if (sim.hasSkin(id)) sim.skinStar(id) else 0
    private fun LiveEnemy.valid() = hp > 0f && !burrowed && revivingSec <= 0f
    private fun liveTarget() = enemies.firstOrNull { it.valid() }
    private fun randomTarget(): LiveEnemy? {
        if (enemies.isEmpty()) return null
        val idx = (sim.skinRoll() * enemies.size).toInt()
        return enemies[idx].takeIf { it.valid() } ?: liveTarget()
    }
    private inline fun nearby(x: Float, z: Float, radius: Float, action: (LiveEnemy) -> Unit) {
        for (e in enemies) if (e.valid() && hypot(e.x - x, e.z - z) <= radius + e.hitRadius) action(e)
    }
    private fun strike(e: LiveEnemy, power: Float, element: ElementType, id: String) =
        sim.applyDamage(e, power, element, id, allowProc = false) != 0f
    private fun fx(kind: EffectKind, x: Float, z: Float, color: Long, r: Float, tx: Float = x, tz: Float = z, life: Float = .30f) {
        // Saturating the visual pool must not change hit schedules or consume fewer entity IDs.
        val id = sim.skinEffectId()
        if (sim.effects.size < BattleSimulation.MAX_PENDING_VFX) {
            sim.effects.add(LiveEffect(id, kind, x, z, tx, tz, r, color, life, life))
        }
    }
    private fun sequence(n: Int, period: Float, wait: Float = period, action: (Int) -> Unit) {
        sequences.add(Sequence(wait, period, n, action))
    }
    private fun schedule(id: String, period: Float) {
        if (sim.hasSkin(id)) due[id] = period
    }
    fun reset() {
        sequences.clear()
        mines.clear()
        due.clear()
        rain = 0
        swords = 0
        petals = 0
        windCycles = 0
        orbTime = 0f
        schedule("skin_zero_p", 30f)
        schedule("skin_singularity_p", 30f)
        schedule("skin_barrage_p", 8f)
        schedule("skin_napalm_p", 42.5f - 2.5f * star("skin_napalm_p"))
        schedule("skin_drone_p", 32.5f - 2.5f * star("skin_drone_p"))
    }
    fun step(dt: Float) {
        if (dt <= 0f) return
        for (i in sequences.lastIndex downTo 0) {
            val q = sequences[i]
            q.wait -= dt
            while (q.wait <= .0001f && q.index < q.count) {
                q.fire(q.index++)
                q.wait += q.period
            }
            if (q.index == q.count) sequences.removeAt(i)
        }
        for (i in mines.lastIndex downTo 0) {
            val m = mines[i]
            m.ttl -= dt
            if (m.ttl <= 0f) {
                mines.removeAt(i)
            } else if (enemies.any { it.valid() && !it.isFlying && hypot(it.x - m.x, it.z - m.z) <= .15f + it.hitRadius }) {
                explosion(m.x, m.z, .32f, m.power)
                mines.removeAt(i)
            }
        }
        if (orbTime > 0f) advanceOrb(dt)
        if (due.isEmpty() || liveTarget() == null) return
        for (entry in due.entries) {
            val remaining = entry.value - dt
            entry.setValue(if (remaining <= .0001f) remaining + periodic(entry.key, star(entry.key)) else remaining)
        }
    }
    fun slow(e: LiveEnemy, fraction: Float, time: Float) {
        if (!sim.applyControl(e, ControlType.SLOW, time)) return
        if (e.skinSlowUntil <= sim.elapsedSec || fraction >= e.skinSlow) {
            e.skinSlow = fraction
            e.skinSlowUntil = sim.elapsedSec + sim.negativeDuration(e, time)
        }
    }
    private fun pull(e: LiveEnemy, x: Float, z: Float, portion: Float) {
        if (!sim.canApplyControl(e, ControlType.PULL)) return
        e.x += (x - e.x) * portion
        e.z += (z - e.z) * portion
    }
    private fun explosion(x: Float, z: Float, r: Float, damage: Float) {
        sim.emitCoalescedBoom(x, z, r, 0xFFFF7530, .35f)
        nearby(x, z, r) { strike(it, damage, ElementType.FIRE, "napalm") }
    }
    fun cast(id: String, index: Int, target: LiveEnemy, base: Float) {
        val x = target.x
        val z = target.z
        when (id) {
            "orbital_laser" -> laser(index, target, base)
            "zero_field" -> frost(index, x, z, base)
            "singularity" -> {
                val st = star("skin_singularity_g4")
                if (st > 0 && index % 2 == 0) sequence(10, .5f, .05f) { tick ->
                    val az = .20f + .27f * tick
                    repeat(5) { j ->
                        val ax = (j - 2) * .36f
                        fx(EffectKind.WIND_BLADE, ax, az, 0xFFFFBD57, .18f)
                        for (e in enemies) {
                            if (e.hp <= 0f || e.revivingSec > 0f || hypot(e.x - ax, e.z - az) > .18f + e.hitRadius) continue
                            if (e.burrowed) { e.burrowed = false; e.y = 0f }
                            e.revealUntil = sim.elapsedSec + 5f
                            if (strike(e, base * (2.125f + .375f * st), ElementType.WIND, id)) pull(e, ax, az, .25f)
                        }
                    }
                }
            }
            "star_barrage" -> {
                val st = star("skin_barrage_g4")
                if (st > 0 && index % 3 == 0) sequence(3, .25f, .05f) { i ->
                    val ax = x + (i - 1) * .22f
                    fx(EffectKind.METEOR, ax, z, 0xFFFFAC47, .42f)
                    nearby(ax, z, .54f) { e ->
                        if (strike(e, base * (2f + st * .45f), ElementType.PHYSICAL, id)) {
                            e.vulnerableTimer = maxOf(e.vulnerableTimer, sim.negativeDuration(e, 6f))
                            e.vulnerablePct = maxOf(e.vulnerablePct, .1125f + .0375f * st)
                        }
                    }
                }
            }
            "napalm" -> oilCast(index, target, base)
        }
    }
    private fun laser(index: Int, target: LiveEnemy, base: Float) {
        val id = "orbital_laser"
        val elem = ElementType.ENERGY
        val g2 = star("skin_laser_g2")
        if (g2 > 0) {
            var last = target
            val seen = mutableSetOf(target.id)
            repeat(6) {
                val to = enemies.asSequence().filter { it.valid() && it.id !in seen }
                    .minByOrNull { hypot(it.x - last.x, it.z - last.z) } ?: return@repeat
                seen.add(to.id)
                fx(EffectKind.BEAM, last.x, last.z, 0xFF67EDFF, .045f, to.x, to.z)
                strike(to, base * .10f * g2, elem, id)
                last = to
            }
        }
        val g3 = star("skin_laser_g3")
        if (g3 > 0 && index % 2 == 0) sequence(10, .30f) {
            val focus = target.takeIf { it.valid() } ?: liveTarget() ?: return@sequence
            repeat(4) { j ->
                fx(EffectKind.BEAM, if (j % 2 == 0) -.90f else .90f, if (j < 2) .18f else 2.86f,
                    0xFF87C5FF, .035f, focus.x, focus.z)
                strike(focus, base * (.05f + g3 * .05f), elem, id)
            }
        }
        val g4 = star("skin_laser_g4")
        if (g4 > 0 && index % 4 == 0) sequence(8, .5f) {
            repeat(2) { side ->
                val to = randomTarget() ?: return@repeat
                fx(EffectKind.DRONE_STRIKE, if (side == 0) -.56f else .56f, .50f, 0xFFFFD360, .06f, to.x, to.z)
                strike(to, base * (10.5f + 1.5f * g4), elem, id)
            }
        }
        val st = star("skin_laser_p")
        if (st <= 0) return
        val count = 6 + (st - 1) / 2
        if (index % 3 == 0) sequence(count, .18f) { i ->
            val angle = i * 6.283185f / count
            val x = cos(angle) * .33f
            val z = 1.42f + sin(angle) * .33f
            for (e in enemies) if (e.valid()) pull(e, 0f, 1.42f, .25f)
            sim.emitCoalescedBoom(x, z, .68f, 0xFFFF70CE, .45f)
            nearby(x,z,.68f) { e ->
                if (strike(e, base * (16f + 4f * st), elem, id) && st == 5)
                    sim.applyNonGemPercent(e, e.maxHp * .02f, elem, id)
            }
        }
        if (index % 2 == 0) sequence(count, .17f) {
            val e = target.takeIf { it.valid() } ?: liveTarget() ?: return@sequence
            fx(EffectKind.SKY_LASER, e.x, e.z, 0xFFD395FF, .14f)
            if (strike(e, base * 2f, elem, id) && e.hp > 0f) {
                val loss = BattleSimulation.nonGemPercent(e.maxHp, .005f, sim.bonuses.panelAttack())
                e.reduceMaxHp(loss.toDouble(), subtractHp = false)
            }
        }
    }
    private fun frost(index: Int, x: Float, z: Float, base: Float) {
        val g1 = star("skin_zero_g1")
        if (g1 > 0 && index % 8 == 0) repeat(2) { i ->
            val ax = x + if (i == 0) -.16f else .16f
            fx(EffectKind.METEOR, ax, z, 0xFF64C8FF, .70f)
            nearby(ax, z, .70f) { e ->
                if (strike(e, base * (.5f + .5f * g1), ElementType.ICE, "zero_field")) sim.applyIceFreeze(e, 2f)
            }
        }
        val g2 = star("skin_zero_g2")
        if (g2 > 0) sequence(6, .11f, .02f) {
            fx(EffectKind.SHOCKWAVE, x, z, 0xFF7FF5FF, .72f)
            nearby(x, z, .72f) { strike(it, base * (.25f + .05f * g2), ElementType.ICE, "zero_field") }
        }
        val g4 = star("skin_zero_g4")
        if (g4 > 0 && index % 4 == 0) {
            val time = if (g4 == 5) 1.5f else .9f + .1f * g4
            fx(EffectKind.BEAM, x - .70f, z, 0xFF42DDFF, .09f, x + .70f, z, time)
            sequence(3, .15f, .02f) {
                nearby(x, z, .74f) { strike(it, base * (7f + g4), ElementType.ICE, "zero_field") }
            }
            sequence((time * 10f).roundToInt(), .1f, .01f) {
                nearby(x,z,.74f) { if (!it.isFlying) sim.applyControl(it, ControlType.STUN, .11f) }
            }
        }
    }
    fun windTick(p: LivePool, dt: Float) {
        val st = star("skin_singularity_g2")
        if (st == 0) return
        p.windRingIn -= dt
        if (p.windRingIn > .0001f) return
        p.windRingIn += 5f
        fx(EffectKind.SHOCKWAVE, p.x, p.z, 0xFF9DCAFF, .82f)
        nearby(p.x, p.z, .82f) { e ->
            e.windSource = p.id
            if (strike(e, atk * (1.5f + .5f * st), ElementType.WIND, "singularity")) pull(e, p.x, p.z, .55f)
        }
    }
    fun windContact(p: LivePool, e: LiveEnemy) {
        e.windSource = p.id
        val st = star("skin_singularity_g3")
        if (st == 0) return
        val seen = p.windSeen ?: HashSet<Int>().also { p.windSeen = it }
        if (!seen.add(e.id) || seen.size % 25 != 0) return
        val x = p.x
        val z = p.z
        sequence(6, .5f) { tick ->
            val radius = .14f + tick * .14f
            fx(EffectKind.WIND_BLADE, x, z, 0xFF8AD8FD, radius)
            nearby(x, z, radius + .09f) { enemy ->
                if (hypot(enemy.x - x, enemy.z - z) >= radius - .10f - enemy.hitRadius)
                    strike(enemy, atk * (.35f + .05f * st), ElementType.WIND, "singularity")
            }
        }
    }
    fun windKill(e: LiveEnemy) {
        val st = star("skin_singularity_g1")
        if (st == 0) return
        val p = sim.pools.firstOrNull { it.id == e.windSource && it.kind == PoolKind.VORTEX } ?: return
        val extra = minOf(.50f * st, 4.5f * st - p.windLifeAdded)
        if (extra <= 0f) return
        p.windLifeAdded += extra
        p.life += extra
        e.windSource = -1
    }
    fun cross(x: Float, z: Float) {
        val st = star("skin_barrage_g2")
        if (st == 0) return
        sequence(1, .16f) {
            fx(EffectKind.BEAM, x - .86f, z, 0xFFFF6545, .09f, x + .86f, z)
            fx(EffectKind.BEAM, x, z - .86f, 0xFFFF6545, .09f, x, z + .86f)
            nearby(x,z,.86f) { e ->
                if (minOf(abs(e.x - x), abs(e.z - z)) <= .14f + e.hitRadius)
                    strike(e, atk * (.75f + .25f * st), ElementType.PHYSICAL, "star_barrage")
            }
        }
    }
    private fun oilCast(index: Int, target: LiveEnemy, base: Float) {
        val g1 = star("skin_napalm_g1")
        if (g1 > 0 && index % 12 == 0) {
            explosion(0f, .45f, .90f, base * (2.5f + .50f * g1))
            nearby(0f, .45f, .90f) { if (!it.isFlying) sim.applyControl(it, ControlType.KNOCKBACK, .6f + .2f * g1) }
        }
        val g4 = star("skin_napalm_g4")
        if (g4 > 0 && index % 3 == 0) {
            repeat(3) { i ->
                var current = enemies.getOrNull(i)?.takeIf { it.valid() } ?: target
                sequence(3, .25f) {
                    explosion(current.x, current.z, .35f, base * (5.4f + .6f * g4))
                    current = enemies.firstOrNull { it !== current && it.valid() && !it.isFlying } ?: current
                }
            }
        }
    }
    fun oilImpact(x: Float, z: Float) {
        val st = star("skin_napalm_g2")
        if (st <= 0) return
        val landing = (z + .45f).coerceAtMost(BattleSimulation.SPAWN_Z)
        fx(EffectKind.MISSILE_ARC, x, z, 0xFFFF8844, .09f, x, landing)
        sequence(1, .25f) {
            sim.emitSkinField(LivePool(sim.skinEffectId(), x, landing, .41f, PoolKind.FIRE, 4f, 4f, atk * (4.5f + .5f * st) / 4f))
        }
    }
    fun expire(p: LivePool) {
        if (p.nativeNapalm) {
            val st = star("skin_napalm_g3")
            if (st > 0) repeat(5) { i ->
                val angle = 1.256637f * i
                val x = (p.x + .18f * cos(angle)).coerceIn(-.92f, .92f)
                val z = (p.z + .18f * sin(angle)).coerceIn(BattleSimulation.WALL_Z, BattleSimulation.SPAWN_Z)
                mines.add(Mine(x,z,atk * (7f + st)))
                fx(EffectKind.PING, x, z, 0xFFFF7A42, .08f)
            }
        }
        if (p.nativeZeroField) {
            val st = star("skin_zero_g3")
            if (st > 0) sequence(8, .15f) {
                fx(EffectKind.SHOCKWAVE, p.x, p.z, 0xFFA8DEFF, p.radius)
                nearby(p.x, p.z, p.radius) { e ->
                    if (strike(e, atk * (1.25f + .25f * st), ElementType.ICE, "zero_field")) {
                        slow(e, .05f + .05f * st, 1.5f)
                        sim.applyFrostbite(e, 1, 10f)
                    }
                }
            }
        }
    }
    fun hit(id: String, target: LiveEnemy, hits: Int, base: Float) {
        val x = target.x
        val z = target.z
        val physical = ElementType.PHYSICAL
        if (id == "star_barrage") {
            val g1 = star("skin_barrage_g1")
            if (g1 > 0 && hits % 18 == 0) sequence(2, .20f, .04f) {
                val radius = if (g1 == 5) .78f else .55f
                fx(EffectKind.METEOR, x, z, 0xFFFFCC42, radius)
                nearby(x, z, radius) { if (strike(it, base * (.25f + .25f * g1), physical, id)) sim.applyControl(it, ControlType.STUN, 3f) }
            }
            val g3 = star("skin_barrage_g3")
            if (g3 > 0 && hits % 15 == 0) sequence(12, .25f) {
                val ax = x + sim.skinRoll() * .4f - .2f
                fx(EffectKind.METEOR, ax, z, 0xFFFF893D, .40f)
                nearby(ax, z, if (g3 == 5) .65f else .4f) { if (strike(it, base * (3f + g3), physical, id)) sim.applyControl(it, ControlType.STUN, 1f) }
            }
            return
        }
        if (id != "swarm_drone") return
        val g1 = star("skin_drone_g1")
        if (g1 > 0 && hits % 36 == 0) sim.drones.add(LiveDrone(sim.skinEffectId(), x, z, 0f, 10f,
            damageMultiplier = (.2f + .2f * g1) * BattleSimulation.SKIN_PROC_SCALE, isSecondary = true, pineapple = true))
        val g2 = star("skin_drone_g2")
        if (g2 > 0 && hits % 30 == 0) {
            repeat(6) { i ->
                val a = 1.0472f * i
                fx(EffectKind.WIND_BLADE, x, z, 0xFFBFEDFF, .10f, x + .92f * cos(a), z + .92f * sin(a))
            }
            nearby(x, z, .92f) { e ->
                val a = atan2(e.z - z, e.x - x)
                val diff = a - round(a / 1.0472f) * 1.0472f
                if (abs(sin(diff)) * hypot(e.x - x, e.z - z) <= .10f + e.hitRadius)
                    strike(e, base * (.4f + .4f * g2), physical, id)
            }
        }
        val g4 = star("skin_drone_g4")
        if (g4 > 0 && target.valid()) {
            if (target.bleedTimer <= 0f) target.droneThorns = 0
            target.droneThorns++
            target.bleedTimer = maxOf(target.bleedTimer, sim.negativeDuration(target, 5f))
            target.bleedDps = maxOf(target.bleedDps, base * .1f * target.droneThorns)
            if (target.droneThorns >= 20) {
                target.droneThorns = 0
                sim.applyNonGemPercent(target, target.maxHp * (.0075f + .0025f * g4), physical, id)
            }
        }
    }
    fun saw(d: LiveDrone, dt: Float) {
        val st = star("skin_drone_g3")
        if (st == 0) return
        d.sawIn -= dt
        while (d.sawIn <= .0001f) {
            d.sawIn += .30f
            repeat(4) { i ->
                val angle = d.angle + 1.5708f * i
                val x = d.x + cos(angle) * .20f
                val z = d.z + sin(angle) * .20f
                fx(EffectKind.WIND_BLADE, x, z, 0xFFFFECA9, .10f, life = .18f)
                nearby(x, z, .11f) { strike(it, atk * (1.5f + .5f * st), ElementType.PHYSICAL, "swarm_drone") }
            }
        }
    }
    private fun periodic(id: String, st: Int): Float {
        when (id) {
            "skin_zero_p" -> {
                val boss = enemies.firstOrNull { it.isBoss && it.valid() }
                if (boss != null && enemies.count { it.valid() } == 1) {
                    sequence(5, .36f, .02f) { i ->
                        fx(EffectKind.METEOR, boss.x, boss.z, 0xFF73E3FF, .36f)
                        if (strike(boss, atk * (2.5f + .5f * st) * (1f + i * .25f), ElementType.ICE, "zero_field") && st == 5)
                            sim.applyNonGemPercent(boss, boss.missingHp * .03f, ElementType.ICE, "zero_field")
                    }
                } else {
                    for (e in enemies) if (e.valid() && strike(e, atk * (3.5f + .5f * st), ElementType.ICE, "zero_field")) {
                        sim.applyControl(e, ControlType.KNOCKBACK, .75f)
                        sim.applyControl(e, ControlType.DEEP_FREEZE, 2f)
                    }
                    sim.emitSkinField(LivePool(sim.skinEffectId(), 0f, 1.50f, 1.7f, PoolKind.ICE, 6f, 6f, atk))
                }
                return 30f
            }
            "skin_singularity_p" -> {
                sequence(9 + st, .50f, .01f) {
                    fx(EffectKind.SHOCKWAVE, 0f, .55f, 0xFF50EAB7, .92f)
                    for (e in enemies) if (e.valid() && strike(e, atk * (4.5f + .5f * st), ElementType.WIND, "singularity")) {
                        slow(e, .55f + .05f * st, .65f)
                        sim.applyControl(e, ControlType.KNOCKBACK, .20f)
                    }
                }
                if (++windCycles % 2 == 0) {
                    orbTime = 10f
                    orbElement = ElementType.WIND
                    orbElements = 0
                    orbIn = 1f
                }
                return 30f
            }
            "skin_barrage_p" -> {
                val e = enemies.filter { it.valid() }.maxByOrNull { it.maxHp }
                if (e != null) {
                    fx(EffectKind.SKY_LASER, e.x, e.z, 0xFFFFD44A, .30f)
                    if (strike(e, atk * (5f + st) * (if (e.isBoss) 2f else 1f), ElementType.PHYSICAL, "star_barrage") &&
                        !e.isBoss && !e.isElite) sim.applyControl(e, ControlType.STUN, 2f)
                }
                if (++swords >= if (st == 5) 5 else 6) {
                    swords = 0
                    fx(EffectKind.SHOCKWAVE, 0f, 1.35f, 0xFFFFE082, 1.4f)
                    for (enemy in enemies) if (enemy.valid() && strike(enemy, atk * (25f + 5f * st), ElementType.PHYSICAL, "star_barrage")) {
                        enemy.shockTimer = maxOf(enemy.shockTimer, sim.negativeDuration(enemy, 5f))
                    }
                }
                return 8f
            }
            "skin_napalm_p" -> {
                val count = 1 + (sim.skinRoll() * 5).toInt()
                repeat(count) {
                    val e = randomTarget() ?: return@repeat
                    sim.emitSkinField(LivePool(sim.skinEffectId(), e.x, e.z, .42f, PoolKind.FIRE, 4f, 4f, atk * 2f, nativeNapalm = true))
                }
                if (rain == 0) rain = count else {
                    if (rain == count) {
                        sim.emitCoalescedBoom(0f, 1.35f, 1.25f, 0xFFFF9761, .70f)
                        for (e in enemies) if (e.valid() && strike(e, atk * (25f + st * 5f), ElementType.FIRE, "napalm"))
                            sim.applyNonGemPercent(e, e.maxHp * (.0075f + st * .0025f), ElementType.FIRE, "napalm")
                    } else {
                        val factor = if (st == 5 && sim.skinRoll() < .15f) 0f else 1f - (.125f + st * .025f)
                        for (skill in sim.activeSkills) sim.cooldowns[skill] = (sim.cooldowns[skill] ?: 0f) * factor
                    }
                    rain = 0
                }
                return 42.5f - st * 2.5f
            }
            "skin_drone_p" -> {
                val wine = ++petals % 2 == 0
                sequence(8, .50f, .02f) { i ->
                    fx(EffectKind.SHOCKWAVE, 0f, 1.4f, 0xFFFFD249, 1.25f)
                    if (i == 0 && wine) repeat(if (st == 5) 2 else 1) { j ->
                        sim.drones.add(LiveDrone(sim.skinEffectId(), j - .5f, .55f, 0f, 8f, isSecondary = true))
                    }
                    for (e in enemies) if (e.valid() && strike(e, atk * (4.5f + .5f * st), ElementType.PHYSICAL, "swarm_drone")) {
                        e.evasionDown = .075f + st * .025f
                        e.evasionDownUntil = sim.elapsedSec + sim.negativeDuration(e, 4f)
                        if (wine && i == 0 && !e.isBoss && !e.isElite) e.dazedUntil = sim.elapsedSec + sim.negativeDuration(e, 8f)
                    }
                }
                return 32.5f - st * 2.5f
            }
            else -> error(id)
        }
    }
    private fun advanceOrb(dt: Float) {
        orbTime -= dt
        orbIn -= dt
        if (orbIn > .0001f) return
        orbIn += 1f
        val st = star("skin_singularity_p")
        val focus = liveTarget() ?: return
        nearby(focus.x, focus.z, .70f) { e ->
            val next = when {
                e.burnTimer > 0f && orbElements and 1 == 0 -> ElementType.FIRE
                e.shockTimer > 0f && orbElements and 2 == 0 -> ElementType.ELECTRIC
                (e.frostbiteStacks > 0 || e.isFrozenAny) && orbElements and 4 == 0 -> ElementType.ICE
                else -> null
            }
            if (next != null) {
                orbElement = next
                orbElements = orbElements or when (next) { ElementType.FIRE -> 1
                    ElementType.ELECTRIC -> 2
                    else -> 4 }
                orbTime = 10f
            }
            val fraction = if (st == 5) .025f else .0095f + st * .003f
            sim.applyNonGemPercent(e, e.maxHp * fraction, orbElement, "singularity")
        }
        fx(EffectKind.SHOCKWAVE, focus.x, focus.z, 0xFF56DBCD, .70f)
    }
}
