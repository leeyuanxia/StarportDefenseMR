package com.starport.defense.mr.scene

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.util.Log
import android.util.SparseArray
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.particle.ParticleBlendingMode
import com.pico.spatial.core.ecs.particle.ParticleColorGradient
import com.pico.spatial.core.ecs.particle.ParticleColorMode
import com.pico.spatial.core.ecs.particle.ParticleColorType
import com.pico.spatial.core.ecs.particle.ParticleColorVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleCurveType
import com.pico.spatial.core.ecs.particle.ParticleEmissionLocation
import com.pico.spatial.core.ecs.particle.ParticleEmissionSpace
import com.pico.spatial.core.ecs.particle.ParticleEmitterShape
import com.pico.spatial.core.ecs.particle.ParticleEmitterShapeType
import com.pico.spatial.core.ecs.particle.ParticleFloatVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleIntVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleMaterialType
import com.pico.spatial.core.ecs.particle.ParticleSpace
import com.pico.spatial.core.ecs.particle.ParticleVaryingPropertyType
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Int3
import com.pico.spatial.core.math.Vector3
import com.starport.defense.mr.data.ArtRepository
import com.starport.defense.mr.domain.engine.BattleSimulation
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Shared transient meshes and battle-clock particles. Native bursts are reserved for lobby celebrations. */
class StarportVfxEngine {

    companion object {
        private const val TAG = "StarportVfx"
        private const val KIN_POOL_SIZE = 108
        private const val GPU_BURST_POOL_SIZE = 2
        private const val MAX_TRANSIENT_SLOTS = 260
        private const val DMG_POOL_SIZE = 12
    }

    private enum class ParticleKind {
        SPARK,      // Elongated additive velocity-aligned streak
        SHARD,      // Tumbling 3D shatter chunk with floor bounce
        FLAME,      // Rising shrinking additive ember/flame
        ICE_SPIKE,  // Erupting 3D cone ground crystal spike
        SHELL,      // Spinning golden brass casing bouncing off rampart
        XP_ORB,     // Glowing golden orb popping upward then homing into Commander!
        RING_PUFF,  // Expanding flat additive shock ring
        HIT_STAR,   // Fast additive starburst flash at impact point
        CONTACT, CONTACT_ECHO, CONTACT_FACET,
        SKILL_TRAIL,
    }

    private class KinParticle(val entity: Entity) {
        var active = false
        var lastMesh: MeshResource? = null
        var lastMat: UnlitMaterial? = null
        var kind = ParticleKind.SPARK
        var glyph = SkillGlyph.GUN
        var art = ContactArt.PULSE
        var priority = 1
        var x = 0f; var y = 0f; var z = 0f
        var vx = 0f; var vy = 0f; var vz = 0f
        var gravity = -1.6f
        var drag = 0.96f
        var age = 0f
        var maxLife = 0.4f
        var sx = 0.01f; var sy = 0.01f; var sz = 0.01f
        var rotX = 0f; var rotY = 0f; var rotZ = 0f
        var spinX = 0f; var spinY = 0f; var spinZ = 0f
        var bounceY = 0.03f
        var targetX = 0f; var targetY = 0.12f; var targetZ = 0.65f
    }

    private class TransientSlot(val entity: Entity) {
        var lastMesh: MeshResource? = null
        var lastMat: UnlitMaterial? = null
    }

    private class DamagePopup(val entity: Entity) {
        var active = false
        var isCrit = false
        var gemNotice = false
        var age = 0f
        var maxLife = 0.56f
        var x = 0f; var y = 0f; var z = 0f
        var vx = 0f; var vy = 0.22f
        var baseH = 0.034f
        val letters = ArrayList<LetterSlot>(8)
        var visibleLetters = 0
    }

    private class GpuBurstSlot(val entity: Entity, val comp: ParticleComponent) {
        var stopTimer = 0f
        var reusableAfter = 0f
    }

    private val rng = Random(20261209)
    val vfxRoot = Entity().apply { setName("StarportVfxRoot") }
    private var appContext: Context? = null

    // 7 single shared global unit primitive MeshResources (eliminates cold-start IPC stall!)
    var unitBox: MeshResource? = null; private set
    var unitSphere: MeshResource? = null; private set
    var unitCylinder: MeshResource? = null; private set
    var unitCone: MeshResource? = null; private set
    var unitCapsule: MeshResource? = null; private set
    var unitTorus: MeshResource? = null; private set
    var unitPlane: MeshResource? = null; private set

    private var glowTex: TextureResource? = null
    private val vfxTextures = mutableMapOf<String, TextureResource>()
    // The texture and blend mode select the table. Pack RGB + alpha bucket into an
    // unboxed key, avoiding dynamic path/colour strings for every draw call.
    private val addMats = SparseArray<UnlitMaterial>()
    private val addTexMats = HashMap<String, SparseArray<UnlitMaterial>>()
    private val transTexMats = HashMap<String, SparseArray<UnlitMaterial>>()
    private val solidMats = SparseArray<UnlitMaterial>()

    /** Fixed glyph alphabet, shared by every value, including cold-start critical hits. */
    private class DamageGlyph(val texture: TextureResource, val material: UnlitMaterial, val width: Float, val advance: Float)
    private class LetterSlot(val entity: Entity, var glyph: DamageGlyph? = null)

    private val damageGlyphs = arrayOfNulls<DamageGlyph>(DamageText.Ink.entries.sumOf { it.glyphs.length })
    private val glyphOffsets = DamageText.Ink.entries.runningFold(0) { offset, ink -> offset + ink.glyphs.length }
    private var glyphCursor = 0
    private var letterCursor = 0
    private val dmgPool = ArrayList<DamagePopup>(DMG_POOL_SIZE)
    private var dmgCursor = 0
    private var dmgSpawnThrottle = 0f

    // Reusable kinematic particle pool
    private val pool = ArrayList<KinParticle>(KIN_POOL_SIZE)
    private var poolCursor = 0
    private var blockedPriority = 0
    internal val budget = BattleRenderBudget()
    internal val contacts = SkillContacts()
    private var contactWarmCursor = 0
    private val skillTrails = SkillParticleTrails()
    private var skillWarmCursor = 0
    private val skillMaterials = arrayOfNulls<UnlitMaterial>(SkillGlyph.entries.size)

    // Zero-allocation frame-recycled transient VFX pool (bullets, beams, slashes, tornadoes, meteors)
    private val transientPool = ArrayList<TransientSlot>(128)
    private var transientCursor = 0
    private var prevTransientUsed = 0
    var transientRebinds = 0
        private set
    var lastTransientUsed: Int = 0; private set

    // Lean Native PICO Spatial SDK GPU ParticleComponent emitters (6 total)
    private val portalEmitters = mutableListOf<Pair<Entity, ParticleComponent>>()
    private var muzzleEmitter: Pair<Entity, ParticleComponent>? = null
    private var muzzleEmitTimer = 0f
    private val gpuBursts = mutableListOf<GpuBurstSlot>()
    private var gpuParticlesReady = false

    private var attached = false
    private var disposed = false

    fun attach(parent: Entity, deckTopY: Float, context: Context? = null) {
        if (attached || disposed) return
        attached = true
        appContext = context?.applicationContext
        parent.addChild(vfxRoot)

        // Create ONLY 7 global unit meshes once for the entire app lifetime!
        unitBox = MeshResource.createBox(Vector3(1f, 1f, 1f)).apply { toGlobal() }
        unitSphere = MeshResource.createSphere(0.5f).apply { toGlobal() }
        unitPlane = MeshResource.createPlane(1f, 1f).apply { toGlobal() }
        unitCylinder = runCatching { MeshResource.createCylinder(0.5f, 1f).apply { toGlobal() } }.getOrElse { unitBox }
        unitCone = runCatching { MeshResource.createCone(0.5f, 1f).apply { toGlobal() } }.getOrElse { unitBox }
        unitCapsule = runCatching { MeshResource.createCapsule(0.35f, 1f).apply { toGlobal() } }.getOrElse { unitSphere }
        unitTorus = runCatching { MeshResource.createTorus(0.5f, 0.085f).apply { toGlobal() } }.getOrElse { unitPlane }

        // Preload our complete volumetric RGBA VFX sprite texture suite
        listOf(
            "art/vfx/vfx_fireball.png",
            "art/vfx/vfx_flame_pillar.png",
            "art/vfx/vfx_ice_cluster.png",
            "art/vfx/vfx_ice_hex_field.png",
            "art/vfx/vfx_lightning_a.png",
            "art/vfx/vfx_lightning_b.png",
            "art/vfx/vfx_vortex_swirl.png",
            "art/vfx/vfx_beam_plasma.png",
            "art/vfx/vfx_slash_wave.png",
            "art/vfx/vfx_shockwave_nova.png",
            "art/vfx/vfx_missile_comet.png",
            "art/vfx/vfx_quantum_orb.png",
            "art/vfx/bolt_chevron.png",
            "art/vfx/bolt_elec.png",
            "art/vfx/bolt_ice.png",
            "art/vfx/muzzle_star.png",
            "art/vfx/impact_burst.png",
            "art/vfx/shock_ring.png",
            "art/vfx/particle_glow.png",
            "art/deck/ring_glow.png",
            "art/deck/hex_glow.png",
        ).forEach { loadTex(it) }

        glowTex = vfxTextures["art/vfx/particle_glow.png"] ?: createRadialGlowTexture()

        val defaultMat = addMat(0xFFF2A93BL, 1f)
        val box = unitBox!!
        for (i in 0 until KIN_POOL_SIZE) {
            val e = Entity().apply {
                setName("kp_$i")
                enabled = false
                components.set(ModelComponent(mesh = box, material = defaultMat))
            }
            vfxRoot.addChild(e)
            pool.add(KinParticle(e).apply {
                lastMesh = box
                lastMat = defaultMat
                bounceY = deckTopY + 0.004f
            })
        }

        // Start with 64 slots, grow to 128 during lobby idle, and expand on demand thereafter.
        repeat(64) { createTransientSlot(box, defaultMat) }

        // Animate a single transform per number. Glyph children are reused across hits.
        repeat(DMG_POOL_SIZE) { i ->
            val e = Entity().apply { setName("dmg_$i"); enabled = false }
            vfxRoot.addChild(e)
            dmgPool.add(DamagePopup(e))
        }

        setupGpuParticles()
    }

