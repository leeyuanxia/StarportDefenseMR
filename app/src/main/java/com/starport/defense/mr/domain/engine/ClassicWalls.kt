package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.catalog.WallTuning
import com.starport.defense.mr.domain.engine.BattleSimulation.*
import com.starport.defense.mr.domain.model.ControlType
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.WallCooldownHud
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Normal wall effects 01–14. Each equipped source owns its cooldown, hit tests and shield credit. */
internal class ClassicWalls(private val sim: BattleSimulation) {
    private companion object {
        const val FRONT = BattleSimulation.WALL_CONTACT_Z
        const val BACK = BattleSimulation.SPAWN_Z
        const val HALF_WIDTH = .88f
        const val MID = (FRONT + BACK) * .5f
        // The existing Lv.90 defense teleport maps 300 table units to 1.15 arena units.
        const val UNIT = 1.15f / 300f
        const val EPS = .00001
        const val GOLD = 0xFFFFC660L
        const val BLUE = 0xFF70DBFFL
        const val RED = 0xFFFF7234L
        const val LASER = 0xFFFF648FL
        private val ids = Array(15) { "wall_" + it.toString().padStart(2, '0') }
        // Contact, retaliation and durability thresholds have separate entry points.
        private val cooldown = intArrayOf(0, 40, 60, 40, 0, 50, 20, 60, 40, 180, 0, 45, 240, 60, 180)
    }

    private class Pulse(val at: Double, val order: Long, val action: () -> Unit) : Comparable<Pulse> {
        override fun compareTo(other: Pulse): Int =
            if (at == other.at) order.compareTo(other.order) else at.compareTo(other.at)
    }
    private val queue = PriorityQueue<Pulse>()
    private val stars = IntArray(ids.size)
    private val ready = DoubleArray(ids.size)
    private var now = 0.0
    private var serial = 0L
    private var active = false
    private var runeShield = 0f
    private var bronzeShield = 0f
    private var poisonReady = 0.0
    private var lost = 0f
    private var gateUntil = 0.0
    private var trenchUntil = 0.0
    private val enemies get() = sim.enemies
    internal var cauldronCasts = 0
        private set
    internal var cauldronThrows = 0
        private set
    internal var cauldronBossThrows = 0
        private set
    internal var driveTriggers = 0
        private set

    private fun period(id: Int) = sim.wallCooldown(cooldown[id].toDouble())

    fun cooldownHud(wallId: String): WallCooldownHud? {
        val id = ids.indexOf(wallId)
        if (id < 1 || stars[id] == 0 || cooldown[id] == 0) return null
        return WallCooldownHud(wallId, (ready[id] - now).coerceAtLeast(0.0).toFloat(), period(id).toFloat())
    }

    fun refund(factor: Float) {
        if (!active) return
        for (id in 1..14) if (stars[id] > 0 && ready[id] > now) {
            ready[id] = now + (ready[id] - now) * factor
        }
        if (poisonReady > now) poisonReady = now + (poisonReady - now) * factor
    }

    fun reset() {
        queue.clear()
        cauldronCasts = 0
        cauldronThrows = 0
        cauldronBossThrows = 0
        driveTriggers = 0
        now = 0.0
        serial = 0
        ready.fill(0.0)
        active = false
        for (id in 1..14) {
            stars[id] = sim.bonuses.wallStar(ids[id]).coerceIn(0, 5)
            if (stars[id] > 0) active = true
        }
        runeShield = 0f
        bronzeShield = 0f
        poisonReady = 0.0
        lost = 0f
        gateUntil = 0.0
        trenchUntil = 0.0
        // The two marching walls explicitly summon every N seconds. The rune shield starts full.
        for (id in intArrayOf(6, 7, 14)) ready[id] = period(id)
        if (stars[7] > 0) rune(stars[7])
    }

