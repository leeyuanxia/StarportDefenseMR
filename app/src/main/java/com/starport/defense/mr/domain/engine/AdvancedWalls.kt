package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.catalog.WallTuning
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.SPAWN_Z
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.WALL_CONTACT_Z
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.WALL_Z
import com.starport.defense.mr.domain.engine.BattleSimulation.EffectKind
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEffect
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.ControlType
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.WallCooldownHud
import java.util.IdentityHashMap
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.hypot

/** Independent battle-time effects for the later regular walls in final_unified. */
internal class AdvancedWalls(private val sim: BattleSimulation) {
    // A single time axis lets short pulses and delayed endings survive frame skips without drifting.
    private class Event(
        var at: Double, val order: Int, val interval: Double, var count: Int, val fire: (Int) -> Unit,
    ) : Comparable<Event> {
        var index = 0
        override fun compareTo(other: Event): Int =
            if (at == other.at) order.compareTo(other.order) else at.compareTo(other.at)
    }

    private val events = PriorityQueue<Event>()
    private val repeating = mutableMapOf<String, Event>()
    private val songUntil = IdentityHashMap<LiveEnemy, Double>()
    private var clock = 0.0
    private var serial = 0
    private var music = 0
    // A ready theatre keeps one cast off the queue until an enemy crosses the line.
    private var waitingShow: Event? = null
    private var curse = 0
    private var tree: LiveEnemy? = null
    private var curseReady = 0.0
    private var harvestShield = 0f
    private var fieldUntil = 0.0
    private var fieldEdge = 0f
    private var temple = 0
    private var crossed = 0
    private val enemies get() = sim.enemies

    private fun pulses(delay: Double, count: Int = 1, interval: Double = 0.0, fire: (Int) -> Unit) {
        events.add(Event(clock + delay, serial++, interval, count, fire))
    }

    private fun every(id: String, period: Double, cast: (Int) -> Unit) {
        val star = sim.bonuses.wallStar(id)
        if (star == 0) return
        val seconds = sim.wallCooldown(period)
        val event = Event(seconds, serial++, seconds, Int.MAX_VALUE) { cast(star) }
        repeating[id] = event
        events.add(event)
    }

    private fun cursePeriod() = sim.wallCooldown(195.0 - 15.0 * curse)

    fun cooldownHud(id: String): WallCooldownHud? {
        if (id == "wall_19" && curse > 0)
            return WallCooldownHud(id, (curseReady - clock).coerceAtLeast(0.0).toFloat(), cursePeriod().toFloat())
        val event = repeating[id] ?: return null
        return WallCooldownHud(id, (event.at - clock).coerceAtLeast(0.0).toFloat(), event.interval.toFloat())
    }

    fun refund(factor: Float) {
        if (curseReady > clock) curseReady = clock + (curseReady - clock) * factor
        // Reinsert only cooldown events to preserve heap ordering and ongoing effect timings.
        for (event in repeating.values) if (event.at > clock && events.remove(event)) {
            event.at = clock + (event.at - clock) * factor
            events.add(event)
        }
    }

    fun reset() {
        events.clear()
        repeating.clear()
        songUntil.clear()
        waitingShow = null
        clock = 0.0
        serial = 0
        music = sim.bonuses.wallStar("wall_17")
        curse = sim.bonuses.wallStar("wall_19")
        tree = null
        curseReady = 0.0
        harvestShield = 0f
        fieldUntil = 0.0
        fieldEdge = 0f
        temple = sim.bonuses.wallStar("wall_26")
        crossed = 0
        every("wall_15", 40.0, ::dunes)
        every("wall_16", 50.0, ::redThreads)
        every("wall_17", 60.0, ::soundWaves)
        every("wall_18", 60.0, ::puppets)
        every("wall_22", 60.0, ::ark)
        every("wall_23", 90.0, ::moonlight)
        every("wall_24", 110.0, ::harvest)
    }

    fun step(dt: Float) {
        if (dt <= 0f || !dt.isFinite()) return
        val until = clock + dt.toDouble()
        waitingShow?.let { show ->
            if (enemies.any { it.inShowRange() }) {
                waitingShow = null
                show.at = clock
                events.add(show)
            }
        }
        while ((events.peek()?.at ?: Double.POSITIVE_INFINITY) <= until + .00001) {
            val task = events.remove()
            clock = task.at
            task.fire(task.index++)
            if (task === waitingShow) continue
            if (--task.count > 0) {
                task.at += task.interval
                events.add(task)
            }
        }
        clock = until
    }

    private fun LiveEnemy.visible() = hp > 0f && revivingSec <= 0f && !burrowed
    private fun LiveEnemy.ordinary() = !isElite && !isBoss
    private fun hit(e: LiveEnemy, factor: Float, wall: String, type: ElementType = ElementType.PHYSICAL) =
        sim.applyDamage(e, sim.effectiveAtk() * factor, type, wall, allowProc = false) != 0f