    private fun createTransientSlot(mesh: MeshResource, mat: UnlitMaterial): TransientSlot {
        val idx = transientPool.size
        val e = Entity().apply {
            setName("tv_$idx")
            enabled = false
            components.set(ModelComponent(mesh = mesh, material = mat))
        }
        vfxRoot.addChild(e)
        return TransientSlot(e).apply {
            lastMesh = mesh
            lastMat = mat
            transientPool.add(this)
        }
    }

    fun loadTex(assetPath: String): TextureResource? {
        vfxTextures[assetPath]?.let { return it }
        val ctx = appContext ?: return null
        val bmp = ArtRepository.decodeRawBitmap(ctx, assetPath) ?: return null
        return try {
            TextureResource.create(bmp).apply { toGlobal() }.also { vfxTextures[assetPath] = it }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed loading VFX tex $assetPath: ${t.message}")
            null
        } finally {
            bmp.recycle()
        }
    }

    // ── Zero-Allocation Frame-Pooled Transient VFX Drawing API ──

    fun beginTransientFrame() {
        transientCursor = 0
        transientRebinds = 0
    }

    fun endTransientFrame(): Int {
        val used = transientCursor
        for (i in used until prevTransientUsed) {
            if (i < transientPool.size) {
                transientPool[i].entity.enabled = false
            }
        }
        prevTransientUsed = used
        lastTransientUsed = used
        return used
    }

    private fun acquireTransient(mesh: MeshResource?, mat: UnlitMaterial): Entity? {
        if (!attached || disposed || mesh == null || transientCursor >= MAX_TRANSIENT_SLOTS) return null
        val slot = if (transientCursor < transientPool.size) {
            transientPool.takeRenderSlot(transientCursor, prevTransientUsed) {
                it.lastMesh === mesh && it.lastMat === mat
            }
        } else {
            createTransientSlot(mesh, mat)
        }
        transientCursor++
        if (slot.lastMesh !== mesh || slot.lastMat !== mat) {
            transientRebinds++
            slot.entity.components.set(ModelComponent(mesh = mesh, material = mat))
            slot.lastMesh = mesh
            slot.lastMat = mat
        }
        // Claimed slots below prevTransientUsed were already enabled, including any swaps.
        if (transientCursor > prevTransientUsed) slot.entity.enabled = true
        return slot.entity
    }

    fun drawBox(pos: Vector3, rot: EulerAngles, scale: Vector3, colorHex: Long, alpha: Float = 1f, additive: Boolean = true) {
        val mat = if (additive) addMat(colorHex, alpha) else solidMat(colorHex)
        val e = acquireTransient(unitBox, mat) ?: return
        val tr = e.t(); tr.position = pos; tr.eulerAngles = rot; tr.scaleVector = scale
    }

    fun drawSphere(pos: Vector3, scale: Vector3, colorHex: Long, alpha: Float = 1f, additive: Boolean = true) {
        val mat = if (additive) addMat(colorHex, alpha) else solidMat(colorHex)
        val e = acquireTransient(unitSphere, mat) ?: return
        val tr = e.t(); tr.position = pos; tr.eulerAngles = EulerAngles(0f, 0f, 0f); tr.scaleVector = scale
    }

    fun drawSphere(pos: Vector3, radius: Float, colorHex: Long, alpha: Float = 1f, additive: Boolean = true) {
        val d = radius * 2f
        drawSphere(pos, Vector3(d, d, d), colorHex, alpha, additive)
    }

    fun drawCylinder(pos: Vector3, rot: EulerAngles, radius: Float, height: Float, colorHex: Long, alpha: Float = 1f, additive: Boolean = true) {
        val mat = if (additive) addMat(colorHex, alpha) else solidMat(colorHex)
        val e = acquireTransient(unitCylinder, mat) ?: return
        val d = radius * 2f
        val tr = e.t(); tr.position = pos; tr.eulerAngles = rot; tr.scaleVector = Vector3(d, height, d)
    }

    fun drawCone(pos: Vector3, rot: EulerAngles, radius: Float, height: Float, colorHex: Long, alpha: Float = 1f, additive: Boolean = true) {
        val mat = if (additive) addMat(colorHex, alpha) else solidMat(colorHex)
        val e = acquireTransient(unitCone, mat) ?: return
        val d = radius * 2f
        val tr = e.t(); tr.position = pos; tr.eulerAngles = rot; tr.scaleVector = Vector3(d, height, d)
    }

    fun drawCapsule(pos: Vector3, rot: EulerAngles, scale: Vector3, colorHex: Long, alpha: Float = 1f, additive: Boolean = true) {
        val mat = if (additive) addMat(colorHex, alpha) else solidMat(colorHex)
        val e = acquireTransient(unitCapsule, mat) ?: return
        val tr = e.t(); tr.position = pos; tr.eulerAngles = rot; tr.scaleVector = scale
    }

    fun drawTorus(pos: Vector3, rot: EulerAngles, radius: Float, thicknessScale: Float, colorHex: Long, alpha: Float = 1f) {
        val mat = addMat(colorHex, alpha)
        val e = acquireTransient(unitTorus, mat) ?: return
        val d = radius * 2f
        val tr = e.t(); tr.position = pos; tr.eulerAngles = rot; tr.scaleVector = Vector3(d, d * thicknessScale, d)
    }

    fun drawTexPlane(
        assetPath: String,
        pos: Vector3,
        rot: EulerAngles,
        width: Float,
        height: Float,
        colorHex: Long,
        alpha: Float = 1f,
        additive: Boolean = true,
    ) {
        val mat = if (additive) addTexMat(assetPath, colorHex, alpha) else transTexMat(assetPath, colorHex, alpha)
        val e = acquireTransient(unitPlane, mat) ?: return
        val tr = e.t(); tr.position = pos; tr.eulerAngles = rot; tr.scaleVector = Vector3(width, height, 1f)
    }

    /** Draws 2 perpendicular crossed upright sprite planes (`yaw` & `yaw+90°`) for rich 3D volumetric readability from any angle! */
    fun drawCrossedVertical(
        assetPath: String,
        pos: Vector3,
        yawDeg: Float,
        width: Float,
        height: Float,
        colorHex: Long = 0xFFFFFFFFL,
        alpha: Float = 1f,
    ) {
        drawTexPlane(assetPath, pos, EulerAngles(0f, yawDeg, 0f), width, height, colorHex, alpha)
        drawTexPlane(assetPath, pos, EulerAngles(0f, yawDeg + 90f, 0f), width, height, colorHex, alpha)
    }

    /** During lobby idle, prepare one resource per frame to avoid a burst of native allocations. */
    fun prewarmNextResource() {
        if (!attached || disposed) return
        if (skillWarmCursor < SkillGlyph.entries.size) {
            val glyph = SkillGlyph.entries[skillWarmCursor++]
            skillMaterial(glyph)
            return
        }
        if (contactWarmCursor < ContactArt.entries.size + statusTextures.size + 1) {
            val index = contactWarmCursor++
            val state = index - ContactArt.entries.size
            when {
                state < 0 -> addTexMat(ContactArt.entries[index].texture, 0xFFFFFFFFL)
                state < statusTextures.size -> addTexMat(statusTextures[state], 0xFFFFFFFFL, .875f)
                else -> addTexMat(RAGE_TEXTURE, 0xFFFFFFFFL, .875f)
            }
            return
        }
        if (glyphCursor < damageGlyphs.size) {
            warmDamageGlyph()
            return
        }
        // Spread pooled child creation over idle frames. Only the parent moves during animation.
        if (letterCursor < DMG_POOL_SIZE * 7) {
            val popup = dmgPool[letterCursor % DMG_POOL_SIZE]
            if (popup.letters.size <= letterCursor / DMG_POOL_SIZE) addLetter(popup)
            letterCursor++
        }
        if (transientPool.size < 128) createTransientSlot(unitBox ?: return, addMat(0xFFF2A93BL))
    }

    private fun warmDamageGlyph() {
        val index = glyphCursor++
        val ink = DamageText.Ink.entries.first { index < glyphOffsets[it.ordinal + 1] }
        damageGlyphs[index] = createDamageGlyph(ink.glyphs[index - glyphOffsets[ink.ordinal]], ink)
    }

    private fun addLetter(popup: DamagePopup): LetterSlot {
        val letter = Entity().apply {
            enabled = false
            setName("digit_${popup.letters.size}")
        }
        popup.entity.addChild(letter)
        return LetterSlot(letter).also { popup.letters.add(it) }
    }