    /** Debit just the absorbable shield belonging to these walls, leaving other sources untouched. */
    fun shieldSpent(amount: Float): Float {
        val rune = minOf(amount.coerceAtLeast(0f), runeShield)
        val bronze = minOf((amount - rune).coerceAtLeast(0f), bronzeShield)
        runeShield -= rune
        bronzeShield -= bronze
        return rune + bronze
    }

    private fun LiveEnemy.live() = hp > 0f && revivingSec <= 0f && !burrowed
    private fun LiveEnemy.ordinary() = !isElite && !isBoss && live()
    private fun LiveEnemy.near(x: Float, z: Float, radius: Float): Boolean {
        val dx = this.x - x
        val dz = this.z - z
        val r = radius + hitRadius
        return dx * dx + dz * dz <= r * r
    }
    private inline fun area(x: Float, z: Float, radius: Float, action: (LiveEnemy) -> Unit) {
        for (e in enemies) if (e.live() && e.near(x, z, radius)) action(e)
    }
    private fun hit(e: LiveEnemy, id: Int, scale: Float, element: ElementType = ElementType.PHYSICAL, blast: Boolean = false) =
        sim.applyDamage(e, sim.effectiveAtk() * scale, element, ids[id], allowProc = false, explosion = blast) != 0f

    private fun fx(kind: EffectKind, x: Float, z: Float, color: Long, r: Float,
                   tx: Float = x, tz: Float = z, life: Float = .35f) {
        val id = sim.skinEffectId()
        if (sim.effects.size < BattleSimulation.MAX_PENDING_VFX)
            sim.effects.add(LiveEffect(id, kind, x, z, tx, tz, r, color, life, life))
    }
    private fun boom(x: Float, z: Float, r: Float, color: Long) {
        if (sim.effects.size < BattleSimulation.MAX_PENDING_VFX) sim.emitCoalescedBoom(x, z, r, color, .35f)
    }
    private fun later(delay: Double, action: () -> Unit) {
        queue.add(Pulse(now + delay, serial++, action))
    }

    /** Delayed hits run on simulation time, including when a single update spans multiple pulses. */
    fun step(dt: Float) {
        if (!active || !dt.isFinite() || dt <= 0f) return
        val end = now + dt
        // An idle wall waits for an eligible target, without storing charges during empty waves.
        for (id in 1..14) {
            val star = stars[id]
            if (star == 0 || ready[id] > end + EPS || id == 2 || id == 4 || id == 10) continue
            if (id == 6 || id == 7 || id == 14) {
                while (ready[id] <= end + EPS) {
                    later(ready[id] - now) {
                        if (id == 7) rune(star) else march(id, star)
                    }
                    ready[id] += period(id)
                }
            } else if (eligible(id, star)) {
                val release = maxOf(ready[id], now)
                later(release - now) { cast(id, star) }
                ready[id] = release + period(id)
            }
        }
        while (true) {
            val p = queue.peek() ?: break
            if (p.at > end + EPS) break
            queue.remove()
            now = p.at
            p.action()
        }
        now = end
        if (now < gateUntil || now < trenchUntil) {
            val width = UNIT * if (stars[7] == 5) 250f else 150f
            for (e in enemies) if (e.live()) {
                val gated = now < gateUntil && e.z <= FRONT + UNIT * 300f + e.hitRadius &&
                    abs(e.x) <= width + e.hitRadius
                if (gated || (now < trenchUntil && e.inCross())) sim.fieldSkins.slow(e, 1f, dt + .02f)
            }
        }
    }