    private inline fun circle(x: Float, z: Float, radius: Float, action: (LiveEnemy) -> Unit) {
        for (e in enemies) if (e.visible() && hypot(e.x - x, e.z - z) <= radius + e.hitRadius) action(e)
    }

    private fun flash(
        kind: EffectKind, x: Float, z: Float, size: Float, color: Long,
        time: Float = .3f, endX: Float = x, endZ: Float = z,
    ) {
        val id = sim.skinEffectId()
        if (sim.effects.size < BattleSimulation.MAX_PENDING_VFX) {
            sim.effects.add(LiveEffect(id, kind, x, z, endX, endZ, size, color, time, time))
        }
    }

    /** Generic SLOW also cuts the attack rate. The harvest and music specify movement only. */
    fun movementScale(e: LiveEnemy): Float {
        val inWheat = fieldUntil > clock + .00001 && e.z <= fieldEdge + e.hitRadius
        if ((!inWheat && !inSong(e)) || !sim.canApplyControl(e, ControlType.SLOW)) return 1f
        return if (inWheat) .5f else .8f
    }

    /** 千年神迹. A trap draws ground minions for five seconds, then seals them for two. */
    private fun dunes(star: Int) {
        val anchors = enemies.filterTo(ArrayList()) { it.visible() && !it.aboveGround }
        if (anchors.isEmpty()) return
        val power = when (star) { 1 -> 4f; 2 -> 6f; 3 -> 8f; 4 -> 9f; else -> 10f }
        repeat(if (star >= 4) 2 else 1) {
            val index = (sim.skinRoll() * anchors.size).toInt()
            val target = if (anchors.size > 1) anchors.removeAt(index) else anchors.first()
            val x = target.x
            val z = minOf(SPAWN_Z, target.z + .17f)
            val radius = .43f
            flash(EffectKind.PING, x, z, radius, 0xFFFFC261, 5f)
            pulses(0.0, 50, .1) {
                circle(x, z, radius) { e ->
                    if (e.ordinary() && !e.aboveGround && sim.canApplyControl(e, ControlType.PULL)) {
                        e.x += (x - e.x) * .20f
                        e.z += (z - e.z) * .20f
                    }
                }
            }
            pulses(5.0) {
                flash(EffectKind.SHOCKWAVE, x, z, radius, 0xFFFF942C, 2f)
                circle(x, z, radius) { e ->
                    if (e.ordinary() && !e.aboveGround) sim.applyControl(e, ControlType.STUN, 2f)
                }
            }
            pulses(7.0) {
                sim.emitCoalescedBoom(x, z, radius, 0xFFFFAB47, .32f)
                circle(x, z, radius) { e -> hit(e, power, "wall_15") }
            }
        }
    }

    /** 情牵古渡. Independently paired targets; a spent line never becomes attached to a new spawn. */
    private fun redThreads(star: Int) {
        val pool = enemies.filter { it.visible() }
        if (pool.size < 2) return
        repeat(4 + (star - 1) / 2) {
            val i = (sim.skinRoll() * pool.size).toInt()
            val j = (sim.skinRoll() * (pool.size - 1)).toInt()
            val a = pool[i]
            val b = pool[if (j < i) j else j + 1]
            flash(EffectKind.BEAM, a.x, a.z, .025f, 0xFFFF3557, .21f, b.x, b.z)
            threadTick(a, b, star)
        }
    }

    private fun threadTick(a: LiveEnemy, b: LiveEnemy, star: Int) {
        pulses(.2) {
            if (!a.visible() || !b.visible()) return@pulses
            val power = .4f + .2f * star
            hit(a, power, "wall_16")
            hit(b, power, "wall_16")
            if (!a.visible() || !b.visible()) return@pulses
            val near = if (a.z < b.z) a else b
            val far = if (near === a) b else a
            if (hypot(a.x - b.x, a.z - b.z) > .9f && sim.canApplyControl(near, ControlType.PULL)) {
                near.x = far.x
                near.z = far.z
                sim.emitCoalescedBoom(far.x, far.z, .32f, 0xFFFF3557, .33f)
                circle(far.x, far.z, .32f) { e -> hit(e, 4.5f + .5f * star, "wall_16") }
            } else {
                flash(EffectKind.BEAM, a.x, a.z, .025f, 0xFFFF3557, .21f, b.x, b.z)
                threadTick(a, b, star)
            }
        }
    }