    private fun setPopupText(popup: DamagePopup, text: String, crit: Boolean, ink: DamageText.Ink): Boolean {
        val offset = glyphOffsets[ink.ordinal]
        val alphabet = ink.glyphs
        var width = 0f
        // Validate the whole label before replacing a live popup. Never show a partial number.
        for (ch in text) {
            val glyph = damageGlyphs[offset + alphabet.indexOf(ch)] ?: return false
            width += glyph.advance
        }
        var x = -width * .5f
        for (i in text.indices) {
            val glyph = damageGlyphs[offset + alphabet.indexOf(text[i])]!!
            val slot = popup.letters.getOrNull(i) ?: addLetter(popup)
            if (slot.glyph !== glyph) {
                slot.entity.components.set(ModelComponent(mesh = unitPlane!!, material = glyph.material))
                slot.entity.t().scaleVector = Vector3(glyph.width, 1f, 1f)
                slot.glyph = glyph
            }
            slot.entity.t().position = Vector3(x + glyph.advance * .5f, 0f, 0f)
            if (i >= popup.visibleLetters) slot.entity.enabled = true
            x += glyph.advance
        }
        for (i in text.length until popup.visibleLetters) popup.letters[i].entity.enabled = false
        popup.visibleLetters = text.length
        popup.baseH = min(if (crit) .035f else .027f, (if (crit) .175f else .118f) / width)
        return true
    }

    private fun spawnDamagePopup(pos: Vector3, event: BattleSimulation.VfxEvent) {
        val amount = event.damage
        if (!attached || disposed || amount <= 0L || dmgPool.isEmpty()) return
        val isCrit = event.kind == BattleSimulation.VfxKind.CRIT_HIT
        val priority = isCrit || event.kind == BattleSimulation.VfxKind.PERCENT_DAMAGE
        if (!priority && dmgSpawnThrottle > 0f) return
        val number = DamageText.format(amount)
        showPopup(pos, if (isCrit) DamageText.CRITICAL + number else number, priority, false,
            DamageText.ink(event.damageStyle, isCrit))
    }

    private fun gemNotice(pos: Vector3, symbol: Char) {
        if (!attached || disposed || dmgPool.isEmpty()) return
        showPopup(pos, symbol.toString(), true, true, DamageText.noticeInk(symbol))
    }

    private fun showPopup(pos: Vector3, text: String, isCrit: Boolean, notice: Boolean, ink: DamageText.Ink) {
        val slot = dmgPool.firstOrNull { !it.active } ?: if (isCrit) {
            dmgPool.firstOrNull { !it.isCrit }
                ?: dmgPool.indices.firstOrNull { !dmgPool[(it + dmgCursor) % dmgPool.size].gemNotice }
                    ?.let { val i = (it + dmgCursor) % dmgPool.size; dmgCursor = i + 1; dmgPool[i] }
                ?: return
        } else return
        if (!setPopupText(slot, text, isCrit, ink)) return
        if (!isCrit) dmgSpawnThrottle = 0.08f
        slot.gemNotice = notice
        slot.active = true
        slot.isCrit = isCrit
        slot.age = 0f
        slot.maxLife = if (isCrit) 0.68f else 0.46f
        slot.x = pos.x + (rng.nextFloat() - 0.5f) * 0.036f
        slot.y = pos.y + (if (notice) .118f else if (isCrit) 0.058f else 0.038f)
        slot.z = pos.z + 0.014f
        slot.vx = (rng.nextFloat() - 0.5f) * 0.055f
        slot.vy = if (isCrit) 0.25f else 0.19f
        slot.entity.enabled = true
    }