    private fun eligible(id: Int, star: Int) = enemies.any { e ->
        e.live() && when (id) {
            1, 9 -> e.z <= FRONT + 100f * UNIT + e.hitRadius
            3 -> e.z <= FRONT + .82f + e.hitRadius
            11 -> e.inCross()
            12 -> e.wallThreat(star)
            13 -> e.canSwallow() && e.near(0f, FRONT, duckRadius(star))
            else -> true
        }
    }
    private fun cast(id: Int, star: Int) {
        when (id) {
            1 -> plow(star)
            3 -> {
                laser(star)
                if (star == 5) later(1.0) { laser(star) }
            }
            5 -> {
                volleyball(star)
                if (star == 5) later(1.0) { volleyball(star) }
            }
            8 -> claws(star)
            9 -> roar(star)
            11 -> cross(star)
            12 -> cauldron(star)
            13 -> duck(star)
        }
    }

    // 02 玩偶城堡 and 04 紫禁之巅 work on both melee and ranged wall attackers.
    fun contact(e: LiveEnemy, @Suppress("UNUSED_PARAMETER") ranged: Boolean) {
        if (!active || !e.live()) return
        val reflect = stars[4]
        if (reflect > 0) {
            hit(e, 4, .3f * minOf(3, reflect))
            if (reflect >= 4 && sim.skinRoll() < .1f * (reflect - 3)) {
                fx(EffectKind.BEAM, e.x, FRONT, GOLD, .07f, e.x, BACK)
                enemies.asSequence().filter { it.live() && abs(it.x - e.x) <= .08f + it.hitRadius }
                    .sortedBy { it.z }.take(5).forEach { hit(it, 4, 1f) }
            }
        }
        val grab = stars[2]
        if (grab == 0 || ready[2] > now + EPS || !e.ordinary()) return
        var caught = 0
        fun throwBack(target: LiveEnemy) {
            if (!target.ordinary() || !sim.applyControl(target, ControlType.KNOCKBACK, .10f)) return
            val x = target.x
            val z = target.z
            target.x = (2f * sim.skinRoll() - 1f) * .82f
            val landing = WallTuning.THROW_MIN_Z + sim.skinRoll() * (BACK - WallTuning.THROW_MIN_Z)
            target.z = maxOf(target.wallStopZ + .20f, landing).coerceAtMost(BACK)
            target.windupTimer = 0f
            fx(EffectKind.MISSILE_ARC, x, z, LASER, .11f, target.x, target.z, .50f)
            caught++
        }
        throwBack(e)
        for (other in enemies) {
            if (caught >= 2 + 2 * grab) break
            if (other !== e && other.z <= other.wallStopZ + .001f) throwBack(other)
        }
        if (caught > 0) ready[2] = now + period(2)
    }

    // 10 地心驱动. Count actual lost durability, not shield damage, healing or starting HP conversion.
    fun hpChanged(before: Float, after: Float) {
        val s = stars[10]
        if (s == 0 || before <= after || after <= 0f || sim.maxHp <= 0f) return
        lost += before - after
        val threshold = .30f * sim.maxHp
        val triggers = ((lost + .001f) / threshold).toInt()
        if (triggers <= 0) return
        driveTriggers += triggers
        lost = maxOf(0f, lost - triggers * threshold)
        sim.grantWallInvincibility(5f * triggers)
        repeat(5 * triggers) { n ->
            later(n + 1.0) {
                fx(EffectKind.SHOCKWAVE, 0f, FRONT, RED, 1.1f, life = .8f)
                for (e in enemies) if (e.live() && e.z <= MID + e.hitRadius) {
                    if (hit(e, 10, 1f + s, ElementType.FIRE)) ignite(e, 1f, 0f)
                }
            }
        }
    }

    private fun ignite(e: LiveEnemy, duration: Float, amount: Float) {
        if (!e.live() || e.spec.immuneFire) return
        e.burnTimer = maxOf(e.burnTimer, sim.negativeDuration(e, duration))
        e.burnDps = maxOf(e.burnDps, sim.effectiveAtk() * amount)
    }