    /** 盛世长安. Refresh a single expiry per affected enemy rather than multiplying debuffs. */
    private fun soundWaves(star: Int) {
        val radius = WallTuning.soundRadius(star)
        val interval = WallTuning.soundInterval(star)
        pulses(0.0, WallTuning.soundCount(star), interval.toDouble()) {
            flash(EffectKind.SHOCKWAVE, 0f, WALL_Z, radius, 0xFFFFE399, .8f)
            circle(0f, WALL_Z, radius) { e ->
                if (hit(e, 3f + star, "wall_17") && e.hp > 0f) {
                    songUntil[e] = clock + sim.negativeDuration(e, interval.toFloat())
                }
            }
            songUntil.entries.removeAll { !it.key.visible() || it.value <= clock }
        }
    }

    private fun inSong(e: LiveEnemy) = music > 0 && (songUntil[e] ?: 0.0) > clock + .00001
    private fun suppressed(e: LiveEnemy) = inSong(e) && (music == 5 || e.ordinary())
    fun attackScale(e: LiveEnemy): Float = if (suppressed(e)) .85f - .05f * music else 1f
    fun attackIntervalScale(e: LiveEnemy): Float = if (suppressed(e)) 1.25f + .05f * music else 1f

    private fun LiveEnemy.inShowRange() = visible() && z <= WALL_CONTACT_Z + WallTuning.PUPPET_DEPTH

    /** 鬼戏台. Three trails converge on the wall over one second. Each spirit hits a target only once. */
    private fun puppets(star: Int) {
        val lead = enemies.firstOrNull { it.inShowRange() }
        if (lead == null) {
            waitingShow = repeating.getValue("wall_18")
            return
        }
        val lane = lead.x
        val duration = WallTuning.fearSeconds(star)
        val executePercent = WallTuning.puppetExecutePercent(star)
        for (i in -1..1) {
            val startX = if (i == 0) lane else .85f * i
            val touched = HashSet<Int>()
            flash(EffectKind.MISSILE_ARC, startX, SPAWN_Z, .18f, 0xFFD894FF, 1f, 0f, WALL_Z)
            pulses(.1, 10, .1) { index ->
                val portion = (index + .5f) / 10f
                val x = startX * (1f - portion)
                val z = SPAWN_Z - (SPAWN_Z - WALL_Z) * portion
                circle(x, z, .2f) { e ->
                    if (touched.add(e.id)) {
                        // Physical immunity and damage blocks do not prevent ghost contact.
                        hit(e, WallTuning.GHOST_DAMAGE_PERCENT / 100f, "wall_18")
                        sim.applyControl(e, ControlType.FEAR, duration)
                    }
                }
            }
        }
        pulses(1.0) {
            flash(EffectKind.SHOCKWAVE, 0f, WALL_Z, SPAWN_Z, 0xFFFF3049, .6f)
            for (e in enemies) if (e.visible()) {
                hit(e, WallTuning.CURTAIN_DAMAGE_PERCENT / 100f, "wall_18")
                if (e.ordinary() && e.hp > 0f && e.hp < e.maxHp * executePercent / 100f &&
                    sim.skinRoll() < WallTuning.EXECUTE_CHANCE_PERCENT / 100f) {
                    sim.applyNonGemPercent(e, e.hp + e.shield + 1f, ElementType.PHYSICAL, "wall_18")
                }
            }
        }
    }

    /** 咀咒之墙. An immobilized tree cannot be pulled, knocked back or teleported. */
    fun rooted(e: LiveEnemy): Boolean = tree === e && !e.isCcImmune && e.hp > 0f && e.revivingSec <= 0f
    fun contact(e: LiveEnemy, ranged: Boolean) {
        if (curse == 0 || ranged || !e.visible() || clock + .00001 < curseReady) return
        if (!sim.applyControl(e, ControlType.STUN, 3f)) return
        tree = e
        curseReady = clock + cursePeriod()
        val duration = sim.negativeDuration(e, 3f)
        flash(EffectKind.PING, e.x, e.z, e.hitRadius * 1.4f, 0xFF64E2A1, duration)
        pulses(duration.toDouble()) {
            tree = null
            if (curse >= 4) {
                sim.emitCoalescedBoom(e.x, e.z, .42f, 0xFF86CBAC, .4f)
                circle(e.x, e.z, .42f) { target -> hit(target, 3f * (curse - 3), "wall_19") }
            }
        }
    }