    private fun createDamageGlyph(ch: Char, ink: DamageText.Ink): DamageGlyph? {
        val label = when (ch) {
            DamageText.CRITICAL -> "暴击"
            DamageText.EXECUTE -> "秒杀"
            DamageText.CAPPED -> "秒杀达上限"
            DamageText.TELEPORT -> "传送"
            else -> ch.toString()
        }
        val h = 64
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 44f
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 6f
        }
        val advance = paint.measureText(label) + if (ch == DamageText.CRITICAL) 9f else 2f
        val w = advance.toInt() + 12
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val fm = paint.fontMetrics
        val baseline = h * 0.5f - (fm.ascent + fm.descent) * 0.5f
        paint.style = Paint.Style.STROKE
        paint.color = ink.outline
        canvas.drawText(label, w * .5f, baseline, paint)
        paint.style = Paint.Style.FILL
        paint.color = ink.fill
        canvas.drawText(label, w * .5f, baseline, paint)
        var texture: TextureResource? = null
        var material: UnlitMaterial? = null
        return try {
            val tex = TextureResource.create(bmp).also { texture = it }.apply { toGlobal() }
            val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).also { material = it }.apply {
                setBaseColor(Color4.WHITE)
                setBaseColorTexture(tex)
                setDepthWrite(false)
                toGlobal()
            }
            DamageGlyph(tex, mat, w.toFloat() / h, advance / h)
        } catch (t: Throwable) {
            runCatching { material?.close() }
            runCatching { texture?.close() }
            Log.w(TAG, "Failed creating damage glyph $ch: ${t.message}")
            null
        } finally {
            bmp.recycle()
        }
    }

    private fun createRadialGlowTexture(): TextureResource? {
        val sz = 64
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = sz * 0.5f
        val grad = RadialGradient(
            cx, cx, cx,
            intArrayOf(0xFFFFFFFF.toInt(), 0xEEFFFFFF.toInt(), 0x55FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.28f, 0.65f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cx, cx, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = grad })
        return try {
            TextureResource.create(bmp).apply { toGlobal() }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed creating radial glow texture: ${t.message}")
            null
        } finally {
            bmp.recycle()
        }
    }

    private fun setupGpuParticles() {
        val tex = glowTex ?: return
        runCatching {
            // Keep ONLY 2 on-demand pooled GPU explosion/death burst emitters (max=20).
            // Always-on portal vortex & muzzle GPU emitters are omitted to guarantee locked 90 FPS GPU budget
            // (rift portals already have spinning ring_glow.png; muzzle already has p1MuzzleGroup starburst!).
            for (i in 0 until GPU_BURST_POOL_SIZE) {
                val bpc = ParticleComponent().apply {
                    isEmitting = false
                    isLoop = true
                    isMainSimulationEnabled = true
                    emitterShape = ParticleEmitterShape(
                        type = ParticleEmitterShapeType.SPHERE,
                        size = Vector3(0.022f, 0.022f, 0.022f),
                        emissionLocation = ParticleEmissionLocation.VOLUME,
                        vertexCount = Int3(1, 1, 1),
                        emissionSpace = ParticleEmissionSpace.LOCAL,
                        emissionDirection = Vector3(0f, 1f, 0f),
                        radialSpan = 360f,
                        torusInnerRadius = 0f,
                    )
                    birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 0f, 0f)
                    mainBurstCount = ParticleIntVaryingProperty(ParticleVaryingPropertyType.RANDOM, 8, 14)
                    mainBurstInterval = 0.09f
                    mainBurstTime = -1f
                    mainBurstCycles = 1
                    mainBurstProbability = 1f
                    mainSimulation.apply {
                        maxParticleCount = 20
                        simulationSpace = ParticleSpace.LOCAL
                        startColor = ParticleColorVaryingProperty(
                            ParticleVaryingPropertyType.RANDOM,
                            Color4(1f, 0.85f, 0.3f, 1f),
                            Color4(1f, 0.35f, 0.08f, 1f),
                        )
                        startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.011f, 0.022f)
                        startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.22f, 0.62f)
                        lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.20f, 0.42f)
                        emitSpreadingAngle = 140f
                        isMotionEnabled = true
                        acceleration = Vector3(0f, -1.25f, 0f)
                        drag = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, 0.35f, 0.35f)
                        isColorGradientEnabled = true
                        colorGradient = ParticleColorGradient(
                            colorType = ParticleColorType.LINEAR,
                            startColor = Color4.WHITE,
                            endColor = Color4(1f, 1f, 1f, 0f),
                        )
                        isSizeCurveEnabled = true
                        sizeCurveX.apply { curveType = ParticleCurveType.LINEAR; start = 1.0f; end = 0.08f }
                        sizeCurveY.apply { curveType = ParticleCurveType.LINEAR; start = 1.0f; end = 0.08f }
                        material.apply {
                            materialType = ParticleMaterialType.DEFAULT_UNLIT
                            blendingMode = ParticleBlendingMode.ADDITIVE
                            colorMode = ParticleColorMode.MULTIPLY
                            baseColorMap = tex
                        }
                    }
                }
                val be = Entity().apply {
                    setName("gpu_burst_$i")
                    components[ParticleComponent::class.java] = bpc
                }
                vfxRoot.addChild(be)
                gpuBursts.add(GpuBurstSlot(be, bpc))
            }
            gpuParticlesReady = true
            Log.i(TAG, "GPU ParticleComponent engine READY (90 FPS lean: bursts=$GPU_BURST_POOL_SIZE, kinPool=$KIN_POOL_SIZE, dmgPool=$DMG_POOL_SIZE)")
        }.onFailure { t ->
            gpuParticlesReady = false
            Log.w(TAG, "Native GPU ParticleComponent unavailable: ${t.message}")
        }
    }

    fun configureBiomeEmitters(boardW: Float, boardD: Float, deckTopY: Float, colorHex1: Long, colorHex2: Long) {
        if (!gpuParticlesReady || disposed) return
        val c1 = hexColor(colorHex1, 1f)
        val c2 = hexColor(colorHex2, 1f)
        val portalZ = -boardD * 0.455f + 0.025f
        val fracs = listOf(-0.28f, 0f, 0.28f)
        runCatching {
            portalEmitters.forEachIndexed { i, (e, pc) ->
                val sz = if (i == 1) 0.22f else 0.175f
                e.t().position = Vector3(boardW * fracs[i], deckTopY + sz * 0.44f, portalZ)
                pc.mainSimulation.startColor = ParticleColorVaryingProperty(ParticleVaryingPropertyType.RANDOM, c1, c2)
            }
        }
    }

    fun spawnGpuBurst(pos: Vector3, cHex1: Long, cHex2: Long, scale: Float = 1f, rate: Float = 240f, durationSec: Float = 0.065f) {
        if (!gpuParticlesReady || gpuBursts.isEmpty() || disposed) return
        // LOCAL simulation moves live particles when its parent moves. Keep the emitter
        // at its origin until the last particle emitted there finishes its lifetime.
        val slot = gpuBursts.firstOrNull { it.reusableAfter <= 0f } ?: return
        runCatching {
            slot.entity.t().scaleVector = Vector3(1f, 1f, 1f)
            slot.entity.t().position = pos
            val s = scale.coerceIn(0.45f, 2.4f)
            slot.comp.apply {
                isEmitting = false
                birthRateFull = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, rate * s, rate * s)
                mainSimulation.apply {
                    startColor = ParticleColorVaryingProperty(
                        ParticleVaryingPropertyType.RANDOM,
                        hexColor(cHex1, 1f),
                        hexColor(cHex2, 1f),
                    )
                    startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.011f * s, 0.024f * s)
                    startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.20f * s, 0.62f * s)
                    lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.22f, 0.48f)
                }
                isEmitting = true
            }
            slot.stopTimer = durationSec
            slot.reusableAfter = durationSec + .50f
        }
    }

    /** Launches a celebratory 3D MR firework burst above the tabletop when opening a Yellow (5+) / Red (6+) / Supreme (7) chest! */
    fun spawnChestCelebration(pos: Vector3, rarity: Int) {
        if (!attached || disposed) return
        val primary = when {
            rarity >= 7 -> 0xFFFDE047L
            rarity == 6 -> 0xFFEF4444L
            rarity == 5 -> 0xFFFACC15L
            else -> 0xFFA855F7L
        }
        val secondary = when {
            rarity >= 7 -> 0xFF38BDF8L
            rarity == 6 -> 0xFFFACC15L
            rarity == 5 -> 0xFFFFF59DL
            else -> 0xFFFFFFFFL
        }
        val s = if (rarity >= 6) 1.95f else if (rarity >= 5) 1.55f else 1.0f
        spawnGpuBurst(pos, primary, secondary, scale = s, rate = 480f, durationSec = if (rarity >= 6) 0.22f else 0.14f)
        val count = if (rarity >= 6) 18 else if (rarity >= 5) 12 else 6
        repeat(count) { idx ->
            val a = (idx.toFloat() / count) * (PI.toFloat() * 2f) + rng.nextFloat() * 0.25f
            val sp = (0.28f + rng.nextFloat() * 0.42f) * (if (rarity >= 5) 1.25f else 0.85f)
            val col = when {
                rarity >= 7 -> listOf(0xFFFDE047L, 0xFFF472B6L, 0xFF38BDF8L, 0xFFA855F7L)[idx % 4]
                idx % 2 == 0 -> primary
                else -> secondary
            }
            alloc(ParticleKind.SPARK, addMat(col, 1f), unitCone)?.apply {
                x = pos.x; y = pos.y; z = pos.z
                vx = cos(a) * sp; vy = 0.36f + rng.nextFloat() * 0.42f; vz = sin(a) * sp
                gravity = -1.1f; drag = 0.94f; maxLife = 0.55f + rng.nextFloat() * 0.35f
                sx = 0.010f; sy = 0.056f; sz = 0.010f
            }
        }
    }

    fun pulseMuzzleGpu(pos: Vector3, aimYawRad: Float, colorHex: Long) {
        if (!gpuParticlesReady || disposed) return
        val (e, pc) = muzzleEmitter ?: return
        runCatching {
            e.t().position = pos
            e.t().eulerAngles = EulerAngles(0f, -(aimYawRad * 180f / PI.toFloat()), 0f)
            pc.mainSimulation.startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.RANDOM,
                Color4(1f, 0.98f, 0.78f, 1f),
                hexColor(colorHex, 1f),
            )
            pc.isEmitting = true
            muzzleEmitTimer = 0.055f
        }
    }

    fun consumeEvents(
        events: MutableList<BattleSimulation.VfxEvent>,
        toLocal: (Float, Float, Float) -> Vector3,
        commanderLocalPos: Vector3,
        deckTopY: Float,
        shotOrigin: (BattleSimulation.ShotEmitter) -> Vector3?,
    ) {
        if (!attached || disposed || events.isEmpty()) return
        val busy = budget.busy
        for (i in events.indices) {
            val ev = events[i]
            if (!budget.drawEvent(ev)) continue
            val p = ev.emitter?.let(shotOrigin) ?: toLocal(ev.x, ev.z, ev.y)
            when (ev.kind) {
                BattleSimulation.VfxKind.GEM_EXECUTE -> gemNotice(p, DamageText.EXECUTE)
                BattleSimulation.VfxKind.GEM_TELEPORT -> gemNotice(p, DamageText.TELEPORT)
                BattleSimulation.VfxKind.GEM_CAPPED -> gemNotice(p, DamageText.CAPPED)
                BattleSimulation.VfxKind.PERCENT_DAMAGE -> spawnDamagePopup(p, ev)
                BattleSimulation.VfxKind.MUZZLE -> {
                    val yaw = atan2(ev.x2, max(0.05f, ev.z2))
                    val muzY = p.y
                    // 2 tapered 3D sparks + 1 spinning 3D brass casing straight from raised rifle breech!
                    repeat(2) {
                        val spread = (rng.nextFloat() - 0.5f) * 0.52f
                        val sp = 0.62f + rng.nextFloat() * 0.52f
                        val ang = yaw + spread
                        alloc(ParticleKind.SPARK, addMat(if (it == 0) 0xFFFFFFFFL else ev.colorHex, 1f), unitCone)?.apply {
                            x = p.x; y = muzY; z = p.z
                            vx = sin(ang) * sp; vy = (rng.nextFloat() - 0.30f) * 0.16f; vz = -cos(ang) * sp
                            gravity = -0.25f; drag = 0.90f; maxLife = 0.10f + rng.nextFloat() * 0.07f
                            sx = 0.006f; sy = 0.040f; sz = 0.006f
                        }
                    }
                    alloc(ParticleKind.SHELL, solidMat(0xFFFACC15L), unitCylinder)?.apply {
                        x = p.x + 0.016f; y = muzY - 0.006f; z = p.z + 0.025f
                        vx = 0.16f + rng.nextFloat() * 0.10f
                        vy = 0.22f + rng.nextFloat() * 0.12f
                        vz = 0.06f + rng.nextFloat() * 0.08f
                        gravity = -1.8f; drag = 0.99f; maxLife = 0.42f
                        sx = 0.0045f; sy = 0.012f; sz = 0.0045f
                        spinX = 520f; spinY = 380f; spinZ = 640f
                        bounceY = deckTopY + 0.092f
                    }
                }

                BattleSimulation.VfxKind.HIT, BattleSimulation.VfxKind.CRIT_HIT -> {
                    val isCrit = ev.kind == BattleSimulation.VfxKind.CRIT_HIT
                    val hitY = max(deckTopY + 0.028f, p.y)
                    // The authored flash comes from the actual damage contact, never from
                    // an evaded projectile's collision. Keep the physical sparks and text.
                    if (ev.damage <= 0) continue
                    val cnt = if (busy) (if (isCrit) 1 else 0) else (if (isCrit) 3 else 1)
                    repeat(cnt) { idx ->
                        val a = rng.nextFloat() * (PI.toFloat() * 2f)
                        val sp = (if (isCrit) 0.42f else 0.28f) + rng.nextFloat() * 0.30f
                        val c = if (idx == 0) 0xFFFFFFFFL else if (isCrit) 0xFFFDE047L else ev.colorHex
                        alloc(ParticleKind.SPARK, addMat(c, 1f), unitCone)?.apply {
                            x = p.x; y = hitY; z = p.z
                            vx = cos(a) * sp; vy = 0.15f + rng.nextFloat() * (if (isCrit) 0.34f else 0.20f); vz = sin(a) * sp
                            gravity = -1.5f; drag = 0.91f; maxLife = if (isCrit) 0.23f else 0.15f
                            sx = if (isCrit) 0.0065f else 0.0045f
                            sy = if (isCrit) 0.038f else 0.024f
                            sz = sx
                        }
                    }
                    if (ev.damage > 0) {
                        spawnDamagePopup(Vector3(p.x, hitY, p.z), ev)
                    }
                }

                BattleSimulation.VfxKind.SHIELD_HIT -> {
                    alloc(ParticleKind.HIT_STAR, addTexMat("art/vfx/shock_ring.png", 0xFF7DD3FCL, 0.95f), unitPlane)?.apply {
                        x = p.x; y = max(deckTopY + 0.03f, p.y); z = p.z + 0.018f
                        maxLife = 0.18f; sx = 0.068f; sy = 0.068f; sz = 1f; rotZ = rng.nextFloat() * 180f
                    }
                    repeat(if (busy) 1 else 3) {
                        val a = rng.nextFloat() * (PI.toFloat() * 2f)
                        val sp = 0.28f + rng.nextFloat() * 0.20f
                        alloc(ParticleKind.SPARK, addMat(if (it == 0) 0xFFFFFFFFL else 0xFF7DD3FCL, 1f), unitCone)?.apply {
                            x = p.x; y = max(deckTopY + 0.03f, p.y); z = p.z + 0.015f
                            vx = cos(a) * sp; vy = 0.12f + rng.nextFloat() * 0.22f; vz = abs(sin(a)) * sp * 0.65f
                            gravity = -0.8f; drag = 0.92f; maxLife = 0.19f
                            sx = 0.005f; sy = 0.026f; sz = 0.005f
                        }
                    }
                }

                BattleSimulation.VfxKind.DEATH -> {
                    val s = ev.scale
                    alloc(ParticleKind.RING_PUFF, addTexMat("art/vfx/vfx_shockwave_nova.png", ev.colorHex, 0.94f), unitPlane)?.apply {
                        x = p.x; y = deckTopY + 0.012f; z = p.z
                        maxLife = 0.30f
                        val rs = 0.055f * sqrt(s)
                        sx = rs; sy = rs; sz = 1f
                    }
                    repeat(if (busy && s <= 1f) 1 else (3 * s).toInt().coerceIn(3, 6)) {
                        val a = rng.nextFloat() * (PI.toFloat() * 2f)
                        val sp = (0.18f + rng.nextFloat() * 0.32f) * sqrt(s)
                        alloc(ParticleKind.SHARD, solidMat(if (it % 3 == 0) 0xFFFDE047L else ev.colorHex), unitBox)?.apply {
                            x = p.x; y = max(deckTopY + 0.02f, p.y); z = p.z
                            vx = cos(a) * sp; vy = (0.28f + rng.nextFloat() * 0.34f) * sqrt(s); vz = sin(a) * sp
                            gravity = -2.2f; drag = 0.97f; maxLife = 0.38f + rng.nextFloat() * 0.22f
                            val sz0 = (0.009f + rng.nextFloat() * 0.008f) * sqrt(s)
                            sx = sz0; sy = sz0 * 0.8f; sz = sz0 * 1.25f
                            spinX = (rng.nextFloat() - 0.5f) * 680f
                            spinY = (rng.nextFloat() - 0.5f) * 680f
                            spinZ = (rng.nextFloat() - 0.5f) * 680f
                            bounceY = deckTopY + sz0 * 0.5f
                        }
                    }
                    val orbCount = if (s > 2.2f) 4 else if (s > 1.3f) 2 else 1
                    repeat(orbCount) {
                        alloc(ParticleKind.XP_ORB, addMat(if (it % 2 == 0) 0xFFFACC15L else 0xFF4CC9F0L, 1f), unitSphere)?.apply {
                            x = p.x + (rng.nextFloat() - 0.5f) * 0.04f
                            y = max(deckTopY + 0.03f, p.y)
                            z = p.z + (rng.nextFloat() - 0.5f) * 0.04f
                            vx = (rng.nextFloat() - 0.5f) * 0.28f
                            vy = 0.34f + rng.nextFloat() * 0.20f
                            vz = (rng.nextFloat() - 0.5f) * 0.24f
                            gravity = -0.6f; drag = 0.95f; maxLife = 0.68f + it * 0.07f
                            val os = if (s > 2f) 0.022f else 0.015f
                            sx = os; sy = os; sz = os
                            targetX = commanderLocalPos.x
                            targetY = commanderLocalPos.y + 0.06f
                            targetZ = commanderLocalPos.z
                        }
                    }
                }

                BattleSimulation.VfxKind.EXPLOSION, BattleSimulation.VfxKind.MECH_LAND -> {
                    val s = ev.scale
                    val red = (ev.colorHex ushr 16) and 255L
                    val blue = ev.colorHex and 255L
                    val hot = ev.kind == BattleSimulation.VfxKind.EXPLOSION && red > blue * 2
                    val flash = if (hot) "art/vfx/vfx_fireball.png" else "art/vfx/vfx_shockwave_nova.png"
                    alloc(ParticleKind.HIT_STAR, addTexMat(flash, if (hot) 0xFFFFFFFFL else ev.colorHex), unitPlane)?.apply {
                        x = p.x; y = deckTopY + 0.055f; z = p.z
                        maxLife = 0.28f; val es = 0.19f * sqrt(s); sx = es; sy = es; sz = 1f; spinZ = 190f
                    }
                    // Real 3D rising flame plumes & glowing debris spheres (NOT flat 2D decals!)
                    repeat(if (busy) 2 else (4 * s).toInt().coerceIn(3, 6)) {
                        val a = rng.nextFloat() * (PI.toFloat() * 2f)
                        val r = rng.nextFloat() * 0.055f * s
                        val isCore = it % 2 == 0
                        alloc(ParticleKind.FLAME, addMat(if (isCore && hot) 0xFFFFF59DL else ev.colorHex, 0.95f), if (isCore) unitSphere else unitCone)?.apply {
                            x = p.x + cos(a) * r; y = deckTopY + 0.025f; z = p.z + sin(a) * r
                            vx = cos(a) * (0.14f + rng.nextFloat() * 0.22f) * s
                            vy = (0.22f + rng.nextFloat() * 0.32f) * sqrt(s)
                            vz = sin(a) * (0.14f + rng.nextFloat() * 0.22f) * s
                            gravity = -0.35f; drag = 0.92f; maxLife = 0.30f + rng.nextFloat() * 0.20f
                            val fs = (0.024f + rng.nextFloat() * 0.018f) * sqrt(s)
                            sx = fs; sy = if (isCore) fs else fs * 2.1f; sz = fs
                            rotX = (rng.nextFloat() - 0.5f) * 32f
                            rotY = rng.nextFloat() * 180f
                            rotZ = (rng.nextFloat() - 0.5f) * 32f
                        }
                    }
                }

                BattleSimulation.VfxKind.LIGHTNING -> {
                    val s = ev.scale
                    repeat(if (busy) 2 else (4 * s).toInt().coerceIn(3, 6)) {
                        val a = rng.nextFloat() * (PI.toFloat() * 2f)
                        val sp = 0.38f + rng.nextFloat() * 0.50f
                        alloc(ParticleKind.SPARK, addMat(if (it % 2 == 0) 0xFFFFFFFFL else 0xFFC084FCL, 1f), unitCone)?.apply {
                            x = p.x; y = deckTopY + 0.02f + rng.nextFloat() * 0.14f; z = p.z
                            vx = cos(a) * sp; vy = 0.14f + rng.nextFloat() * 0.42f; vz = sin(a) * sp
                            gravity = -0.9f; drag = 0.89f; maxLife = 0.18f + rng.nextFloat() * 0.12f
                            sx = 0.006f; sy = 0.048f; sz = 0.006f
                        }
                    }
                }

                BattleSimulation.VfxKind.ICE_SHATTER -> {
                    val s = ev.scale
                    // Real 3D faceted crystalline ice spires erupting upward at varied 3D tilt angles!
                    val spikes = if (busy) 3 else (5 * s).toInt().coerceIn(4, 7)
                    repeat(spikes) { idx ->
                        val a = (idx.toFloat() / spikes) * (PI.toFloat() * 2f) + rng.nextFloat() * 0.35f
                        val r = (0.024f + rng.nextFloat() * 0.048f) * s
                        val mat = if (idx % 2 == 0) solidMat(0xFF7DD3FCL) else addMat(0xFFBAE6FDL, 0.92f)
                        alloc(ParticleKind.ICE_SPIKE, mat, unitCone)?.apply {
                            x = p.x + cos(a) * r; y = deckTopY + 0.012f; z = p.z + sin(a) * r
                            maxLife = 0.62f + rng.nextFloat() * 0.24f
                            val radIce = (0.016f + rng.nextFloat() * 0.012f) * sqrt(s)
                            val hIce = (0.072f + rng.nextFloat() * 0.048f) * sqrt(s)
                            sx = radIce; sy = hIce; sz = radIce
                            rotX = sin(a) * 24f; rotY = a * 57.3f; rotZ = -cos(a) * 24f
                        }
                    }
                }

                BattleSimulation.VfxKind.SPAWN -> {
                    alloc(ParticleKind.RING_PUFF, addTexMat("art/vfx/shock_ring.png", ev.colorHex, 0.88f), unitPlane)?.apply {
                        x = p.x; y = deckTopY + 0.015f; z = p.z
                        maxLife = 0.32f
                        val rs = 0.050f * ev.scale
                        sx = rs; sy = rs; sz = 1f
                    }
                }

                BattleSimulation.VfxKind.WALL_HIT -> {
                    repeat(if (budget.crowded) 1 else 4) {
                        alloc(ParticleKind.SPARK, addMat(ev.colorHex, 1f), unitCone)?.apply {
                            x = p.x + (rng.nextFloat() - 0.5f) * 0.05f
                            y = deckTopY + 0.165f
                            z = p.z
                            vx = (rng.nextFloat() - 0.5f) * 0.42f; vy = 0.16f + rng.nextFloat() * 0.30f; vz = -(0.12f + rng.nextFloat() * 0.24f)
                            gravity = -1.4f; drag = 0.92f; maxLife = 0.22f
                            sx = 0.0055f; sy = 0.032f; sz = 0.0055f
                        }
                    }
                }

                BattleSimulation.VfxKind.LEVEL_UP -> {
                    repeat(5) { idx ->
                        val a = (idx / 5f) * (PI.toFloat() * 2f)
                        alloc(ParticleKind.FLAME, addMat(if (idx % 2 == 0) 0xFFFDE047L else 0xFFFFFFFFL, 1f), unitSphere)?.apply {
                            x = commanderLocalPos.x + cos(a) * 0.065f; y = deckTopY + 0.10f; z = commanderLocalPos.z + sin(a) * 0.065f
                            vx = cos(a) * 0.11f; vy = 0.52f + rng.nextFloat() * 0.28f; vz = sin(a) * 0.11f
                            gravity = -0.2f; drag = 0.96f; maxLife = 0.52f
                            sx = 0.015f; sy = 0.038f; sz = 0.015f
                        }
                    }
                }

                BattleSimulation.VfxKind.MERC_SHOT, BattleSimulation.VfxKind.MECH_SHOT -> {
                    val isMech = ev.kind == BattleSimulation.VfxKind.MECH_SHOT
                    repeat(if (isMech) 4 else 2) {
                        val a = rng.nextFloat() * (PI.toFloat() * 2f)
                        alloc(ParticleKind.SPARK, addMat(if (it == 0) 0xFFFFFFFFL else ev.colorHex, 1f), unitCone)?.apply {
                            x = p.x; y = if (isMech) deckTopY + .135f else p.y; z = p.z
                            vx = cos(a) * 0.24f; vy = 0.10f + rng.nextFloat() * 0.18f; vz = -(0.35f + rng.nextFloat() * 0.32f)
                            gravity = -0.5f; drag = 0.90f; maxLife = 0.14f
                            sx = if (isMech) 0.007f else 0.0045f; sy = if (isMech) 0.038f else 0.026f; sz = sx
                        }
                    }
                }

                BattleSimulation.VfxKind.BURROW_EMERGE -> {
                    repeat(5) {
                        val a = rng.nextFloat() * (PI.toFloat() * 2f)
                        val sp = 0.16f + rng.nextFloat() * 0.22f
                        alloc(ParticleKind.SHARD, solidMat(if (it % 2 == 0) 0xFF9A502BL else 0xFFD97706L), unitBox)?.apply {
                            x = p.x; y = deckTopY + 0.01f; z = p.z
                            vx = cos(a) * sp; vy = 0.28f + rng.nextFloat() * 0.22f; vz = sin(a) * sp
                            gravity = -2.0f; drag = 0.97f; maxLife = 0.40f
                            sx = 0.012f; sy = 0.010f; sz = 0.012f
                            spinX = 400f; spinY = 300f; spinZ = 500f
                            bounceY = deckTopY + 0.005f
                        }
                    }
                }

                BattleSimulation.VfxKind.LASER, BattleSimulation.VfxKind.WIND -> {
                    val glyph = if (ev.kind == BattleSimulation.VfxKind.LASER) "art/vfx/shock_ring.png"
                        else "art/vfx/vfx_slash_wave.png"
                    alloc(ParticleKind.RING_PUFF, addTexMat(glyph, ev.colorHex, .75f), unitPlane)?.apply {
                        x = p.x; y = deckTopY + .014f; z = p.z
                        maxLife = .19f
                        sx = .082f * ev.scale; sy = sx; sz = 1f
                    }
                }
                BattleSimulation.VfxKind.RELOAD,
                // Track marks use the crawler's actual lane, which may differ from the deploy event.
                BattleSimulation.VfxKind.CRAWLER_DEPLOY,
                BattleSimulation.VfxKind.BOSS_WARN -> Unit
            }
        }
        events.clear()
    }

    internal fun emitContinuousPoolParticles(
        dt: Float,
        sim: BattleSimulation,
        toLocal: (Float, Float, Float) -> Vector3,
        deckTopY: Float,
        shots: ShotProjection,
    ) {
        if (!attached || disposed || dt <= 0f || sim.paused) return
        skillTrails.sample(dt, sim, toLocal, shots, ::emitSkillTrail, budget.trailSlots)
        // Continuous burn and burrow dust are decoration. The mark and damage stay active.
        if (budget.crowded) return
        val ambientDt = if (budget.busy) dt * .4f else dt
        for (e in sim.enemies) {
            if (blockedPriority >= 1) break
            if (e.burrowed && rng.nextFloat() < ambientDt * 5f) {
                val p = toLocal(e.x, e.z, 0f)
                alloc(ParticleKind.SHARD, solidMat(0xFFB45309L), unitBox)?.apply {
                    x = p.x + (rng.nextFloat() - 0.5f) * 0.03f; y = deckTopY + 0.006f; z = p.z + (rng.nextFloat() - 0.5f) * 0.03f
                    vx = (rng.nextFloat() - 0.5f) * 0.11f; vy = 0.15f + rng.nextFloat() * 0.11f; vz = (rng.nextFloat() - 0.5f) * 0.11f
                    gravity = -1.7f; drag = 0.98f; maxLife = 0.26f
                    sx = 0.008f; sy = 0.008f; sz = 0.008f; bounceY = deckTopY + 0.003f
                }
            } else if (e.burnTimer > 0f && rng.nextFloat() < ambientDt * 3.5f) {
                val p = toLocal(e.x, e.z, 0f)
                alloc(ParticleKind.FLAME, addMat(0xFFFF6B35L, 0.9f), unitSphere)?.apply {
                    x = p.x + (rng.nextFloat() - 0.5f) * 0.025f; y = deckTopY + 0.03f; z = p.z + (rng.nextFloat() - 0.5f) * 0.025f
                    vx = 0f; vy = 0.18f + rng.nextFloat() * 0.10f; vz = 0f
                    gravity = 0.05f; drag = 0.96f; maxLife = 0.25f
                    sx = 0.010f; sy = 0.018f; sz = 0.010f
                }
            }
        }
    }

    /** One front-facing flash plus a lower-priority travelling afterimage. Never spawn a new
     * entity or a material per frame. The elevation matches the grounded enemy rig, including flyers. */
    internal fun emitContacts(toLocal: (Float, Float, Float) -> Vector3) {
        if (!attached || disposed) return
        var facetBudget = if (budget.busy) 0 else 6
        contacts.drain(budget.busy, budget.contactSlots) { hit ->
            val art = hit.art
            val p = toLocal(hit.x, hit.z, 0f)
            val floor = p.y + hit.base
            val heavy = hit.critical || hit.rank >= 3
            val diameter = art.diameter * (if (hit.critical) 1.18f else 1f) *
                (1f + (hit.height - .0585f).coerceIn(0f,.112f) * 2.65f)
            val heading = when (art) {
                ContactArt.SPLIT, ContactArt.TREAD, ContactArt.SEEK, ContactArt.STELLA -> 0f
                ContactArt.SLICE -> if (hit.angle > 127f) 180f else 0f
                else -> hit.angle
            }
            alloc(ParticleKind.CONTACT, addTexMat(art.texture,0xFFFFFFFFL), unitPlane)?.apply {
                this.art = art
                x = p.x
                // A grazing flash at the centre of a solid monster is depth-occluded.
                // Place the main streak just above the camera-facing shoulder instead.
                y = floor + if (art.pitch <= -85f) .009f else hit.height * .61f
                z = p.z + if (art.pitch <= -85f) 0f else hit.height * .49f
                sx = diameter
                sy = if (art == ContactArt.SPLIT || art == ContactArt.SLICE) diameter*.58f else diameter
                rotZ = heading
                maxLife = art.life
            } ?: return@drain
            if (!budget.busy && (heavy || art != ContactArt.PULSE)) {
                alloc(ParticleKind.CONTACT_ECHO, skillMaterial(art.glyph), unitPlane)?.apply {
                    this.art = art
                    x = p.x; y = floor + .006f; z = p.z
                    sx = diameter * .92f; sy = diameter * .92f
                    rotZ = heading
                    maxLife = art.life * 1.29f
                }
                if (facetBudget > 0 && blockedPriority == 0) {
                    val count = minOf(facetBudget, if (heavy) 3 else 2)
                    emitFacets(hit, p, floor, diameter, count)
                    facetBudget -= count
                }
            }
        }
    }

    /** Low-priority pooled facets. Vortices draw these in, fields throw up crystals,
     * and heated fragments follow an arc without reaching the target's health bar. */
    private fun emitFacets(hit: SkillContacts.Hit, p: Vector3, floor: Float, diameter: Float, count: Int) {
        val art = hit.art
        val tint = when (art) {
            ContactArt.PULSE, ContactArt.SEEK -> 0xFF6BD5FFL
            ContactArt.SOLAR, ContactArt.SPLASH, ContactArt.STELLA -> 0xFFFF8738L
            ContactArt.LANCE, ContactArt.RIME -> 0xFF96EDFFL
            ContactArt.FORK, ContactArt.QUANTA -> 0xFFE796FFL
            ContactArt.SLICE, ContactArt.PULL -> 0xFF70FFE5L
            else -> 0xFFFFDD76L
        }
        val mesh = when (art) {
            ContactArt.TREAD, ContactArt.LANCE, ContactArt.RIME -> unitBox
            ContactArt.QUANTA, ContactArt.SPLASH -> unitSphere
            else -> unitCone
        }
        repeat(count) { index ->
            val pt = alloc(ParticleKind.CONTACT_FACET,addMat(tint),mesh) ?: return
            pt.art = art
            pt.x = p.x; pt.y = floor + hit.height*.22f; pt.z = p.z
            pt.maxLife = art.life * (1.12f + index*.119f)
            pt.rotY = hit.angle * PI.toFloat()/180f + index*2.39996f
            pt.sx = diameter * (.51f + index*.051f)
            pt.sy = hit.height * (.42f + index*.078f)
            pt.sz = diameter * .047f
        }
    }

    private fun drawFacet(pt: KinParticle, tr: TransformComponent, t: Float) {
        val art = pt.art
        val inward = art == ContactArt.PULL || art == ContactArt.QUANTA
        val height = sin(t * PI.toFloat())
        val angle = pt.rotY + (if (inward) -3.8f else art.spin*.006f) * t
        val radius = pt.sx * if (inward) 1f-.83f*t else .23f+t*(1.63f-.86f*t)
        val width = pt.sz * (1f - t*t)
        val length = when (art) {
            ContactArt.TREAD, ContactArt.QUANTA, ContactArt.SPLASH -> 1.24f
            ContactArt.LANCE, ContactArt.RIME -> 2.9f
            else -> 3.8f
        }
        tr.position = Vector3(pt.x + sin(angle)*radius,pt.y + pt.sy*height,pt.z + cos(angle)*radius)
        tr.eulerAngles = EulerAngles(if (inward) 85f else 31f+t*94f,angle*180f/PI.toFloat(),t*95f)
        tr.scaleVector = Vector3(width,width*length,width)
    }

    private fun drawContact(pt: KinParticle, tr: TransformComponent, t: Float) {
        val art = pt.art
        val echo = pt.kind == ParticleKind.CONTACT_ECHO
        val remaining = 1f - t
        val ease = 1f - remaining*remaining
        val arc = sin(t * PI.toFloat())
        if (echo) {
            val wrap = art == ContactArt.PULL || art == ContactArt.QUANTA
            val size = if (wrap) remaining * (.78f + .5f * arc) else (.43f + .72f * ease) * arc
            val lift = if (wrap) .034f * t else .009f * arc
            tr.position = Vector3(pt.x,pt.y+lift,pt.z)
            tr.eulerAngles = EulerAngles(-90f, pt.rotZ - art.spin * t, 0f)
            tr.scaleVector = Vector3(pt.sx * size, pt.sy * size, 1f)
            return
        }
        val release = if (t < .21f) .38f + .62f * t/.21f else (1f - (t-.21f)/.79f)
        val s = when (art) {
            ContactArt.PULL, ContactArt.SEEK -> (1f-ease)*.73f + .55f*arc
            ContactArt.FORK -> release * (.83f+.17f*cos(t*22f))
            ContactArt.LOCK, ContactArt.TREAD, ContactArt.SPLASH -> (.47f + ease*.84f) * (1f-t*t*t)
            ContactArt.QUANTA, ContactArt.STELLA -> release * (.89f+.18f*cos(t*14f))
            else -> release
        }
        val spin = pt.rotZ + art.spin * ease
        val slide = if (art == ContactArt.SLICE) .037f * (ease-.35f) else 0f
        tr.position = Vector3(pt.x+slide,pt.y+art.lift*ease,pt.z)
        tr.eulerAngles = if (art.pitch <= -77f) EulerAngles(art.pitch,spin,0f)
            else EulerAngles(art.pitch,0f,spin)
        val stretch = if (art == ContactArt.SPLIT) 1f + .72f * ease else 1f
        tr.scaleVector = Vector3(pt.sx * s * stretch, pt.sy * s, 1f)
    }

    private fun skillMaterial(glyph: SkillGlyph): UnlitMaterial =
        skillMaterials[glyph.ordinal] ?: addTexMat(glyph.texture, 0xFFFFFFFFL).also { skillMaterials[glyph.ordinal] = it }

    private fun emitSkillTrail(glyph: SkillGlyph, p: Vector3, heading: Float, phase: Float, scale: Float) {
        val particle = alloc(ParticleKind.SKILL_TRAIL, skillMaterial(glyph), unitPlane) ?: return
        particle.glyph = glyph
        particle.x = p.x; particle.y = p.y; particle.z = p.z
        particle.rotY = heading
        particle.rotZ = phase
        particle.maxLife = glyph.lifetime
        particle.sx = glyph.width * scale
        particle.sy = glyph.height * scale
    }

    private fun drawSkillTrail(pt: KinParticle, tr: TransformComponent, t: Float) {
        val art = pt.glyph
        val phase = pt.rotZ
        val facing = pt.rotY * PI.toFloat() / 180f
        val arch = sin(t * PI.toFloat())
        var dx = -sin(facing) * art.forward * t
        var dz = -cos(facing) * art.forward * t
        val wave = when (art) {
            SkillGlyph.VORTEX -> 5.0f
            SkillGlyph.ORB -> 6.4f
            SkillGlyph.ORBITAL -> 3.0f
            else -> 0f
        }
        if (wave > 0f) {
            val radius = if (art == SkillGlyph.VORTEX) .034f else .014f
            dx += (cos(phase + wave * t) * (1f - t * .6f) - cos(phase)) * radius
            dz += (sin(phase + wave * t) * (1f - t * .6f) - sin(phase)) * radius
        } else if (art == SkillGlyph.CRYO || art == SkillGlyph.BLADE || art == SkillGlyph.BARRAGE) {
            val side = sin(phase) * arch * .018f
            dx += cos(facing) * side
            dz -= sin(facing) * side
        }
        val size = when (art) {
            SkillGlyph.CRAWLER -> if (t < .56f) 1f else (1f - t) / .44f
            SkillGlyph.ARC -> (1f - t) * (.74f + .26f * cos(t * 18f))
            SkillGlyph.ORBITAL, SkillGlyph.FROST -> (.64f + .58f * arch) * (1f - t * t)
            else -> (.72f + .55f * arch) * (1f - t)
        }
        val height = if (art == SkillGlyph.CRYO) .012f * arch else 0f
        tr.position = Vector3(pt.x + dx, pt.y + art.lift * t + height, pt.z + dz)
        tr.eulerAngles = EulerAngles(art.pitch, pt.rotY + art.spin * t, 0f)
        tr.scaleVector = Vector3(pt.sx * size, pt.sy * size, 1f)
    }

    fun step(dt: Float) {
        if (!attached || disposed || dt <= 0f) return
        blockedPriority = 0
        // Entering combat straight from startup can bypass lobby prewarming.
        if (glyphCursor < damageGlyphs.size) warmDamageGlyph()
        if (dmgSpawnThrottle > 0f) dmgSpawnThrottle -= dt
        if (muzzleEmitTimer > 0f) {
            muzzleEmitTimer -= dt
            if (muzzleEmitTimer <= 0f) runCatching { muzzleEmitter?.second?.isEmitting = false }
        }
        for (slot in gpuBursts) {
            slot.reusableAfter = (slot.reusableAfter - dt).coerceAtLeast(0f)
            if (slot.stopTimer > 0f) {
                slot.stopTimer -= dt
                if (slot.stopTimer <= 0f) runCatching { slot.comp.isEmitting = false }
            }
        }

        // Step floating 3D damage popups
        for (i in 0 until dmgPool.size) {
            val dp = dmgPool[i]
            if (!dp.active) continue
            dp.age += dt
            if (dp.age >= dp.maxLife) {
                dp.active = false
                dp.entity.enabled = false
                continue
            }
            val t = (dp.age / dp.maxLife).coerceIn(0f, 1f)
            dp.x += dp.vx * dt
            dp.y += dp.vy * (1f - t * 0.55f) * dt
            val pop = when {
                t < 0.16f -> (0.45f + (t / 0.16f) * (if (dp.isCrit) 0.92f else 0.65f))
                t < 0.30f -> if (dp.isCrit) 1.37f - ((t - 0.16f) / 0.14f) * 0.37f else 1.10f - ((t - 0.16f) / 0.14f) * 0.10f
                t < 0.72f -> 1f
                else -> ((1f - t) / 0.28f).coerceAtLeast(0.02f)
            }
            val tr = dp.entity.t()
            tr.position = Vector3(dp.x, dp.y, dp.z)
            tr.eulerAngles = EulerAngles(-24f, 0f, 0f)
            tr.scaleVector = Vector3(dp.baseH * pop, dp.baseH * pop, 1f)
        }

        // Step pooled 3D kinematic particles
        for (i in 0 until pool.size) {
            val pt = pool[i]
            if (!pt.active) continue
            pt.age += dt
            if (pt.age >= pt.maxLife) {
                pt.active = false
                pt.entity.enabled = false
                continue
            }
            val t = (pt.age / pt.maxLife).coerceIn(0f, 1f)
            val tr = pt.entity.t()
            when (pt.kind) {
                ParticleKind.SKILL_TRAIL -> drawSkillTrail(pt, tr, t)
                ParticleKind.CONTACT, ParticleKind.CONTACT_ECHO -> drawContact(pt, tr, t)
                ParticleKind.CONTACT_FACET -> drawFacet(pt, tr, t)
                ParticleKind.ICE_SPIKE -> {
                    val grow = when {
                        t < 0.18f -> t / 0.18f
                        t < 0.68f -> 1f
                        else -> (1f - t) / 0.32f
                    }.coerceAtLeast(0.02f)
                    tr.position = Vector3(pt.x, pt.y + pt.sy * grow * 0.45f, pt.z)
                    tr.scaleVector = Vector3(pt.sx * (0.45f + 0.55f * grow), pt.sy * grow, pt.sz * (0.45f + 0.55f * grow))
                    tr.eulerAngles = EulerAngles(pt.rotX, pt.rotY, pt.rotZ)
                }

                ParticleKind.RING_PUFF -> {
                    val grow = 0.55f + t * 2.4f
                    val fade = (1f - t).coerceAtLeast(0.02f)
                    tr.position = Vector3(pt.x, pt.y, pt.z)
                    tr.eulerAngles = EulerAngles(-90f, t * 140f, 0f)
                    tr.scaleVector = Vector3(pt.sx * grow * (0.5f + 0.5f * fade), pt.sy * grow * (0.5f + 0.5f * fade), 1f)
                }

                ParticleKind.HIT_STAR -> {
                    val pop = if (t < 0.32f) 0.5f + (t / 0.32f) * 0.9f else 1.4f * (1f - (t - 0.32f) / 0.68f)
                    val s = pop.coerceAtLeast(0.02f)
                    pt.rotZ += pt.spinZ * dt
                    tr.position = Vector3(pt.x, pt.y, pt.z)
                    tr.eulerAngles = EulerAngles(-24f, 0f, pt.rotZ)
                    tr.scaleVector = Vector3(pt.sx * s, pt.sy * s, 1f)
                }

                ParticleKind.XP_ORB -> {
                    if (t < 0.30f) {
                        pt.vy += pt.gravity * dt
                        pt.x += pt.vx * dt; pt.y += pt.vy * dt; pt.z += pt.vz * dt
                    } else {
                        val pull = ((t - 0.30f) / 0.70f) * 14f
                        pt.x += (pt.targetX - pt.x) * min(1f, dt * pull)
                        pt.y += (pt.targetY - pt.y) * min(1f, dt * pull)
                        pt.z += (pt.targetZ - pt.z) * min(1f, dt * pull)
                    }
                    val sc = (1f - t * 0.45f) * (1f + sin(pt.age * 24f) * 0.20f)
                    tr.position = Vector3(pt.x, pt.y, pt.z)
                    tr.scaleVector = Vector3(pt.sx * sc, pt.sy * sc, pt.sz * sc)
                }

                ParticleKind.SPARK -> {
                    pt.vy += pt.gravity * dt
                    val d = pt.drag.pow(dt * 60f)
                    pt.vx *= d; pt.vy *= d; pt.vz *= d
                    pt.x += pt.vx * dt; pt.y += pt.vy * dt; pt.z += pt.vz * dt
                    val fade = (1f - t).coerceAtLeast(0.02f)
                    val yaw = -(atan2(pt.vx, -pt.vz) * 180f / PI.toFloat())
                    val horiz = sqrt(pt.vx * pt.vx + pt.vz * pt.vz).coerceAtLeast(0.001f)
                    val pitch = atan2(pt.vy, horiz) * 180f / PI.toFloat() - 90f
                    tr.position = Vector3(pt.x, pt.y, pt.z)
                    tr.eulerAngles = EulerAngles(pitch, yaw, 0f)
                    tr.scaleVector = Vector3(pt.sx * fade, pt.sy * (0.35f + 0.65f * fade), pt.sz * fade)
                }

                ParticleKind.FLAME -> {
                    pt.vy += pt.gravity * dt
                    val d = pt.drag.pow(dt * 60f)
                    pt.vx *= d; pt.vz *= d
                    pt.x += pt.vx * dt; pt.y += pt.vy * dt; pt.z += pt.vz * dt
                    pt.rotX += pt.spinX * dt; pt.rotY += pt.spinY * dt; pt.rotZ += pt.spinZ * dt
                    val sc = sin((1f - t) * PI.toFloat() * 0.5f).coerceAtLeast(0.02f)
                    tr.position = Vector3(pt.x, pt.y, pt.z)
                    tr.eulerAngles = EulerAngles(pt.rotX, pt.rotY, pt.rotZ)
                    tr.scaleVector = Vector3(pt.sx * sc, pt.sy * (sc * (1f + t * 0.35f)), pt.sz * sc)
                }

                ParticleKind.SHARD, ParticleKind.SHELL -> {
                    pt.vy += pt.gravity * dt
                    pt.x += pt.vx * dt; pt.y += pt.vy * dt; pt.z += pt.vz * dt
                    if (pt.y < pt.bounceY) {
                        pt.y = pt.bounceY
                        pt.vy = abs(pt.vy) * if (pt.kind == ParticleKind.SHELL) 0.42f else 0.35f
                        pt.vx *= 0.68f; pt.vz *= 0.68f
                    }
                    pt.rotX += pt.spinX * dt; pt.rotY += pt.spinY * dt; pt.rotZ += pt.spinZ * dt
                    val fade = if (t < 0.65f) 1f else ((1f - t) / 0.35f).coerceAtLeast(0.02f)
                    tr.position = Vector3(pt.x, pt.y, pt.z)
                    tr.eulerAngles = EulerAngles(pt.rotX, pt.rotY, pt.rotZ)
                    tr.scaleVector = Vector3(pt.sx * fade, pt.sy * fade, pt.sz * fade)
                }
            }
        }
    }

    fun clearActive() {
        blockedPriority = 0
        budget.reset()
        skillTrails.clear()
        contacts.clear()
        for (pt in pool) {
            if (pt.active) { pt.active = false; pt.entity.enabled = false }
        }
        for (i in 0 until prevTransientUsed) {
            if (i < transientPool.size) transientPool[i].entity.enabled = false
        }
        prevTransientUsed = 0; transientCursor = 0; lastTransientUsed = 0
        for (dp in dmgPool) {
            if (dp.active) { dp.active = false; dp.entity.enabled = false }
        }
        muzzleEmitTimer = 0f
        runCatching { muzzleEmitter?.second?.isEmitting = false }
        for (slot in gpuBursts) {
            slot.stopTimer = 0f
            // Keep the native emitter simulating invisibly so local particles expire before reuse.
            slot.entity.t().scaleVector = Vector3(0f, 0f, 0f)
            runCatching { slot.comp.isEmitting = false }
        }
    }

    private fun alloc(kind: ParticleKind, mat: UnlitMaterial, mesh: MeshResource?): KinParticle? {
        if (pool.isEmpty() || mesh == null) return null
        val priority = when (kind) {
            ParticleKind.CONTACT -> 3
            ParticleKind.HIT_STAR, ParticleKind.XP_ORB, ParticleKind.RING_PUFF, ParticleKind.SKILL_TRAIL -> 2
            else -> 1
        }
        // Until step() advances age or clearActive() frees slots, repeated failed
        // requests at this priority or below cannot find a new candidate.
        if (priority <= blockedPriority) return null
        var candidate = -1
        var bestAge = .60f
        for (offset in pool.indices) {
            val index = (poolCursor + offset) % pool.size
            val existing = pool[index]
            if (!existing.active) {
                candidate = index
                break
            }
            val age = existing.age / existing.maxLife
            if (existing.priority <= priority && age > bestAge) {
                bestAge = age
                candidate = index
            }
        }
        if (candidate < 0) {
            blockedPriority = priority
            return null
        }
        val pt = pool[candidate]
        poolCursor = (candidate + 1) % pool.size
        pt.priority = priority
        pt.active = true
        pt.kind = kind
        pt.age = 0f
        pt.vx = 0f; pt.vy = 0f; pt.vz = 0f
        pt.gravity = 0f; pt.drag = 1f
        pt.rotX = 0f; pt.rotY = 0f; pt.rotZ = 0f
        pt.spinX = 0f; pt.spinY = 0f; pt.spinZ = 0f
        if (pt.lastMesh !== mesh || pt.lastMat !== mat) {
            pt.entity.components.set(ModelComponent(mesh = mesh, material = mat))
            pt.lastMesh = mesh
            pt.lastMat = mat
        }
        if (!pt.entity.selfEnabled) pt.entity.enabled = true
        return pt
    }

    private fun quantAlpha(a: Float): Int = (round(a.coerceIn(0.05f, 1f) * 8f).toInt()).coerceIn(1, 8)

    private inline fun SparseArray<UnlitMaterial>.cached(key: Int, create: () -> UnlitMaterial): UnlitMaterial =
        get(key) ?: create().also { put(key, it) }

    fun addMat(argb: Long, alpha: Float = 1f): UnlitMaterial {
        val qa = quantAlpha(alpha)
        val key = ((argb.toInt() and 0xFFFFFF) shl 4) or qa
        return addMats.cached(key) {
            UnlitMaterial.create(BlendingMode.ADD).apply {
                setBaseColor(hexColor(argb, qa / 8f))
                setDepthWrite(false)
                toGlobal()
            }
        }
    }

    fun addTexMat(assetPath: String, argb: Long, alpha: Float = 1f): UnlitMaterial {
        val qa = quantAlpha(alpha)
        val key = ((argb.toInt() and 0xFFFFFF) shl 4) or qa
        return addTexMats.getOrPut(assetPath) { SparseArray() }.cached(key) {
            val tex = loadTex(assetPath)
            UnlitMaterial.create(BlendingMode.ADD).apply {
                setBaseColor(hexColor(argb, qa / 8f))
                if (tex != null) setBaseColorTexture(tex)
                setDepthWrite(false)
                toGlobal()
            }
        }
    }

    private fun transTexMat(assetPath: String, argb: Long, alpha: Float = 1f): UnlitMaterial {
        val qa = quantAlpha(alpha)
        val key = ((argb.toInt() and 0xFFFFFF) shl 4) or qa
        return transTexMats.getOrPut(assetPath) { SparseArray() }.cached(key) {
            val tex = loadTex(assetPath)
            UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(hexColor(argb, qa / 8f))
                if (tex != null) setBaseColorTexture(tex)
                setDepthWrite(false)
                toGlobal()
            }
        }
    }

    private fun solidMat(argb: Long): UnlitMaterial = solidMats.cached(argb.toInt() and 0xFFFFFF) {
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(hexColor(argb, 1f))
            toGlobal()
        }
    }

    private fun hexColor(argb: Long, alphaOverride: Float? = null): Color4 {
        val a = alphaOverride ?: (((argb ushr 24) and 0xFF) / 255f)
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        return Color4(r, g, b, a)
    }

    private fun Entity.t(): TransformComponent =
        components[TransformComponent::class.java] ?: error("Missing TransformComponent on ${getName()}")

    fun dispose() {
        if (disposed) return
        disposed = true
        pool.clear()
        transientPool.clear()
        dmgPool.clear()
        portalEmitters.clear()
        muzzleEmitter = null
        gpuBursts.clear()
        damageGlyphs.filterNotNull().forEach { glyph ->
            runCatching { glyph.material.close() }
            runCatching { glyph.texture.close() }
        }
        damageGlyphs.fill(null)
        val uniqueMeshes = setOfNotNull(unitBox, unitSphere, unitCylinder, unitCone, unitCapsule, unitTorus, unitPlane)
        uniqueMeshes.forEach { runCatching { it.close() } }
        val uniqueTex = vfxTextures.values.toMutableSet().apply { glowTex?.let { add(it) } }
        uniqueTex.forEach { runCatching { it.close() } }
        vfxTextures.clear()
        fun closeMaterials(table: SparseArray<UnlitMaterial>) {
            for (i in 0 until table.size()) runCatching { table.valueAt(i).close() }
            table.clear()
        }
        closeMaterials(addMats)
        closeMaterials(solidMats)
        addTexMats.values.forEach(::closeMaterials)
        transTexMats.values.forEach(::closeMaterials)
        addTexMats.clear()
        transTexMats.clear()
        skillMaterials.fill(null)
        unitBox = null; unitSphere = null; unitCylinder = null; unitCone = null
        unitCapsule = null; unitTorus = null; unitPlane = null; glowTex = null
    }
}