    // 01 铁血要塞
    private fun plow(s: Int) {
        fx(EffectKind.BEAM, -HALF_WIDTH, FRONT + .20f, GOLD, .12f, HALF_WIDTH, FRONT + .20f)
        for (e in enemies) if (e.live() && e.z <= FRONT + 100f * UNIT + e.hitRadius) {
            hit(e, 1, 2.5f + .5f * minOf(s, 3))
            sim.applyControl(e, ControlType.KNOCKBACK, UNIT * 100f)
        }
        if (s >= 4) {
            fx(EffectKind.LIGHTNING, 0f, FRONT, BLUE, .30f, 0f, MID)
            for (e in enemies) if (e.live() && e.z <= MID + e.hitRadius) {
                hit(e, 1, if (s == 4) .10f else .15f, ElementType.ELECTRIC)
                sim.applyControl(e, ControlType.PARALYZE, 2f)
            }
        }
    }

    // 03 激光堡垒. The two moving planes each credit an enemy at most once.
    private fun laser(s: Int) {
        fx(EffectKind.BEAM, -HALF_WIDTH, FRONT + .42f, LASER, .18f, HALF_WIDTH, FRONT + .42f)
        for (e in enemies) if (e.live() && e.z <= FRONT + .82f + e.hitRadius) {
            hit(e, 3, 5f, ElementType.ENERGY)
            if (s >= 2) sim.applyControl(e, ControlType.PARALYZE, 2f)
        }
        later(.3) {
            for (i in -1..1) boom(i * .58f, FRONT + .42f, .42f, LASER)
            for (e in enemies) if (e.live() && e.z <= FRONT + .82f + e.hitRadius)
                hit(e, 3, 2f, ElementType.ENERGY, blast = true)
        }
        if (s >= 3) laserPlane(vertical = true)
        if (s >= 4) laserPlane(vertical = false)
    }

    private fun laserPlane(vertical: Boolean) {
        val struck = HashSet<Int>()
        val segment = (if (vertical) BACK - FRONT else HALF_WIDTH * 2f) / 12
        repeat(12) { n ->
            later(.12 + n * .08) {
                val coord = (if (vertical) FRONT else -HALF_WIDTH) + (n + .5f) * segment
                if (vertical) fx(EffectKind.BEAM, -HALF_WIDTH, coord, LASER, .05f, HALF_WIDTH, coord, .12f)
                else fx(EffectKind.BEAM, coord, FRONT, BLUE, .05f, coord, BACK, .12f)
                for (e in enemies) if (e.live() && abs((if (vertical) e.z else e.x) - coord) <= segment * .5f + e.hitRadius && struck.add(e.id))
                    hit(e, 3, 1f, ElementType.ENERGY)
            }
        }
    }

    // 05 阳光沙滩
    private fun volleyball(s: Int) {
        val target = enemies.filter { it.live() }.minByOrNull { it.z } ?: return
        val x = target.x
        val z = target.z
        repeat(minOf(s, 3)) { n ->
            val r = .30f + if (s >= 4) n * .12f else 0f
            val landing = minOf(BACK, z + n * .40f)
            later(n * .4) {
                fx(EffectKind.MISSILE_ARC, x, if (n == 0) FRONT else landing - .4f, GOLD, .12f, x, landing, .32f)
            }
            later(.32 + n * .4) {
                boom(x, landing, r, GOLD)
                area(x, landing, r) { e ->
                    hit(e, 5, 3f)
                    sim.applyControl(e, ControlType.KNOCKBACK, .85f)
                }
            }
        }
    }