    /** 方舟号. The catalogue gives a half-second tick but no firing duration. Use six ticks.
     *  Side beams increase coverage, not damage at the point where all three overlap. */
    private fun ark(star: Int) {
        val amplification = if (star == 5) .20f else if (star >= 3) .15f else .10f
        flash(EffectKind.PING, 0f, WALL_Z, .25f, 0xFFFFDA60, .5f)
        pulses(.5, 6, .5) {
            val width = .22f
            flash(EffectKind.BEAM, 0f, WALL_Z, width, 0xFFFFDA60, .48f, 0f, SPAWN_Z)
            if (star >= 3) {
                flash(EffectKind.BEAM, -.84f, WALL_Z, width, 0xFFFFA738, .48f, .84f, SPAWN_Z)
                flash(EffectKind.BEAM, .84f, WALL_Z, width, 0xFFFFA738, .48f, -.84f, SPAWN_Z)
            }
            for (e in enemies) if (e.visible()) {
                val sideX = .84f - 1.68f * ((e.z - WALL_Z) / (SPAWN_Z - WALL_Z))
                if (abs(e.x) > width + e.hitRadius &&
                    (star < 3 || abs(abs(e.x) - abs(sideX)) > width + e.hitRadius)) continue
                if (hit(e, 25f + 5f * star, "wall_22", ElementType.ENERGY)) {
                    e.vulnerablePct = maxOf(e.vulnerablePct, amplification)
                    e.vulnerableTimer = maxOf(e.vulnerableTimer, sim.negativeDuration(e, 10f))
                }
            }
        }
    }

    private fun moonlight(star: Int) {
        flash(EffectKind.SHOCKWAVE, 0f, WALL_Z, SPAWN_Z, 0xFFA0F4FF, .7f)
        for (e in enemies) if (e.visible()) hit(e, 45f + 5f * star, "wall_23")
        if (sim.wallBlockStacks < 3 + star) sim.grantWallBlockStacks(1)
    }

    /** 金秋麦浪. Track only its own ordinary shield, never clipping another wall's shield. */
    fun shieldLost(amount: Float) {
        if (amount > 0f) harvestShield = maxOf(0f, harvestShield - amount)
    }

    private fun harvest(star: Int) {
        val rows = 3 + (star - 1) / 2
        val end = WALL_Z + .30f * rows
        for (i in 1..rows) {
            val z = WALL_Z + (i - .5f) * .30f
            flash(EffectKind.BEAM, -.92f, z, .12f, 0xFFF2BB37, 5f, .92f, z)
        }
        fieldUntil = clock + 5.0
        fieldEdge = end
        pulses(1.0, 5, 1.0) { n ->
            for (e in enemies) if (e.visible() && e.z <= end + e.hitRadius) {
                hit(e, 4f + star, "wall_24")
                if (n == 4) hit(e, 25f + 5f * star, "wall_24")
            }
            if (n == 4) {
                flash(EffectKind.WIND_BLADE, -.94f, end, .33f, 0xFFFFDF48, .45f, .94f, end)
                if (star >= 3) {
                    flash(EffectKind.SHOCKWAVE, 0f, WALL_Z, SPAWN_Z, 0xFFFFCD52, .55f)
                    for (e in enemies) if (e.visible()) {
                        sim.applyNonGemPercent(e, e.maxHp * .01f, ElementType.PHYSICAL, "wall_24")
                    }
                }
            }
        }
        // The wall gathers one ear per row automatically over the five-second harvest.
        val interval = 5.0 / rows
        val cap = sim.maxHp * when (star) { 1 -> .06f; 2 -> .09f; else -> .04f * star }
        pulses(interval, rows, interval) {
            val amount = minOf(cap - harvestShield, sim.maxHp * (.015f + star * .005f))
            if (amount > 0f) {
                sim.addWallShield(amount)
                harvestShield += amount
                flash(EffectKind.PING, 0f, WALL_Z, .22f, 0xFFFFDA55)
            }
        }
    }

    /** 般若城阙. Rising through a threshold never rearms it. A single hit opens only one portal. */
    fun hpChanged(before: Float, after: Float) {
        if (temple == 0 || after <= 0f || after >= before) return
        val prior = crossed
        fun pass(percent: Float, bit: Int) {
            val target = sim.maxHp * percent
            if (before > target && after <= target) crossed = crossed or bit
        }
        pass(.66f, 1)
        if (temple == 5) pass(.33f, 2)
        pass(.10f, 4)
        if (crossed == prior) return
        sim.grantWallInvincibility(4f)
        flash(EffectKind.PING, 0f, WALL_Z, 1.3f, 0xFF98DCFF, 4f)
        pulses(4.0) {
            if (sim.hp <= 0f) return@pulses
            val distance = when (temple) { 1 -> .5f; 2,3 -> 1f; else -> 1.5f }
            flash(EffectKind.SHOCKWAVE, 0f, WALL_Z, 1.3f, 0xFFB1E7FF, .48f)
            circle(0f, WALL_Z, 1.3f) { target ->
                if (!rooted(target)) {
                    target.z = minOf(SPAWN_Z, target.z + distance)
                    target.attackCooldown = maxOf(target.attackCooldown, .85f)
                }
            }
            if (temple >= 3) sim.healWall(sim.maxHp * .35f)
        }
    }
}