    // 06 海盗船 and 14 青铜门. Marching columns each own their penetration counter.
    private fun march(id: Int, s: Int) {
        val bronze = id == 14
        val columns = if (bronze) 3 + (s - 1) / 2 else 3
        val width = HALF_WIDTH / columns
        val dz = (BACK - FRONT) / 16
        val power = if (bronze) 3.5f + .5f * s else .3f + .1f * minOf(s, 3)
        val color = if (bronze) GOLD else 0xFF7AFCCEL
        repeat(columns) { lane ->
            val x = width * (lane * 2 + 1 - columns)
            val struck = HashSet<Int>()
            var finished = false
            repeat(16) { n ->
                later(.1 * n) {
                    if (finished) return@later
                    val z = FRONT + (n + .5f) * dz
                    fx(EffectKind.DRONE_STRIKE, x, z - dz * .5f, color, .10f, x, z + dz * .5f, .15f)
                    for (e in enemies) {
                        // A body on a lane boundary counts once, in the column containing its centre.
                        if (!e.live() || abs(e.z - z) > dz * .5f + e.hitRadius) continue
                        val index = ((e.x + HALF_WIDTH) / (2f * width)).toInt().coerceIn(0, columns - 1)
                        if (index != lane || !struck.add(e.id)) continue
                        val damaged = hit(e, id, power)
                        if (!bronze && s >= 4 && damaged && poisonReady <= now + EPS) poison(e.x, e.z, s)
                        if (bronze && struck.size >= 3) {
                            boom(e.x, e.z, .33f, GOLD)
                            area(e.x, e.z, .33f) { hit(it, 14, power * 1.5f, blast = true) }
                            finished = true
                            break
                        }
                    }
                    if (bronze && (finished || n == 15)) {
                        finished = true
                        val layer = sim.maxHp * .01f
                        val amount = minOf(layer, (2 * columns * layer - bronzeShield).coerceAtLeast(0f))
                        bronzeShield += amount
                        sim.addWallShield(amount)
                    }
                }
            }
        }
    }

    private fun poison(x: Float, z: Float, s: Int) {
        poisonReady = now + sim.wallCooldown(2.0)
        repeat(3) { n ->
            later(.25 * n) {
                boom(x, z, .30f, 0xFF89EF60)
                area(x, z, .30f) { e ->
                    if (hit(e, 6, if (s == 5) 1.6f else 1f, blast = true) && s == 5) {
                        e.vulnerableTimer = maxOf(e.vulnerableTimer, sim.negativeDuration(e, 5f))
                        e.vulnerablePct = maxOf(e.vulnerablePct, .10f)
                    }
                }
            }
        }
    }

    // 07 符文壁垒 refreshes only its own shield. Other shield sources are never capped here.
    private fun rune(s: Int) {
        val cap = sim.maxHp * (.01f + minOf(3, s) * .02f)
        sim.addWallShield((cap - runeShield).coerceAtLeast(0f))
        runeShield = cap
        if (s < 4) return
        val width = UNIT * if (s == 5) 250f else 150f
        val duration = if (s == 5) 10f else 5f
        val line = FRONT + UNIT * 300f
        gateUntil = now + duration
        fx(EffectKind.BEAM, -width, line, BLUE, .10f, width, line, duration)
        for (e in enemies) if (e.live() && abs(e.x) <= width + e.hitRadius && e.z <= line + e.hitRadius)
            sim.applyControl(e, ControlType.KNOCKBACK, UNIT * 300f)
    }

    // 08 龙腾烈焰
    private fun claws(s: Int) {
        val focus = enemies.filter { it.live() }.minByOrNull { it.z } ?: return
        val z = focus.z
        for (side in -1..1 step 2) fx(EffectKind.WIND_BLADE, side * HALF_WIDTH, z, RED, .23f, 0f, z, .45f)
        for (e in enemies) if (e.live()) {
            hit(e, 8, .3f + .1f * minOf(3, s))
            if (sim.canApplyControl(e, ControlType.PULL)) e.x *= .35f
        }
        if (s < 4) return
        val smash = if (s == 5) 2.5f else 2f
        later(.4) {
            boom(0f, z, .6f, RED)
            area(0f, z, .6f) { e ->
                hit(e, 8, smash)
                if (s == 5) sim.applyControl(e, ControlType.STUN, 2f)
            }
        }
        repeat(4) { n ->
            later(.65 + n * .25) {
                fx(EffectKind.SHOCKWAVE, 0f, z, GOLD, .6f)
                area(0f, z, .6f) { e ->
                    hit(e, 8, if (s == 5) .4f else .3f)
                    if (sim.canApplyControl(e, ControlType.PULL)) {
                        e.x *= .60f
                        e.z += (z.coerceAtLeast(e.wallStopZ) - e.z) * .40f
                    }
                }
            }
        }
        later(1.65) {
            boom(0f, z, .65f, GOLD)
            area(0f, z, .65f) { e ->
                hit(e, 8, smash, ElementType.ENERGY, blast = true)
                sim.applyControl(e, ControlType.KNOCKBACK, 1.2f)
            }
        }
    }

    // 09 白龙城阙. A late arrival still receives the stun on its own first roar hit.
    private fun roar(s: Int) {
        val seen = HashSet<Int>()
        repeat(4) { n ->
            later(.4 * n) {
                fx(EffectKind.SHOCKWAVE, 0f, FRONT, BLUE, MID - FRONT)
                for (e in enemies) if (e.live() && e.z <= MID + e.hitRadius) {
                    if (hit(e, 9, .6f + .2f * minOf(3, s)) && seen.add(e.id))
                        sim.applyControl(e, ControlType.STUN, 1.5f + .5f * minOf(3, s))
                }
            }
        }
        if (s >= 4) later(1.6) {
            fx(EffectKind.BEAM, -HALF_WIDTH, MID, BLUE, .35f, HALF_WIDTH, MID)
            for (e in enemies) if (e.live()) {
                hit(e, 9, if (s == 5) 5f else 3f, ElementType.ICE)
                sim.applyControl(e, ControlType.KNOCKBACK, .75f)
                if (s == 5) sim.applyControl(e, ControlType.FREEZE, 2f)
            }
        }
    }

    private fun LiveEnemy.inCross(): Boolean =
        abs(abs(x) - abs(z - MID) * HALF_WIDTH / (MID - FRONT)) <= WallTuning.BEAM_HALF_WIDTH + hitRadius

    // 11 防卫基地. The X trench stops travel, without silencing attacks or bypassing control immunity.
    private fun cross(s: Int) {
        repeat(5) { n ->
            later((n + 1) * .4) {
                for (side in -1..1 step 2)
                    fx(EffectKind.BEAM, side * HALF_WIDTH, FRONT, BLUE, WallTuning.BEAM_HALF_WIDTH, -side * HALF_WIDTH, BACK, .4f)
                for (e in enemies) if (e.live() && e.inCross()) hit(e, 11, 2f + .5f * s, ElementType.ENERGY)
                if (n == 4) {
                    trenchUntil = now + 3.0
                    for (side in -1..1 step 2)
                        fx(EffectKind.BEAM, side * HALF_WIDTH, FRONT, GOLD, WallTuning.BEAM_HALF_WIDTH, -side * HALF_WIDTH, BACK, 3f)
                }
            }
        }
    }

    // 12 沸腾盛宴. Ranged attackers have their own stopping line. A summoned prop cannot attack.
    private fun LiveEnemy.canCapture() =
        live() && objectRole == ChildRole.MINION && !sim.advancedWalls.rooted(this)

    private fun LiveEnemy.wallThreat(star: Int) = z <= wallStopZ + WallTuning.triggerLead(star) && canCapture()

    private fun LiveEnemy.interruptAttack() {
        if (windupTimer > 0f && attackCount % 2 == 1) attackCount++
        windupTimer = 0f
        channel = 0f
        dashSec = 0f
        attackAnim = 0f
        attackScale = 1f
        attackCooldown = maxOf(attackCooldown, .85f)
    }

    private fun cauldron(s: Int) {
        // Recheck on release. Another wall in this same step may already have cleared the threat.
        val first = enemies.asSequence().filter { it.wallThreat(s) }
            .maxWithOrNull(compareBy<LiveEnemy> { it.spec.tier.ordinal }.thenBy { it.wallStopZ - it.z })
        if (first == null) {
            ready[12] = now
            return
        }
        cauldronCasts++
        val x = first.x
        val z = first.z
        val captured = ArrayList<LiveEnemy>()
        for (e in enemies) {
            val dx = e.x - x
            val dz = e.z - z
            if (dx * dx + dz * dz > .36f * .36f || !e.canCapture()) continue
            captured.add(e)
            // Deep control can interrupt enraged and normally control-immune units.
            e.absoluteLockSec = maxOf(e.absoluteLockSec, 3f)
            e.interruptAttack()
            e.x = x
            e.z = z
        }
        fx(EffectKind.SHOCKWAVE, x, z, RED, .36f, life = 3f)
        later(3.0) {
            val landing = WallTuning.landingZ(s)
            for (e in captured) if (e.canCapture() && enemies.any { it === e }) {
                // Don't pull back a victim that has already been teleported beyond the landing.
                val destination = maxOf(landing, e.wallStopZ)
                if (e.z >= destination) continue
                e.z = destination
                e.interruptAttack()
                e.pauseSec = maxOf(e.pauseSec, .5f)
                e.knockbackAnim = maxOf(e.knockbackAnim, .5f)
                cauldronThrows++
                if (e.isBoss) cauldronBossThrows++
            }
            fx(EffectKind.MISSILE_ARC, x, z, RED, .18f, x, landing, .30f)
            val groundX = FloatArray(6)
            val groundZ = FloatArray(6)
            repeat(6) { n ->
                val angle = n * Math.PI / 3.0
                groundX[n] = (x + cos(angle).toFloat() * .25f).coerceIn(-HALF_WIDTH, HALF_WIDTH)
                groundZ[n] = landing + sin(angle).toFloat() * .25f
                fx(EffectKind.SHOCKWAVE, groundX[n], groundZ[n], RED, .21f, life = 3f)
            }
            // One flame tick per target per second, even where the six burning discs overlap.
            repeat(3) { tick ->
                later(tick + 1.0) {
                    for (e in enemies) if (e.live() && !e.aboveGround && e.near(x, landing, .46f)) {
                        val touches = groundX.indices.any { n -> e.near(groundX[n], groundZ[n], .21f) }
                        if (touches && hit(e, 12, 1f, ElementType.FIRE)) ignite(e, 2f, .4f + s * .1f)
                    }
                }
            }
        }
    }

    // 13 小黄鸭城墙. Only ordinary units can be swallowed. Any target can take the landing AoE.
    private fun LiveEnemy.canSwallow() = ordinary() && sim.canApplyControl(this, ControlType.PULL) &&
        sim.canApplyControl(this, ControlType.KNOCKBACK)

    private fun duckRadius(s: Int) = UNIT * when (s) {
        1 -> 200f
        5 -> 400f
        else -> 300f
    }
    private fun duck(s: Int) {
        val caught = ArrayList<LiveEnemy>()
        area(0f, FRONT, duckRadius(s)) { e ->
            if (e.canSwallow()) {
                caught.add(e)
                e.x *= .15f
                e.z = FRONT + e.hitRadius
                sim.applyControl(e, ControlType.STUN, .55f)
            }
        }
        if (caught.isEmpty()) return
        val landing = BACK - .38f
        fx(EffectKind.MISSILE_ARC, 0f, FRONT, GOLD, .21f, 0f, landing, .55f)
        later(.55) {
            for (e in caught) if (e.live() && enemies.any { it === e } && sim.canApplyControl(e, ControlType.KNOCKBACK)) {
                e.z = landing
                e.windupTimer = 0f
            }
            val r = 250f * UNIT
            boom(0f, landing, r, BLUE)
            area(0f, landing, r) { hit(it, 13, 17.5f + s * 2.5f, ElementType.ICE, blast = true) }
        }
    }
}
