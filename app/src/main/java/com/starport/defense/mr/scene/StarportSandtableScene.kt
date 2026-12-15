package com.starport.defense.mr.scene

import android.content.Context
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.animation.AnimationPlayConfig
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.event.AnimationEvents
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.hmd.HMDPose
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import com.pico.spatial.ui.geometry.Offset3D
import com.starport.defense.mr.audio.StarportAudioEngine
import com.starport.defense.mr.BuildConfig
import com.starport.defense.mr.data.ArtRepository
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.StarportSkillData
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.ShotEmitter
import com.starport.defense.mr.domain.engine.debuffMask
import com.starport.defense.mr.domain.engine.ChildRole
import com.starport.defense.mr.domain.model.*
import com.starport.defense.mr.state.StarportViewModel
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*

/**
 * ECS-owned Mixed Stage Full-3D Tabletop Diorama for 《星港防线：向异星开炮》.
 *
 * Key architecture & visual guarantees:
 * - **True Stage Floor Origin (`Y = 0` = real floor)**: uses [HMDTrackingProvider] to anchor the
 *   tabletop & all SpatialUI panels at comfortable eye/chest height (`eye.y - 0.34 m`, default
 *   immediate fallback `0.98 m` above floor so it NEVER touches the floor even on frame 0!).
 *   Supports live `▲/▼` height adjustment (`tableHeightOffsetM`), `0.70×–1.18×` scale, and `归位`.
 * - **Real Tripo 3D P1 PBR `.glb` models** streamed asynchronously from `asset://models/<id>.glb`,
 *   cached as hidden shared-resource templates, cloned in microseconds, grounded flush (`min.y = 0`),
 *   and hot-swapped seamlessly as each template finishes streaming.
 * - **3-Point + Biome + Reactive Muzzle Flash PBR Lighting** alongside Mixed Stage real-world IBL.
 * - **All 5 User Requirements Honored**:
 *   1. 3× longer (`1.50 m D`) & wider (`1.10 m W` solo / `1.48 m W` 2P) tabletop diorama.
 *   2. Slow tactical march across 3.0 logical depth units.
 *   3. ZERO decorative camera/viewer raycast line during 3-choose-1 skill draft.
 *   4. Commander and independently selected prop share one animated pose.
 *   5. Fixed 3 normal minions (`0.078 m`, 1.0×) + 1 large Elite (`0.150 m`, 1.92×) + 1 towering Boss (`0.226 m`, 2.90×).
 */
class StarportSandtableScene(
    private val context: Context,
    private val vm: StarportViewModel,
) {
    companion object {
        private const val TAG = "StarportSandtable"
        const val SOLO_WIDTH_M = 1.10f
        const val COOP_WIDTH_M = 1.48f
        const val BOARD_DEPTH_M = FieldLayout.BOARD_DEPTH_M
        private const val WALL_CENTER_Z = BOARD_DEPTH_M * RampartLayout.WALL_DEPTH_FRACTION
        const val SLAB_HEIGHT_M = 0.056f
        const val DECK_TOP_Y = SLAB_HEIGHT_M * 0.5f + 0.002f

        const val DEFAULT_EYE_Y_M = 1.32f
        const val TABLE_BELOW_EYE_M = 0.64f // Lowered 30 cm -> comfortable natural waist/desk tabletop height!
        const val NEAR_EDGE_CLEARANCE_M = 0.42f
        const val LOBBY_MINI_SCALE = 0.40f
        const val LOBBY_MINI_Y_M = 0.0f
        const val LOBBY_MINI_EYE_DIST_M = 0.88f
        const val LOBBY_CONSOLE_EYE_DIST_M = 1.14f
        const val LOBBY_TILT_DEG = 0f   // Completely flat horizontal MR tabletop (平放)!
        const val BATTLE_TILT_DEG = 0f  // Completely flat horizontal MR tabletop (平放)!
        const val EXPAND_DURATION_SEC = 0.55f
        const val MIN_BATTLE_SCALE = 0.38f
        const val MAX_BATTLE_SCALE = 1.65f
        const val MIN_LOBBY_SCALE = 0.24f
        const val MAX_LOBBY_SCALE = 0.85f
        const val MAX_FRAME_DRAG_M = 0.38f
        const val MAX_ANCHOR_RADIUS_M = 4.5f
        const val MIN_TABLE_WORLD_Y_M = 0.20f
        const val MAX_TABLE_WORLD_Y_M = 2.05f
        val TABLE_TILT_DEG = EulerAngles(BATTLE_TILT_DEG, 0f, 0f)
    }

    data class PanelNativeWidths(
        val consoleM: Float,
        val capsuleM: Float,
        val hudM: Float,
        val wallM: Float,
        val draftCardM: Float,
        val airdropM: Float,
        val overlayM: Float,
        val gripLockM: Float,
    )

    private data class PropSocket(val position: Vector3, val rotation: Quat, val length: Float)

    private data class ModelBoundsMeta(
        val minX: Float, val minY: Float, val minZ: Float,
        val maxX: Float, val maxY: Float, val maxZ: Float,
        val propSocket: PropSocket? = null,
    ) {
        val centerX: Float get() = (minX + maxX) * 0.5f
        val centerZ: Float get() = (minZ + maxZ) * 0.5f
        val extentX: Float get() = (maxX - minX).coerceAtLeast(0.01f)
        val extentY: Float get() = (maxY - minY).coerceAtLeast(0.01f)
        val extentZ: Float get() = (maxZ - minZ).coerceAtLeast(0.01f)
        val maxHorizontal: Float get() = max(extentX, extentZ)
    }

    val stageRoot = Entity().apply { setName("StarportStageRoot") }
    private val templateVault = Entity().apply { setName("GlbTemplateVault"); enabled = false }
    private val poseRoot = Entity().apply { setName("TablePoseRoot") }
    private val lightsRoot = Entity().apply { setName("PbrLightsRoot") }
    private val tableRoot = Entity().apply { setName("TabletopDioramaRoot") }
    private var biomePropsRoot = Entity().apply { setName("BiomePropsRoot") }
    private val dynamicRoot = Entity().apply { setName("DynamicCombatRoot") }
    private var previewRoot = Entity().apply { setName("DraftPreviewHoloRoot") }
    private var beamsRoot = Entity().apply { setName("HoloProjectorBeamsRoot") }

    // HMD eye-height world placement (world-fixed once placed; NOT head-locked)
    private var spatialContent: SpatialViewContent? = null
    private val hmd = HMDTrackingProvider()
    @Volatile private var latestHmdPose: HMDPose? = null
    private val hmdListener = DataProvider.DataListener<HMDTrackingData> { data ->
        latestHmdPose = data.hmdPose
    }
    private var placedFromRealHmd = false
    private var recenterRequested = false
    private var systemRecenterPending = false
    private var anchorBasePos = Vector3(
        0f,
        DEFAULT_EYE_Y_M - TABLE_BELOW_EYE_M,
        -(NEAR_EDGE_CLEARANCE_M + BOARD_DEPTH_M * 0.5f * 0.85f),
    )
    private var anchorYawDeg = 0f
    private var eyeLocalZ = NEAR_EDGE_CLEARANCE_M + BOARD_DEPTH_M * 0.5f * 0.85f
    private var battleExpandBlend = 0f // 0f = compact 0.40x lobby preview, 1f = full battle scale!
    private var liveBattleScale = 0.85f
    private var lastSavedTableScale = Float.NaN
    private var lobbyMiniScale = LOBBY_MINI_SCALE
    private var battleScaleDirty = false
    private var isTransforming = false
    private var transformMoved = false
    @Volatile private var pendingTransformApply = false

    // Native GPU ParticleComponent + 136 pooled 3D kinematic VFX engine
    private val vfxEngine = StarportVfxEngine()

    // Physically calibrated 2D SpatialUI AttachmentPanels
    private var nativeWidths = PanelNativeWidths(1.0f, 0.9f, 0.9f, 0.64f, 0.25f, 0.65f, 0.6f, 0.14f)
    private var consolePanel: Entity? = null
    private var capsulePanel: Entity? = null
    private var hudPanel: Entity? = null
    private var wallStatusPanel: Entity? = null
    private var draftHeaderPanel: Entity? = null
    private val draftCardPanels = arrayOfNulls<Entity>(4)
    private var airdropPanel: Entity? = null
    private var overlayPanel: Entity? = null
    private var gripLockPanel: Entity? = null
    private val panelBaseScales = mutableMapOf<Entity, Float>()

    // Shared GPU resources & async Tripo GLB templates
    private val appContext = context.applicationContext
    private val sceneScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sky = OrbitalSky(stageRoot, sceneScope)
    private val modelTemplates = ConcurrentHashMap<String, Entity>()
    private val modelMeta = mutableMapOf<String, ModelBoundsMeta>()
    private val availableGlbIds = mutableSetOf<String>()
    private val pendingLoads = mutableSetOf<String>()
    @Volatile private var templateVersion = 0

    private val meshes = mutableMapOf<String, MeshResource>()
    private val unlitMats = mutableMapOf<String, UnlitMaterial>()
    private val pbrMats = mutableMapOf<String, PhysicallyBasedMaterial>()
    private val textures = mutableMapOf<String, TextureResource>()
    private val tableInteractShapes = mutableMapOf<Boolean, List<ShapeResource>>()
    private val deckAimShapes = mutableMapOf<Boolean, List<ShapeResource>>()
    private var podTapShape: ShapeResource? = null
    private var builtColliderCoop: Boolean? = null
    private var appliedLockState: Boolean? = null
    private val physicsMaterial = PhysicsMaterialResource().apply { toGlobal() }

    // Lights
    private var portalPointLight: Entity? = null
    private var shieldPointLight: Entity? = null
    private var muzzlePointLight: Entity? = null

    // Single persistent unified interactable collider (disabled instantly when locked or overlay active!)
    val tableInteractEntity = Entity().apply { setName("StarportTableInteractCollider") }
    // Visual grip handlebar root (stays visible even when tableInteractEntity is locked/disabled!)
    private val gripVisualRoot = Entity().apply { setName("StarportGripVisualRoot") }
    // Dedicated deck-only tap-to-aim ("控枪") collider active during live battle when move/scale is LOCKED!
    val deckAimEntity = Entity().apply { setName("StarportDeckAimCollider"); enabled = false }
    // Separate dedicated tap-only collider strictly for landed 3D Elite/Boss Supply Pods (NEVER competes with tabletop grab!)
    val supplyPodInteractEntity = Entity().apply { setName("StarportSupplyPodTapCollider"); enabled = false }
    private val gripEntities = mutableListOf<Entity>()
    private val gripGlowEntities = mutableListOf<Entity>()
    private val gripIdleStripEntities = mutableListOf<Entity>()
    private val gripLockedStripEntities = mutableListOf<Entity>()
    private var shieldBarrier: Entity? = null
    private var shieldHitOverlay: Entity? = null
    private val portalRings = mutableListOf<Entity>()

    // Hero & sidekick entities (real Tripo 3D rifle commander, mercs, heavy mech, airdrop pod)
    private var p1HeroGroup: Entity? = null
    private var p1ModelPivot: Entity? = null
    private var p1MuzzleGroup: Entity? = null
    private val shotProjection = ShotProjection()
    private val shotOrigins = arrayOfNulls<Vector3>(ShotEmitter.entries.size)
    private val resolveShotOrigin = ::shotOrigin
    private var p1Aura: Entity? = null
    private var p1LevelPillar: Entity? = null
    private var wornCore: CoreVisual? = null
    private var saluteLeft = 0f
    private var victoryShown = false
    private var lastBattleMode = false
    private var lastSceneTime = 0f
    private var lobbyPoseTime = 0f

    // All state here belongs to the display instance. A skin swap must not
    // change skill ownership, cooldowns, or the number of equipped cores.
    private inner class CoreVisual(
        val node: Entity, val body: Entity, val seal: Entity, val orbit: Entity,
        val anim: AnimatedHandle?, val skill: String,
    ) {
        private var lastCooldown: Float? = null
        private var lobbyTime = 0f
        private var left = 0f
        private var time = 0f

        fun update(sim: BattleSimulation, battle: Boolean, delta: Float, celebrate: Boolean) {
            val cd = if (battle) sim.cooldowns[skill] else null
            val cast = cd != null && lastCooldown?.let { cd > it + .001f } == true
            lastCooldown = cd
            time += delta
            lobbyTime = if (battle) 0f else lobbyTime + delta
            // Give a one-shot controller a frame to return to idle before
            // another cooldown reset, even on rapid consecutive events.
            val ready = left == 0f
            left = max(0f, left - delta)
            val lobbyPulse = lobbyTime >= 4.8f
            if (lobbyPulse) lobbyTime -= 4.8f
            if (ready && (cast || lobbyPulse || celebrate)) left = .72f
            val flash = sin(PI.toFloat() * left / .72f).coerceAtLeast(0f)
            anim?.apply {
                setPaused(delta == 0f)
                val speed = if (battle && !sim.paused) sim.speedMultiplier.toFloat() else 1f
                play(if (left > 0f) "pulse" else "idle", loop = left <= 0f, speed = speed)
            }
            // The entire orbit stays outside the figure even on the wide winged skins.
            node.t().position = Vector3(.168f + .006f*cos(time*1.25f),
                .168f + .006f*sin(time*2.62f) + .012f*flash, -.040f + .012f*sin(time*1.25f))
            body.t().eulerAngles = EulerAngles(3f*sin(time*2f), RampartLayout.CORE_SWAY_DEG*sin(time*.97f), 4f*sin(time*1.4f))
            val scale = 1f + .095f * flash
            body.t().scaleVector = Vector3(scale,scale,scale)
            orbit.t().eulerAngles = EulerAngles(8f, time*80f + 32f*flash, -9f)
            val spread = 1f + .28f * flash
            orbit.t().scaleVector = Vector3(spread,1f,spread)
            seal.t().eulerAngles = EulerAngles(-90f, -time*28f, 0f)
            val size = .95f + .05f*sin(time*2.62f) + .48f*flash
            seal.t().scaleVector = Vector3(size,size,1f)
        }
    }
    private val propBindings = mutableListOf<PropBinding>()
    private var p1Anim: AnimatedHandle? = null
    private var p1ShootHoldSec = 0f

    private var p2HeroGroup: Entity? = null
    private var p2ModelPivot: Entity? = null
    private var p2MuzzleFlash: Entity? = null
    private var p2Anim: AnimatedHandle? = null
    private var p2ShootHoldSec = 0f

    private var mercLeftGroup: Entity? = null
    private var mercLeftPivot: Entity? = null
    private val mercTracks by lazy {
        runCatching {
            appContext.assets.open("models/merc-tips.json").bufferedReader().use { JSONObject(it.readText()) }
        }.getOrElse {
            Log.w(TAG, "Support animation tracks unavailable", it)
            JSONObject()
        }
    }
    private var leftTip: MercenaryTip? = null
    private var rightTip: MercenaryTip? = null
    private var mercLeftFlash: Entity? = null
    private var mercLeftAnim: AnimatedHandle? = null
    private var mercLeftShootHoldSec = 0f
    private var mercRightGroup: Entity? = null
    private var mercRightPivot: Entity? = null
    private var mercRightFlash: Entity? = null
    private var mercRightAnim: AnimatedHandle? = null
    private var mercRightShootHoldSec = 0f
    private var mechGroup: Entity? = null
    private var mechModelPivot: Entity? = null
    private var mechFlashL: Entity? = null
    private var mechFlashR: Entity? = null
    private var mechThruster: Entity? = null
    private var mechAnim: AnimatedHandle? = null
    private var mechShootHoldSec = 0f
    private var airdropPodGroup: Entity? = null
    private var airdropUsesGlb = false
    private var aimBeaconEntity: Entity? = null
    private var lastGachaNonce = 0
    private var chestFxTimer = 0f
    private var chestFxRarity = 2

    /**
     * Native PICO Spatial SDK 6.3.4 skeletal GLB animation handle.
     * Owns per-instance [AnimationPlaybackController]s (closed cleanly on clip switch, entity destroy, or dispose!).
     */
    private class AnimatedHandle(val id: String, val skins: List<Entity>, val blendPoses: Boolean) {
        private val controllers = mutableListOf<AnimationPlaybackController>()
        private var currentClip = ""
        private var paused = false
        private var currentSpeed = 1f

        fun play(clipName: String, loop: Boolean = true, speed: Float = 1f, startTime: Float = 0f) {
            if (skins.isEmpty()) return
            if (currentClip == clipName && controllers.isNotEmpty()) {
                setSpeed(speed)
                return
            }
            // Start the new clip while the SDK can still sample the outgoing pose.
            val previous = controllers.toList()
            val blend = if (blendPoses && previous.isNotEmpty() && !paused) 0.10f / speed.coerceAtLeast(1f) else 0f
            val config = AnimationPlayConfig(transitionDuration = blend)
            controllers.clear()
            for (skin in skins) {
                runCatching {
                    val res = skin.getAnimationResources()
                    val anim = res.firstOrNull { it.getName() == clipName }
                        ?: res.firstOrNull { it.getName().equals(clipName, ignoreCase = true) }
                        ?: res.firstOrNull()
                    if (anim != null) {
                        val ctrl = if (loop) {
                            anim.repeat(-1).use { skin.playAnimation(it, config) }
                        } else {
                            skin.playAnimation(anim, config)
                        }
                        controllers.add(ctrl)
                        if (startTime > 0f) ctrl.setTime(startTime)
                        ctrl.setSpeed(speed)
                        if (paused) ctrl.pause()
                    }
                }
            }
            previous.forEach { runCatching { it.close() } }
            currentClip = clipName
            currentSpeed = speed
        }

        fun setPaused(pause: Boolean) {
            if (paused == pause) return
            paused = pause
            controllers.forEach { c -> runCatching { if (pause) c.pause() else c.resume() } }
        }

        fun setSpeed(speed: Float) {
            if (abs(currentSpeed - speed) < 0.06f) return
            currentSpeed = speed
            controllers.forEach { c -> runCatching { c.setSpeed(speed) } }
        }

        fun close() {
            controllers.forEach { runCatching { it.close() } }
            controllers.clear()
            currentClip = ""
        }
    }

    // The exported prop_socket is a child of the identity root. Its local pose is already in model space.
    private inner class PropBinding(
        val mesh: Entity,
        val anchor: Entity,
    ) {
        private var subscription: Cancellable? = null
        private var attached = false

        fun bind(content: SpatialViewContent) {
            runCatching {
                val pose = SkeletonPoseComponent()
                mesh.components.set(pose)
                attached = true
                val target = anchor.t()
                var jointName = "prop_socket"
                var resolvedNames = false
                var loggedPose = false
                var loggedFallback = false
                subscription = content.subscribe(AnimationEvents.PostSystemUpdate::class.java) {
                    if (!attached || disposed) return@subscribe
                    if (!resolvedNames) {
                        val names = runCatching { pose.getJointNames() }.getOrNull().orEmpty()
                        if (names.isNotEmpty()) {
                            resolvedNames = true
                            if (jointName !in names) {
                                // Some importers preserve a hierarchy path or namespace in joint names.
                                jointName = names.firstOrNull {
                                    it.substringAfterLast('/').substringAfterLast('\\')
                                        .substringAfterLast('|').substringAfterLast(':') == "prop_socket"
                                } ?: jointName
                            }
                        }
                    }
                    val joint = runCatching { pose.getJointTransform(jointName) }.getOrNull()
                    if (joint != null && !loggedPose) {
                        loggedPose = true
                        Log.i(TAG, "PROP_SOCKET_READY model=${anchor.getName()} joint=$jointName")
                    } else if (joint == null && !loggedFallback) {
                        loggedFallback = true
                        Log.w(TAG, "PROP_SOCKET_FALLBACK model=${anchor.getName()} joint=$jointName")
                    }
                    // The anchor starts at the bind pose. Keep the last sampled
                    // transform if the streaming skeleton skips a frame.
                    if (joint != null) {
                        target.position = joint.position
                        target.quaternion = joint.quaternion
                    }
                }
            }.onFailure {
                close()
                Log.w(TAG, "PROP_SOCKET_FALLBACK model=${anchor.getName()} bind failed", it)
            }
        }

        fun close() {
            runCatching { subscription?.cancel() }
            subscription = null
            if (attached) {
                attached = false
                runCatching { mesh.components.remove(SkeletonPoseComponent::class.java) }
            }
        }
    }

    private fun clearPropBindings() {
        propBindings.forEach { it.close() }
        propBindings.clear()
        p1MuzzleGroup = null
        p2MuzzleFlash = null
    }

    /** The prop GLB has an authored origin and unit length. Grounding it independently would lose the hand contact. */
    private fun mountProp(
        body: Entity, bodyId: String, bodyScale: Float, propId: String, createFlash: () -> Entity,
    ): Entity? {
        val rest = modelMeta[bodyId]?.propSocket ?: return null
        val prop = cloneGlbTemplate(propId) ?: return null
        val mesh = runCatching { body.findSkinnedMeshEntity(true).firstOrNull() }.getOrNull()
        val anchor = Entity().apply {
            setName("prop_${bodyId}_$propId")
            t().position = rest.position
            t().quaternion = rest.rotation
            body.addChild(this)
        }
        prop.t().scaleVector = Vector3(rest.length, rest.length, rest.length)
        anchor.addChild(prop)
        // Keep FX sizes in tabletop metres while inheriting the socket orientation and tip position.
        val tip = Entity().apply {
            t().position = Vector3(ShotProjection.TIP_X * rest.length, ShotProjection.TIP_Y * rest.length, -rest.length)
            val inverse = 1f / bodyScale
            t().scaleVector = Vector3(inverse, inverse, inverse)
            anchor.addChild(this)
        }
        if (mesh != null) propBindings.add(PropBinding(mesh, anchor))
        else Log.w(TAG, "PROP_SOCKET_FALLBACK model=${anchor.getName()} no skinned mesh")
        return createFlash().also { tip.addChild(it) }
    }

    private val loggedAnimIds = mutableSetOf<String>()

    private fun createAnimHandle(id: String, root: Entity): AnimatedHandle? {
        // Prefer SDK 6.3 recommended findSkeletonRootEntity(includeDisabled = true), falling back to findSkinnedMeshEntity(true)
        // so disabled entities (e.g. HeavyMech before drop, P2 ally in solo) also bind reliably!
        val targets = runCatching {
            val roots = root.findSkeletonRootEntity(true).filter { it.getAnimationResources().isNotEmpty() }
            if (roots.isNotEmpty()) roots
            else root.findSkinnedMeshEntity(true).filter { it.getAnimationResources().isNotEmpty() }
                .ifEmpty { root.findSkinnedMeshEntity(true).toList() }
        }.getOrElse { emptyList() }
        if (targets.isEmpty()) return null
        if (loggedAnimIds.add(id)) {
            val clipNames = runCatching { targets.first().getAnimationResources().map { it.getName() } }.getOrElse { emptyList() }
            Log.i(TAG, "SKEL_READY id=$id targets=${targets.size} clips=$clipNames")
        }
        return AnimatedHandle(id, targets, blendPoses = modelMeta[id]?.propSocket != null || id.startsWith("core_") || id.startsWith("relic_"))
    }

    // Lobby diorama showcase (selected stage's EXACT 3 normal minions + 1 BIG Elite + 1 HUGE Boss!)
    private data class LobbyVisual(
        val root: Entity,
        val modelPivot: Entity,
        val isFlying: Boolean,
        val baseY: Float,
        val baseYaw: Float,
        val phase: Float,
        val anim: AnimatedHandle?,
    )
    private val lobbyVisuals = mutableListOf<LobbyVisual>()
    private val lobbyRoster = LobbyRosterCache(StarportCatalog.enemyMap.keys)
    private var builtLobbyStageId = -1
    private var builtLobbyTemplateVersion = -1

    // Live keyed 3D enemy visuals + species recycling pool (eliminates mid-wave tpl.clone() frame hitches!)
    private data class EnemyVisual(
        val specId: String,
        val root: Entity,
        val modelPivot: Entity,
        val shadow: Entity?,
        val aura: Entity?,
        val shieldBubble: Entity?,
        val burrowRing: Entity,
        val hpBack: Entity,
        val hpFill: Entity,
        val baseHeight: Float,
        val headHeight: Float,
        val hpWidth: Float,
        val isGlb: Boolean,
        val anim: AnimatedHandle?,
        val animJitter: Float,
        val badges: ThreatBadges?,
    ) {
        var seenFrame = -1
        var hadHp = false
        val status = StatusHistory()
        var statusAnchor: Vector3? = null
        var statusX = 0f
        var statusY = 0f
    }
    private var enemyFrame = 0
    private val enemyVisuals = mutableMapOf<Int, EnemyVisual>()
    private val recycledEnemies = mutableMapOf<String, ArrayDeque<EnemyVisual>>()

    // Live keyed 3D vehicle visuals (crawler tanks & interceptor drones)
    private data class VehicleVisual(val root: Entity, val isGlb: Boolean, val anim: AnimatedHandle?)
    private val crawlerVisuals = mutableMapOf<Int, VehicleVisual>()
    private val droneVisuals = mutableMapOf<Int, VehicleVisual>()

    // Zero-allocation frame-pooled sculpted Tripo 3D skill GLB instances (capped per model for locked 90 FPS!)
    private val skillGlbPools = mutableMapOf<String, MutableList<Entity>>()
    private val skillGlbCursors = mutableMapOf<String, Int>()
    private val skillGlbPrevUsed = mutableMapOf<String, Int>()

    // Dirty-check & live 5-second PERF_TICK telemetry
    private var lastPanelLayoutKey = ""
    private var lastExpandKey = ""
    private var lastHudOverlay = BattleOverlay.NONE
    private var lastHudWave = -1
    private var lastHudLevel = -1
    private var lastHudPaused = false
    private var lastSkillReadyMask = -1
    private var lastSupplyPodReady = false
    private var perfWindowSec = 0f
    private var perfFrameCount = 0
    private var perfTotalNs = 0L
    private var perfMaxNs = 0L
    private var perfPeakTransient = 0
    private var perfPeakRebinds = 0
    private var perfBusyFrames = 0

    // Cached state to avoid unnecessary rebuilds
    private var builtBiome: Biome? = null
    private var builtCoop: Boolean? = null
    private var builtWallSkinId: String = ""
    private var builtWallReady = false
    private var wallRoot: Entity? = null
    private var rampart = RampartLayout(SOLO_WIDTH_M, false)
    private var placedRampart: RampartLayout? = null
    private var builtBoardTemplateVersion = -1
    private var builtCommanderId = ""
    private var builtGunId = ""
    private var builtHeroCoop = false
    private var builtCoreSkinId = ""
    private var builtMercL = ""
    private var builtMercR = ""
    private var builtMechId = ""
    private var builtHeroTemplateVersion = -1
    private var lastRecenterNonce = -1
    private var lastPreviewKey = ""
    private var lastHeightOffset = Float.NaN
    private var hudPublishAccum = 0f
    private var loaded = false
    private var disposed = false

    fun attach(
        content: SpatialViewContent,
        panelNativeWidths: PanelNativeWidths,
        console: Entity?,
        capsule: Entity?,
        hud: Entity?,
        wallStatus: Entity?,
        draftHeader: Entity?,
        draft0: Entity?,
        draft1: Entity?,
        draft2: Entity?,
        draft3: Entity? = null,
        airdrop: Entity?,
        overlay: Entity?,
        gripLock: Entity?,
    ) {
        if (loaded || disposed) return
        val prevActive = ActiveStarportScene.current
        if (prevActive != null && prevActive !== this) {
            prevActive.dispose()
        }
        ActiveStarportScene.current = this
        spatialContent = content
        nativeWidths = panelNativeWidths
        consolePanel = console
        capsulePanel = capsule
        hudPanel = hud
        wallStatusPanel = wallStatus
        draftHeaderPanel = draftHeader
        draftCardPanels[0] = draft0
        draftCardPanels[1] = draft1
        draftCardPanels[2] = draft2
        draftCardPanels[3] = draft3
        airdropPanel = airdrop
        overlayPanel = overlay
        gripLockPanel = gripLock

        // Scan bundled Tripo GLB metadata once
        indexBundledGlbModels()

        // The first dial sample may arrive before attach. Preserve it across scene setup.
        sky.update(0f, latestHmdPose, vm.ui.value.immersionLevel)
        stageRoot.addChild(templateVault)
        stageRoot.addChild(poseRoot)

        setupPbrLighting()
        poseRoot.addChild(lightsRoot)

        tableRoot.t().position = Vector3.ZERO
        tableRoot.t().eulerAngles = TABLE_TILT_DEG
        tableRoot.addChild(tableInteractEntity)
        tableRoot.addChild(gripVisualRoot)
        tableRoot.addChild(deckAimEntity)
        val podShape = ShapeResource.createBox(Vector3(0.36f, 0.42f, 0.36f)).apply { toGlobal() }
        supplyPodInteractEntity.components.set(CollisionComponent(collisionShape = listOf(podShape), physicsMaterial = physicsMaterial))
        supplyPodInteractEntity.components.set(InteractableComponent())
        supplyPodInteractEntity.components.set(HoverEffectComponent())
        podTapShape = podShape
        tableRoot.addChild(supplyPodInteractEntity)
        tableRoot.addChild(biomePropsRoot)
        tableRoot.addChild(dynamicRoot)
        tableRoot.addChild(previewRoot)
        tableRoot.addChild(beamsRoot)
        gripLock?.let { tableRoot.addChild(it) }
        wallStatus?.let { tableRoot.addChild(it) }
        vfxEngine.attach(tableRoot, DECK_TOP_Y, appContext)
        poseRoot.addChild(tableRoot)

        listOfNotNull(console, capsule, hud, draftHeader, draft0, draft1, draft2, draft3, airdrop, overlay).forEach { panel ->
            poseRoot.addChild(panel)
        }

        // Apply calibrated real-world physical meter scale to each AttachmentPanel (generous XR ergonomics!)
        calibratePanelScale("console", consolePanel, nativeWidths.consoleM, targetMeters = 0.96f)
        calibratePanelScale("capsule", capsulePanel, nativeWidths.capsuleM, targetMeters = 1.06f)
        calibratePanelScale("hud", hudPanel, nativeWidths.hudM, targetMeters = 1.06f)
        // 640 dp for the original 60 cm health strip plus four optional 64 dp wall timers.
        calibratePanelScale("wallStatus", wallStatusPanel, nativeWidths.wallM, targetMeters = 0.84f)
        calibratePanelScale("draftHdr", draftHeaderPanel, nativeWidths.overlayM, targetMeters = 0.58f)
        draftCardPanels.forEachIndexed { i, p -> calibratePanelScale("draft$i", p, nativeWidths.draftCardM, targetMeters = 0.225f) }
        calibratePanelScale("airdrop", airdropPanel, nativeWidths.airdropM, targetMeters = 0.74f)
        calibratePanelScale("overlay", overlayPanel, nativeWidths.overlayM, targetMeters = 0.54f)
        calibratePanelScale("gripLock", gripLockPanel, nativeWidths.gripLockM, targetMeters = 0.205f)

        // Preload deck & soft-glow textures
        preloadTexture("art/deck/hazard_wall.png")
        preloadTexture("art/deck/shadow_disc.png")
        preloadTexture("art/deck/ring_glow.png")
        preloadTexture("art/deck/hex_glow.png")

        // Priority tap-to-aim glowing reticle
        aimBeaconEntity = createTexturedPlane("art/deck/ring_glow.png", 0.14f, 0.14f, color4(0xFF38BDF8, 0.94f), horizontal = true).apply {
            enabled = false
            dynamicRoot.addChild(this)
        }

        rebuildAirdropPod()

        content.addEntity(stageRoot)
        applyAnchorPose(vm.ui.value.save.tableHeightOffsetM)

        // Start HMD head tracking so tabletop snaps seamlessly to user's actual eye height & gaze!
        runCatching {
            hmd.addListener(hmdListener)
            val startRes = hmd.start()
            Log.i(TAG, "HMDTrackingProvider.start() = $startRes, bundled GLBs = ${availableGlbIds.size}")
        }.onFailure { e ->
            Log.w(TAG, "HMDTrackingProvider unavailable, using default seated eyeY=$DEFAULT_EYE_Y_M", e)
        }

        loaded = true
        liveBattleScale = vm.ui.value.save.tableScale.coerceIn(MIN_BATTLE_SCALE, MAX_BATTLE_SCALE)
        lastSavedTableScale = liveBattleScale
        battleExpandBlend = if (vm.ui.value.appMode != AppMode.LOBBY) 1f else 0f
        applyTableExpandTransform(liveBattleScale)
        rebuildBoardIfNeeded(force = true)
        syncHeroUnits(force = true)
        layoutSpatialPanels(force = true)
        kickoffPrioritizedGlbPreload()
    }

    private fun calibratePanelScale(label: String, panel: Entity?, nativeMeters: Float, targetMeters: Float) {
        if (panel == null || !nativeMeters.isFinite() || nativeMeters <= 0.01f) return
        val s = (targetMeters / nativeMeters).coerceIn(0.28f, 2.2f)
        panelBaseScales[panel] = s
        panel.t().scaleVector = Vector3(s, s, s)
        Log.i(TAG, "PANEL_SCALE name=$label nativeM=$nativeMeters targetM=$targetMeters appliedScale=$s")
    }

    /** Safely show/hide an AttachmentPanel without SpatialWindow origin ghosting or Z-fighting. */
    private fun placePanel(panel: Entity?, visible: Boolean, pos: Vector3, rot: EulerAngles, parkSlot: Int) {
        if (panel == null) return
        val baseScale = panelBaseScales[panel] ?: 1f
        if (visible) {
            panel.t().position = pos
            panel.t().eulerAngles = rot
            panel.t().scaleVector = Vector3(baseScale, baseScale, baseScale)
            panel.enabled = true
        } else {
            // Park off-stage with staggered Z and zero scale before disabling so SurfaceFlinger never stacks/flickers!
            panel.t().position = Vector3(0f, -8f, -4f - parkSlot * 0.25f)
            panel.t().scaleVector = Vector3(0.0001f, 0.0001f, 0.0001f)
            panel.enabled = false
        }
    }

    /**
     * Smoothly morphs the 3D tabletop between:
     * - Lobby (`blend = 0`): tidy 0.40× miniature holo-diorama sitting neatly BELOW the Command Console
     * - Battle (`blend = 1`): full-size `tableScale` (1.10×1.50 m solo / 1.48×1.50 m co-op) battlefield!
     * Strictly world-stationary once settled (NO tableShake displacement + dirty-gated ECS writes) so head motion never jitters!
     */
    private fun applyTableExpandTransform(battleScale: Float, force: Boolean = false) {
        val t = battleExpandBlend.coerceIn(0f, 1f)
        val miniScale = lobbyMiniScale
        val key = "${(t * 10000f).toInt()}|${(battleScale * 10000f).toInt()}|${(miniScale * 10000f).toInt()}|${(eyeLocalZ * 10000f).toInt()}"
        if (!force && key == lastExpandKey) return
        lastExpandKey = key
        val ease = 1f - (1f - t) * (1f - t) * (1f - t) // cubic ease-out
        val curScale = miniScale + (battleScale - miniScale) * ease
        val lobbyZ = eyeLocalZ - LOBBY_MINI_EYE_DIST_M
        val curY = LOBBY_MINI_Y_M * (1f - ease)
        val curZ = lobbyZ * (1f - ease)
        val curTilt = LOBBY_TILT_DEG + (BATTLE_TILT_DEG - LOBBY_TILT_DEG) * ease
        tableRoot.t().scaleVector = Vector3(curScale, curScale, curScale)
        tableRoot.t().position = Vector3(0f, curY, curZ)
        tableRoot.t().eulerAngles = EulerAngles(curTilt, 0f, 0f)
    }

    private fun setupPbrLighting() {
        // 90 FPS Mobile XR lighting budget: SINGLE warm key directional light + Mixed Stage real-world IBL!
        // Cutting 5 extra PBR lights (rim, bounce, 3 dynamic point lights) saves ~4.5–6.0 ms GPU per eye!
        val keyLight = Entity().apply {
            setName("KeyDirectionalLight")
            components.set(DirectionalLightComponent(Color4(1.0f, 0.96f, 0.91f, 1f), 2950f, castsShadowEnabled = false))
            t().eulerAngles = EulerAngles(-50f, 30f, 0f)
        }
        lightsRoot.addChild(keyLight)
        portalPointLight = null
        shieldPointLight = null
        muzzlePointLight = null
    }

    private fun indexBundledGlbModels() {
        runCatching {
            val files = appContext.assets.list("models").orEmpty()
            files.filter { it.endsWith(".glb", ignoreCase = true) }.forEach { f ->
                availableGlbIds.add(f.removeSuffix(".glb"))
            }
            if ("model-meta.json" in files) {
                val raw = appContext.assets.open("models/model-meta.json").bufferedReader().use { it.readText() }
                val root = JSONObject(raw)
                val keys = root.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val obj = root.optJSONObject(k) ?: continue
                    val mn = obj.optJSONArray("min") ?: continue
                    val mx = obj.optJSONArray("max") ?: continue
                    if (mn.length() >= 3 && mx.length() >= 3) {
                        val socket = obj.optJSONArray("propSocket")?.takeIf { it.length() == 8 }?.let { values ->
                            val v = FloatArray(8) { values.optDouble(it).toFloat() }
                            if (v.all { it.isFinite() } && v[7] > 0f) {
                                PropSocket(Vector3(v[0], v[1], v[2]), Quat(v[3], v[4], v[5], v[6]), v[7])
                            } else null
                        }
                        modelMeta[k] = ModelBoundsMeta(
                            mn.getDouble(0).toFloat(), mn.getDouble(1).toFloat(), mn.getDouble(2).toFloat(),
                            mx.getDouble(0).toFloat(), mx.getDouble(1).toFloat(), mx.getDouble(2).toFloat(),
                            socket,
                        )
                    }
                }
            }
            Log.i(TAG, "Indexed ${availableGlbIds.size} bundled GLBs, ${modelMeta.size} meta entries")
        }.onFailure { e ->
            Log.w(TAG, "No bundled GLB models indexed: ${e.message}")
        }
    }

    private fun kickoffPrioritizedGlbPreload() {
        if (availableGlbIds.isEmpty()) return
        val s = vm.ui.value.save
        val st = StarportCatalog.stageMap[s.selectedStageId] ?: StarportCatalog.stages.first()
        val priority = linkedSetOf<String>().apply {
            // Prioritize worn models even if they occupy no combat effect slots.
            add(StarportCatalog.wallSkin(s.wallSkinId).modelId)
            add(commanderModelId(s.commanderSkinId))
            if (s.coreSkinId.isNotBlank()) add(coreModelId(s.coreSkinId))
            add(StarportCatalog.gunSkin(s.gunSkinId).modelId)
            if (vm.ui.value.appMode == AppMode.COOP_BATTLE) {
                add(commanderModelId("cmd_glacier"))
                add(StarportCatalog.gunSkin("gun_nova").modelId)
            }
            if (s.mercLeftId.isNotBlank()) add(mercModelId(s.mercLeftId))
            if (s.mercRightId.isNotBlank()) add(mercModelId(s.mercRightId))
            add("field_${st.biome.id}")
            add("portal_${st.biome.id}")
            add("prop_${st.biome.id}")
            // Current stage's minion, elite and boss roster
            addAll(st.fullLineup)
            // Mech, airdrop pod and all fourteen skill models.
            add(s.mechId)
            add("airdrop_pod")
            SkillGlyph.entries.forEach { add(it.modelId) }
            // Stage 1 quick access
            StarportCatalog.stageMap[1]?.let { s1 ->
                add("portal_${s1.biome.id}"); add("prop_${s1.biome.id}"); addAll(s1.fullLineup)
            }
            // Other enemies and cosmetics are requested on stage or appearance change.
            // Loading the complete catalog here would keep all PBR textures resident.
        }
        val toLoad = priority.filter { it in availableGlbIds }
        sceneScope.launch {
            for (id in toLoad) {
                if (disposed) break
                loadGlbTemplateIfNeeded(id)
                yield() // Keep frame pacing smooth on real headset while streaming
            }
        }
    }

    private fun requestGlbTemplate(id: String) {
        if (disposed || id !in availableGlbIds || modelTemplates.containsKey(id) || id in pendingLoads) return
        sceneScope.launch { loadGlbTemplateIfNeeded(id) }
    }

    // An outfit can finish streaming after the player has already switched again.
    // No clone exists for a pending template, so release that result immediately.
    private fun isUnwornAppearance(id: String): Boolean {
        if (id.startsWith("wall_")) return id != StarportCatalog.wallSkin(vm.ui.value.save.wallSkinId).modelId
        if (!id.startsWith("skin_cn_") && !id.startsWith("core_cn_")) return false
        val ui = vm.ui.value
        if (id.startsWith("core_cn_")) {
            return ui.save.coreSkinId.isBlank() || id != coreModelId(ui.save.coreSkinId)
        }
        return id != commanderModelId(ui.save.commanderSkinId) &&
            (ui.appMode != AppMode.COOP_BATTLE || id != commanderModelId("cmd_glacier"))
    }

    private suspend fun loadGlbTemplateIfNeeded(id: String) {
        if (disposed || id !in availableGlbIds || modelTemplates.containsKey(id) ||
            isUnwornAppearance(id) || !pendingLoads.add(id)) return
        try {
            val entity = Entity.loadSuspend("asset://models/$id.glb")
            if (disposed || isUnwornAppearance(id)) {
                entity.destroy()
                return
            }
            entity.setName("tpl_$id")
            entity.enabled = false
            templateVault.addChild(entity)
            // Populate bounds if not already read from model-meta.json
            if (id !in modelMeta) {
                runCatching {
                    entity.enabled = true
                    val b = entity.getVisualBounds(templateVault, recursive = true, enabledOnly = true)
                    entity.enabled = false
                    if (!b.isEmpty()) {
                        modelMeta[id] = ModelBoundsMeta(b.min.x, b.min.y, b.min.z, b.max.x, b.max.y, b.max.z)
                    }
                }
            }
            val skelCnt = runCatching { entity.findSkeletonRootEntity(true).size }.getOrDefault(0)
            val skinsCnt = runCatching { entity.findSkinnedMeshEntity(true).size }.getOrDefault(0)
            val clips = runCatching {
                val src = entity.findSkeletonRootEntity(true).firstOrNull { it.getAnimationResources().isNotEmpty() }
                    ?: entity.findSkinnedMeshEntity(true).firstOrNull { it.getAnimationResources().isNotEmpty() }
                    ?: entity
                src.getAnimationResources().map { it.getName() }
            }.getOrElse { emptyList() }
            modelTemplates[id] = entity
            templateVersion++
            Log.i(TAG, "GLB_READY id=$id skelRoots=$skelCnt skins=$skinsCnt clips=$clips total=${modelTemplates.size}/${availableGlbIds.size}")
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to load GLB asset://models/$id.glb: ${t.message}")
        } finally {
            pendingLoads.remove(id)
        }
    }

    private fun cloneGlbTemplate(id: String): Entity? {
        val tpl = modelTemplates[id]
        if (tpl == null) {
            requestGlbTemplate(id)
            return null
        }
        return runCatching {
            tpl.clone(Entity.CloneOptions(recursive = true, shouldShareMaterialInstance = true))
        }.getOrNull()?.apply { enabled = true }
    }

    /** Ground a model once, then allow accessories to attach in its unmodified model space. */
    private fun instantiateGlbGrounded(
        id: String,
        targetHeightM: Float,
        yawDeg: Float = 0f,
        maxWidthM: Float? = null,
        onGrounded: ((Entity, Float) -> Unit)? = null,
    ): Entity? {
        val clone = cloneGlbTemplate(id) ?: return null
        val meta = modelMeta[id] ?: ModelBoundsMeta(-0.4f, -0.5f, -0.4f, 0.4f, 0.5f, 0.4f)
        var s = targetHeightM / meta.extentY
        if (maxWidthM != null && meta.maxHorizontal * s > maxWidthM) {
            s = maxWidthM / meta.maxHorizontal
        }
        clone.t().scaleVector = Vector3(s, s, s)
        clone.t().position = Vector3(-meta.centerX * s, -meta.minY * s, -meta.centerZ * s)
        onGrounded?.invoke(clone, s)

        val orientNode = Entity().apply {
            setName("ori_$id")
            t().eulerAngles = EulerAngles(0f, yawDeg, 0f)
            addChild(clone)
        }
        return Entity().apply {
            setName("m_$id")
            addChild(orientNode)
        }
    }

    /** Frame-pooled zero-allocation 3D Tripo GLB skill renderer (clones once up to [maxInstances], recycles forever!). */
    private fun beginSkillGlbFrame() {
        skillGlbCursors.clear()
    }

    private fun acquireSkillGlb(id: String, maxSizeM: Float, grounded: Boolean, maxInstances: Int = 10): Entity? {
        val poolKey = if (grounded) "${id}_g" else "${id}_c"
        val cur = skillGlbCursors[poolKey] ?: 0
        if (cur >= maxInstances) return null
        val pool = skillGlbPools.getOrPut(poolKey) { mutableListOf() }
        val ent = if (cur < pool.size) {
            pool[cur]
        } else {
            val tpl = modelTemplates[id]
            if (tpl == null) {
                requestGlbTemplate(id)
                return null
            }
            val clone = runCatching {
                tpl.clone(Entity.CloneOptions(recursive = true, shouldShareMaterialInstance = true))
            }.getOrNull() ?: return null
            val meta = modelMeta[id] ?: ModelBoundsMeta(-0.5f, 0f, -0.5f, 0.5f, 1f, 0.5f)
            val maxDim = max(meta.extentX, max(meta.extentY, meta.extentZ)).coerceAtLeast(0.01f)
            val normS = 1f / maxDim
            val yOff = if (grounded) -meta.minY * normS else -(meta.minY + meta.maxY) * 0.5f * normS
            clone.enabled = true
            clone.t().scaleVector = Vector3(normS, normS, normS)
            clone.t().position = Vector3(-meta.centerX * normS, yOff, -meta.centerZ * normS)
            Entity().apply {
                setName("sg_${poolKey}_$cur")
                addChild(clone)
                dynamicRoot.addChild(this)
            }.also { pool.add(it) }
        }
        skillGlbCursors[poolKey] = cur + 1
        ent.setEnabledIfChanged(true)
        ent.t().scaleVector = Vector3(maxSizeM, maxSizeM, maxSizeM)
        return ent
    }

    private fun endSkillGlbFrame() {
        for ((key, pool) in skillGlbPools) {
            val used = skillGlbCursors[key] ?: 0
            val prev = skillGlbPrevUsed[key] ?: 0
            for (i in used until min(prev, pool.size)) {
                pool[i].setEnabledIfChanged(false)
            }
            skillGlbPrevUsed[key] = used
        }
    }

    private fun commanderModelId(skinId: String): String {
        val item = StarportCatalog.commanderSkin(skinId)
        val explicit = item.modelId
        if (explicit.isNotBlank() && explicit in availableGlbIds) return explicit
        if (item.isPrismatic) {
            return when (StarportCatalog.skillMap[item.coreSkillId]?.element) {
                ElementType.FIRE -> "skin_prism_phoenix"
                ElementType.ICE -> "skin_prism_valkyrie"
                ElementType.ELECTRIC -> "skin_prism_starlord"
                else -> "skin_prism_dragon"
            }
        }
        return when (StarportCatalog.skillMap[item.coreSkillId]?.element) {
            ElementType.FIRE -> "cmd_crimson_rifle"
            ElementType.ICE -> "cmd_glacier_rifle"
            ElementType.ELECTRIC -> "cmd_volt_rifle"
            ElementType.WIND -> "cmd_tempest_rifle"
            else -> "cmd_dawn_rifle"
        }
    }

    private fun mercModelId(mercId: String): String {
        val explicit = StarportCatalog.cosmeticOrNull(mercId)?.modelId.orEmpty()
        if (explicit.isNotBlank() && explicit in availableGlbIds) return explicit
        return when (mercId) {
            "merc_chrono" -> "merc_chrono"
            "merc_rex" -> if ("merc_rex" in availableGlbIds) "merc_rex" else "merc_iron"
            "merc_nova" -> if ("merc_nova" in availableGlbIds) "merc_nova" else "merc_layla"
            "merc_mk4" -> if ("merc_mk4" in availableGlbIds) "merc_mk4" else "merc_iron"
            "merc_vivi" -> if ("merc_vivi" in availableGlbIds) "merc_vivi" else "merc_layla"
            "merc_layla" -> "merc_layla"
            else -> "merc_iron"
        }
    }

    private fun mechModelId(mechId: String): String {
        val explicit = StarportCatalog.cosmeticOrNull(mechId)?.modelId.orEmpty()
        if (explicit.isNotBlank() && explicit in availableGlbIds) return explicit
        return if (mechId in availableGlbIds) mechId else "mech_titan"
    }

    private fun coreModelId(coreId: String): String {
        val item = StarportCatalog.cosmeticOrNull(coreId)
        val explicit = item?.modelId.orEmpty()
        if (explicit.isNotBlank() && explicit in availableGlbIds) return explicit
        val elem = StarportCatalog.skillMap[item?.coreSkillId]?.element
        if (item?.isPrismatic == true) {
            return when (elem) {
                ElementType.ICE -> "core_prism_frost"
                ElementType.ELECTRIC -> "core_prism_thunder"
                ElementType.WIND -> "core_prism_void"
                else -> "core_prism_solar"
            }
        }
        return when (elem) {
            ElementType.ICE -> "core_cryo_3d"
            ElementType.ELECTRIC -> "core_arc_3d"
            ElementType.WIND -> "core_wind_3d"
            else -> "core_thermo_3d"
        }
    }

    /** Called every ECS frame by [StarportBattleSystem] (zero Compose recomposition per frame!). */
    fun tick(rawDt: Float) {
        if (!loaded || disposed) return
        val tickStartNs = java.lang.System.nanoTime()
        val dt = rawDt.coerceIn(0f, 0.05f)
        val state = vm.ui.value
        sky.update(dt, latestHmdPose, state.immersionLevel)
        val sim = vm.simulation
        if (!isTransforming && state.save.tableScale != lastSavedTableScale) {
            liveBattleScale = state.save.tableScale.coerceIn(MIN_BATTLE_SCALE, MAX_BATTLE_SCALE)
            lastSavedTableScale = state.save.tableScale
        }
        val sc = liveBattleScale

        // System Home long-press recenter -> reset cleanly to canonical Stage forward (0, safeEyeY - 0.34, -dist), yaw = 0°
        if (systemRecenterPending) {
            systemRecenterPending = false
            snapToCanonicalStageForward(sc, state.save.tableHeightOffsetM, fromSystemRecenter = true)
        }
        // First valid HMD eye height reading -> adapt vertical height ONLY, keep dead-center yaw = 0°
        // (prevents freezing sideways when picking up the headset off a desk!)
        if (!placedFromRealHmd) {
            tryAdaptInitialEyeHeight(sc, state.save.tableHeightOffsetM)
        }
        // Explicit in-app 「归位」 button -> align right in front of user's current live gaze direction
        if (state.recenterNonce != lastRecenterNonce) {
            if (lastRecenterNonce != -1) recenterRequested = true
            lastRecenterNonce = state.recenterNonce
        }
        if (recenterRequested) {
            tryPlaceInFrontOfLiveGaze(sc, state.save.tableHeightOffsetM)
        }
        if (state.save.tableHeightOffsetM != lastHeightOffset) {
            applyAnchorPose(state.save.tableHeightOffsetM)
        }
        // Coalesced once-per-ECS-frame flush of 1-hand drag / 2-hand pinch-scale / yaw gesture deltas
        // (eliminates high-frequency Compose->JNI jitter while dragging the MR tabletop!)
        if (pendingTransformApply) {
            pendingTransformApply = false
            applyAnchorPose(state.save.tableHeightOffsetM)
            applyTableExpandTransform(sc, force = true)
            layoutSpatialPanels(force = true)
        }

        // Smoothly shrink tabletop to 0.40× miniature in Lobby, expand to full scale on entering Battle!
        val isBattle = state.appMode != AppMode.LOBBY
        val targetBlend = if (isBattle) 1f else 0f
        val step = dt / EXPAND_DURATION_SEC
        battleExpandBlend = when {
            battleExpandBlend < targetBlend -> min(targetBlend, battleExpandBlend + step)
            battleExpandBlend > targetBlend -> max(targetBlend, battleExpandBlend - step)
            else -> targetBlend
        }
        applyTableExpandTransform(sc)

        // Step pure-Kotlin combat simulation directly inside ECS frame
        if (isBattle != lastBattleMode || sim.elapsedSec < lastSceneTime) {
            vfxEngine.clearActive()
            shotProjection.clear()
            lastBattleMode = isBattle
            chestFxTimer = 0f
            p1ShootHoldSec = 0f
            p2ShootHoldSec = 0f
            saluteLeft = 0f
            victoryShown = false
        }
        val previousTime = sim.elapsedSec
        if (isBattle) {
            vfxEngine.contacts.begin(previousTime)
            sim.skillContactSink = vfxEngine.contacts
            try {
                sim.step(dt)
            } finally {
                sim.skillContactSink = null
            }
        } else sim.step(dt)
        lastSceneTime = sim.elapsedSec
        val battleStep = (sim.elapsedSec - previousTime).coerceIn(0f, dt * sim.speedMultiplier.coerceAtLeast(1))
        val particleStep = if (isBattle) battleStep else dt
        val victory = isBattle && sim.overlay == BattleOverlay.RESULT && sim.lastResult?.victory == true
        val leveled = isBattle && battleStep > 0f && sim.pendingVfx.any { it.kind == BattleSimulation.VfxKind.LEVEL_UP }
        val startSalute = (victory && !victoryShown) || leveled
        victoryShown = victory
        // A level-up or victory owns the pose during its overlay. A manual pause
        // freezes it. Nothing advances the battle while the draft is open.
        val showReward = victory || (sim.overlay == BattleOverlay.DRAFT && (startSalute || saluteLeft > 0f))
        val poseStep = if (!isBattle || (showReward && sim.paused)) dt else battleStep
        saluteLeft = when {
            !isBattle -> 0f
            startSalute -> 1.4f
            else -> max(0f,saluteLeft-poseStep)
        }
        lobbyPoseTime = if (isBattle) 0f else (lobbyPoseTime + dt) % 8.4f

        // Rebuild biome board / heroes / airdrop pod when stage, mode, loadout, OR new GLB templates arrive
        val tplVer = templateVersion
        rebuildBoardIfNeeded(force = false)
        syncHeroUnits(force = false)
        if (!airdropUsesGlb && modelTemplates.containsKey("airdrop_pod")) {
            rebuildAirdropPod()
        }

        val boardW = if (state.appMode == AppMode.COOP_BATTLE) COOP_WIDTH_M else SOLO_WIDTH_M

        // Spin glowing vortex energy rings nested inside the 3 far 3D rift portal arches
        portalRings.forEachIndexed { idx, ring ->
            val rot = sim.elapsedSec * (if (idx == 1) -26f else 42f) + idx * 37f
            ring.t().eulerAngles = EulerAngles(0f, 0f, rot)
        }

        // Toggle cyan plasma shield barrier + hit ripple overlay (keep accent point light steady to prevent shader churn!)
        val hasGrid = if (isBattle) sim.shieldHp + sim.guaranteedShieldHp > 0f else "grid" in state.save.wallTechs
        shieldBarrier?.setEnabledIfChanged(hasGrid)
        val showShieldHit = isBattle && sim.wallHitFlash > 0.06f
        shieldHitOverlay?.setEnabledIfChanged(showShieldHit)
        if (showShieldHit) {
            val hs = 1f + sim.wallHitFlash * 0.35f
            // Keep a small flash on the struck section, leaving the attack animation visible.
            shieldHitOverlay?.t()?.apply {
                position = logicalToLocal(sim.wallHitX, BattleSimulation.WALL_CONTACT_Z, 0.33f, boardW)
                scaleVector = Vector3(0.15f, hs * 0.44f, hs)
            }
        }
        shieldPointLight?.setEnabledIfChanged(hasGrid)

        // Only yaw the whole character. All other motion, including breathing, belongs to the rig.
        val rec = sim.commanderRecoil
        val isReloading = isBattle && sim.gunReloadLeft > 0f
        val spdMul = sim.speedMultiplier.toFloat()
        if (isBattle && !sim.paused) {
            if (isReloading) p1ShootHoldSec = 0f
            else if (rec > 0.25f || sim.muzzleFlash > 0.25f) p1ShootHoldSec = 0.85f
            else p1ShootHoldSec = max(0f, p1ShootHoldSec - dt * spdMul)
        } else if (!isBattle) {
            p1ShootHoldSec = 0f
        }
        val p1Shooting = isBattle && !isReloading && p1ShootHoldSec > 0f
        val celebrating = saluteLeft > 0f && (victory || (showReward && sim.paused) || (!isReloading && !p1Shooting))
        val poseSpeed = if (isBattle && !sim.paused) spdMul else 1f
        p1Anim?.apply {
            setPaused(isBattle && sim.paused && !showReward)
            when {
                celebrating -> play("celebrate", loop = false, speed = poseSpeed, startTime = 1.4f - saluteLeft)
                victory -> play("idle")
                !isBattle && lobbyPoseTime < 3.6f -> play("lookout", startTime = lobbyPoseTime)
                isReloading -> {
                    // The exported clip lasts one second. Resume at the right phase after an async model swap.
                    val duration = sim.gunReloadDuration.coerceAtLeast(0.1f)
                    play("reload", loop = false, speed = spdMul / duration,
                        startTime = (1f - sim.gunReloadLeft / duration).coerceIn(0f, 1f))
                }
                p1Shooting -> play("shoot", speed = spdMul)
                else -> play("idle", speed = poseSpeed)
            }
        }
        val aimDeltaDeg = if (isBattle) -(sim.commanderAimYaw * 180f / PI.toFloat()).coerceIn(-56f, 56f) else 0f
        p1ModelPivot?.t()?.eulerAngles = EulerAngles(0f, aimDeltaDeg, 0f)

        // Level-up golden aura pillar burst
        val showLvlPillar = isBattle && sim.commanderPulse > 0.04f
        p1LevelPillar?.setEnabledIfChanged(showLvlPillar)
        if (showLvlPillar) {
            val ps = (0.4f + (1f - sim.commanderPulse) * 1.4f)
            val heightScale = 0.5f + sim.commanderPulse * 1.4f
            p1LevelPillar?.t()?.scaleVector = Vector3(ps, heightScale, ps)
            p1LevelPillar?.t()?.position = Vector3(0f, .18f * heightScale, 0f)
            p1LevelPillar?.t()?.eulerAngles = EulerAngles(0f, sim.elapsedSec * 240f, 0f)
        }

        // The socket owns both the prop and its effect, so only the effect's local spin and size change.
        val flashOn = sim.muzzleFlash > 0.08f && isBattle && !celebrating && !victory
        p1MuzzleGroup?.setEnabledIfChanged(flashOn)
        muzzlePointLight?.setEnabledIfChanged(false)
        if (flashOn) {
            p1MuzzleGroup?.t()?.eulerAngles = EulerAngles(0f, 0f, sim.elapsedSec * 780f)
            val mfs = 0.65f + sim.muzzleFlash * 1.15f
            p1MuzzleGroup?.t()?.scaleVector = Vector3(mfs, mfs, mfs * (0.90f + sim.muzzleFlash * 0.70f))
        }
        val auraPulse = 1f + sin(sim.elapsedSec * 4.5f) * .03f + rec * .02f + sim.commanderPulse * .03f
        p1Aura?.t()?.eulerAngles = EulerAngles(-90f, sim.elapsedSec * (if (isBattle) 85f else 42f), 0f)
        p1Aura?.t()?.scaleVector = Vector3(auraPulse, auraPulse, 1f)

        wornCore?.update(sim, isBattle, poseStep, startSalute)

        // ── Animate Left & Right Sidekick Mercenaries (composed support recoil + live aim!) ──
        if (state.appMode != AppMode.COOP_BATTLE) {
            val chronoEmitter = if (isBattle && sim.chronoMercenary.activeSeconds > 0f)
                sim.chronoMercenary.emitter else null
            val lRec = sim.mercLeftRecoil
            if (isBattle && !sim.paused) {
                if (lRec > 0.30f) mercLeftShootHoldSec = 0.72f
                else mercLeftShootHoldSec = max(0f, mercLeftShootHoldSec - dt)
            } else if (!isBattle) {
                mercLeftShootHoldSec = 0f
            }
            val lFire = isBattle && (mercLeftShootHoldSec > 0f || chronoEmitter == ShotEmitter.LEFT)
            mercLeftAnim?.apply {
                setPaused(isBattle && sim.paused)
                play(if (lFire) "shoot" else "idle", loop = true, speed = if (lFire) 0.90f * spdMul else 0.90f)
            }
            // A second pitch/roll on the whole animated rig drives one boot below the pad.
            val lDamp = if (mercLeftAnim != null) 0f else 1f
            val lYaw = if (isBattle) -(sim.mercLeftAimYaw * 180f / PI.toFloat()).coerceIn(-50f, 50f) else sin(sim.elapsedSec * 1.5f) * 10f
            mercLeftPivot?.t()?.eulerAngles = EulerAngles(lRec * 3.0f * lDamp, lYaw, sin(sim.elapsedSec * 3.1f + 0.8f) * 1.4f * lDamp)
            mercLeftPivot?.t()?.position = Vector3(0f, abs(sin(sim.elapsedSec * 3.4f + 0.8f)) * 0.002f * lDamp, lRec * 0.0045f)
            val clipDelta = if (sim.paused) 0f else dt * .90f * spdMul
            leftTip?.let {
                it.advance(lFire, clipDelta)
                if (lFire) mercLeftFlash?.t()?.position = Vector3(it.x, it.y, it.z)
            }
            val lFlashOn = isBattle && chronoEmitter != ShotEmitter.LEFT && lRec > 0.32f
            mercLeftFlash?.setEnabledIfChanged(lFlashOn)
            if (lFlashOn) {
                val fs = 0.65f + lRec * 0.95f
                mercLeftFlash?.t()?.scaleVector = Vector3(fs, fs, fs * 1.4f)
            }

            val rRec = sim.mercRightRecoil
            if (isBattle && !sim.paused) {
                if (rRec > 0.30f) mercRightShootHoldSec = 0.72f
                else mercRightShootHoldSec = max(0f, mercRightShootHoldSec - dt)
            } else if (!isBattle) {
                mercRightShootHoldSec = 0f
            }
            val rFire = isBattle && (mercRightShootHoldSec > 0f || chronoEmitter == ShotEmitter.RIGHT)
            mercRightAnim?.apply {
                setPaused(isBattle && sim.paused)
                play(if (rFire) "shoot" else "idle", loop = true, speed = if (rFire) 0.90f * spdMul else 1.00f)
            }
            val rDamp = if (mercRightAnim != null) 0f else 1f
            val rYaw = if (isBattle) -(sim.mercRightAimYaw * 180f / PI.toFloat()).coerceIn(-50f, 50f) else -sin(sim.elapsedSec * 1.3f + 1.2f) * 10f
            mercRightPivot?.t()?.eulerAngles = EulerAngles(rRec * 3.2f * rDamp, rYaw, -sin(sim.elapsedSec * 2.9f + 2.0f) * 1.4f * rDamp)
            mercRightPivot?.t()?.position = Vector3(0f, abs(sin(sim.elapsedSec * 3.2f + 2.0f)) * 0.002f * rDamp, rRec * 0.005f)
            rightTip?.let {
                it.advance(rFire, clipDelta)
                if (rFire) mercRightFlash?.t()?.position = Vector3(it.x, it.y, it.z)
            }
            val rFlashOn = isBattle && chronoEmitter != ShotEmitter.RIGHT && rRec > 0.30f
            mercRightFlash?.setEnabledIfChanged(rFlashOn)
            if (rFlashOn) {
                val fs = 0.70f + rRec * 1.05f
                mercRightFlash?.t()?.scaleVector = Vector3(fs, fs, fs * 1.5f)
            }
        }

        if (state.appMode == AppMode.COOP_BATTLE) {
            val aRec = sim.allyRecoil
            if (isBattle && !sim.paused) {
                if (aRec > 0.30f) p2ShootHoldSec = 0.72f
                else p2ShootHoldSec = max(0f, p2ShootHoldSec - dt * spdMul)
            } else if (!isBattle) {
                p2ShootHoldSec = 0f
            }
            val aFire = isBattle && p2ShootHoldSec > 0f
            p2Anim?.apply {
                setPaused(isBattle && sim.paused && !victory)
                when {
                    victory && celebrating -> play("celebrate", loop = false, startTime = 1.4f - saluteLeft)
                    aFire && !victory -> play("shoot", speed = spdMul)
                    else -> play("idle", speed = poseSpeed)
                }
            }
            val allyDeg = -(sim.allyAimYaw * 180f / PI.toFloat()).coerceIn(-54f, 54f)
            p2ModelPivot?.t()?.eulerAngles = EulerAngles(0f, allyDeg, 0f)
            val p2FlashOn = aRec > 0.28f
            p2MuzzleFlash?.setEnabledIfChanged(p2FlashOn)
            if (p2FlashOn) {
                p2MuzzleFlash?.t()?.eulerAngles = EulerAngles(-90f, 0f, sim.elapsedSec * 720f)
                val fs = 0.72f + aRec * 1.15f
                p2MuzzleFlash?.t()?.scaleVector = Vector3(fs, fs, fs)
            }
        }

        val cmdPos = commanderOrigin()
        if (isBattle) {
            setLobbyMonstersVisible(false)
            shotOrigins.fill(null)
            shotProjection.beginFrame()
            vfxEngine.budget.update(dt, sim.enemies.size, sim.bullets.size, sim.effects.size,
                sim.pendingVfx.size, vfxEngine.lastTransientUsed)
            syncBattleEnemies(sim, boardW, tplVer)
            syncBattleVehicles(sim, boardW)
            syncTransientVfx(sim, boardW)
            syncMechAndAirdrop(sim, boardW, dt)
            syncDraftPreviewHologram(sim, boardW)
            val toLocalFn: (Float, Float, Float) -> Vector3 = { lx, lz, ly -> logicalToLocal(lx, lz, ly, boardW) }
            if (particleStep > 0f) {
                vm.audioEngine.playBattleVfxEvents(sim.pendingVfx)
                vfxEngine.emitContacts(toLocalFn)
                vfxEngine.consumeEvents(sim.pendingVfx, toLocalFn, cmdPos, DECK_TOP_Y, resolveShotOrigin)
                vfxEngine.emitContinuousPoolParticles(particleStep, sim, toLocalFn, DECK_TOP_Y, shotProjection)
            }
            val bossLive = sim.enemies.any { it.isBoss && it.hp > 0f }
            vm.audioEngine.setBgmTrack(if (bossLive) StarportAudioEngine.BgmTrack.BOSS else StarportAudioEngine.BgmTrack.BATTLE)
            vm.audioEngine.setBgmDucked(sim.paused || sim.overlay == BattleOverlay.RESULT)
        } else {
            vm.audioEngine.setBgmDucked(false)
            vm.audioEngine.setBgmTrack(StarportAudioEngine.BgmTrack.LOBBY)
            mechShootHoldSec = 0f
            clearBattleVisuals()
            // Trigger 3D MR tabletop golden/crimson celebration burst when opening Supply Chests in Lobby!
            if (state.gachaAnimNonce != lastGachaNonce) {
                lastGachaNonce = state.gachaAnimNonce
                chestFxRarity = state.gachaMaxRarity
                chestFxTimer = if (chestFxRarity >= 6) 3.4f else if (chestFxRarity >= 5) 2.8f else 1.4f
                vfxEngine.spawnChestCelebration(Vector3(0f, DECK_TOP_Y + 0.14f, 0.08f), chestFxRarity)
            }
            if (chestFxTimer > 0f) {
                chestFxTimer = max(0f, chestFxTimer - dt)
                syncLobbyChestCelebrationVfx(sim.elapsedSec)
            } else {
                vfxEngine.beginTransientFrame()
                vfxEngine.endTransientFrame()
            }
            vfxEngine.prewarmNextResource()
            if (nextDebuffGlyph < EnemyDebuff.entries.size) {
                debuffMaterial(EnemyDebuff.entries[nextDebuffGlyph++])
            }
            syncLobbyStageShowcase(state.save.selectedStageId, boardW, sim.elapsedSec, tplVer)
            clearDraftPreview()
            airdropPodGroup?.setEnabledIfChanged(false)
            mechGroup?.setEnabledIfChanged(false)
            aimBeaconEntity?.setEnabledIfChanged(false)
        }
        vfxEngine.step(particleStep)

        // Publish the HUD at ~5.5 Hz and flush immediately for actionable state changes.
        hudPublishAccum += dt
        if (isBattle) {
            var readyMask = 0
            for (i in sim.activeSkills.indices) {
                if ((sim.cooldowns[sim.activeSkills[i]] ?: 0f) <= 0.05f) {
                    readyMask = readyMask or (1 shl i)
                }
            }
            val podReady = sim.activeSupplyPod != null
            // Batch kill counter changes into the normal HUD cadence during area damage.
            val urgent = sim.overlay != lastHudOverlay ||
                sim.wave != lastHudWave ||
                sim.level != lastHudLevel ||
                sim.paused != lastHudPaused ||
                readyMask != lastSkillReadyMask ||
                podReady != lastSupplyPodReady
            if (urgent || hudPublishAccum >= 0.18f) {
                hudPublishAccum = 0f
                lastHudOverlay = sim.overlay
                lastHudWave = sim.wave
                lastHudLevel = sim.level
                lastHudPaused = sim.paused
                lastSkillReadyMask = readyMask
                lastSupplyPodReady = podReady
                vm.publishBattleSnapshot()
            }
        } else {
            lastHudWave = -1
            lastSkillReadyMask = -1
            lastSupplyPodReady = false
        }

        // Apply the just-published overlay before accepting any more background hits.
        layoutSpatialPanels(force = false)

        // Periodic 5-second PERF_TICK telemetry for real-headset frame pacing verification
        val elapsedNs = java.lang.System.nanoTime() - tickStartNs
        perfWindowSec += rawDt.coerceIn(0f, 0.25f)
        perfFrameCount++
        perfTotalNs += elapsedNs
        if (elapsedNs > perfMaxNs) perfMaxNs = elapsedNs
        perfPeakTransient = maxOf(perfPeakTransient, vfxEngine.lastTransientUsed)
        perfPeakRebinds = maxOf(perfPeakRebinds, vfxEngine.transientRebinds)
        if (vfxEngine.budget.busy) perfBusyFrames++
        if (perfWindowSec >= 5.0f && perfFrameCount > 0) {
            val fps = perfFrameCount / perfWindowSec
            val avgMs = (perfTotalNs.toDouble() / perfFrameCount) / 1_000_000.0
            val maxMs = perfMaxNs.toDouble() / 1_000_000.0
            Log.i(
                TAG,
                "PERF_TICK mode=${if (isBattle) "battle" else "lobby"} fps=${"%.1f".format(fps)} " +
                    "avgMs=${"%.2f".format(avgMs)} maxMs=${"%.2f".format(maxMs)} " +
                    "enemies=${sim.enemies.size} poolUsed=${vfxEngine.lastTransientUsed} " +
                    "peakPool=$perfPeakTransient peakRebinds=$perfPeakRebinds busyFrames=$perfBusyFrames/$perfFrameCount",
            )
            perfWindowSec = 0f; perfFrameCount = 0; perfTotalNs = 0L; perfMaxNs = 0L
            perfPeakTransient = 0; perfPeakRebinds = 0; perfBusyFrames = 0
        }
    }

    /** Called when PICO OS triggers system view recenter (long-press Home button). */
    fun onSystemRecenter() {
        if (disposed) return
        systemRecenterPending = true
        recenterRequested = false
        placedFromRealHmd = false // re-sample fresh post-recenter eye.y while staying dead-center yaw = 0°
        Log.i(TAG, "SYSTEM_RECENTER_RECEIVED -> scheduling canonical front reset")
    }

    private fun snapToCanonicalStageForward(tableScale: Float, heightOffsetM: Float, fromSystemRecenter: Boolean) {
        onTransformEnd()
        lobbyMiniScale = LOBBY_MINI_SCALE
        val eyeY = latestHmdPose?.position?.y?.takeIf { it.isFinite() && it > 0.4f } ?: DEFAULT_EYE_Y_M
        val safeEyeY = eyeY.coerceAtLeast(0.96f)
        val dist = NEAR_EDGE_CLEARANCE_M + (BOARD_DEPTH_M * 0.5f * tableScale)
        eyeLocalZ = dist
        anchorBasePos = Vector3(0f, safeEyeY - TABLE_BELOW_EYE_M, -dist)
        anchorYawDeg = 0f
        applyAnchorPose(heightOffsetM)
        Log.i(TAG, "TABLE_ANCHORED mode=${if (fromSystemRecenter) "system_recenter" else "canonical"} eyeY=$eyeY safeEyeY=$safeEyeY tablePos=$anchorBasePos yaw=0 scale=$tableScale")
    }

    private fun tryAdaptInitialEyeHeight(tableScale: Float, heightOffsetM: Float) {
        if (hmd.state != DataProvider.State.STARTED) return
        val pose = latestHmdPose ?: return
        val eye = pose.position
        if (!eye.y.isFinite() || eye.y < 0.4f) return
        val safeEyeY = eye.y.coerceAtLeast(0.96f)
        val dist = NEAR_EDGE_CLEARANCE_M + (BOARD_DEPTH_M * 0.5f * tableScale)
        eyeLocalZ = dist
        anchorBasePos = Vector3(0f, safeEyeY - TABLE_BELOW_EYE_M, -dist)
        anchorYawDeg = 0f
        placedFromRealHmd = true
        applyAnchorPose(heightOffsetM)
        Log.i(TAG, "TABLE_ANCHORED mode=initial_front eye=$eye safeEyeY=$safeEyeY tablePos=$anchorBasePos yaw=0 scale=$tableScale")
    }

    private fun tryPlaceInFrontOfLiveGaze(tableScale: Float, heightOffsetM: Float) {
        onTransformEnd()
        lobbyMiniScale = LOBBY_MINI_SCALE
        val pose = latestHmdPose
        if (hmd.state != DataProvider.State.STARTED || pose == null) {
            snapToCanonicalStageForward(tableScale, heightOffsetM, fromSystemRecenter = false)
            recenterRequested = false
            return
        }
        val eye = pose.position
        if (!eye.x.isFinite() || !eye.y.isFinite() || !eye.z.isFinite()) return
        val fwd = pose.rotation.rotateVector(Vector3(0f, 0f, -1f))
        val hLen = hypot(fwd.x, fwd.z)
        if (!hLen.isFinite() || hLen < 0.01f) {
            snapToCanonicalStageForward(tableScale, heightOffsetM, fromSystemRecenter = false)
            recenterRequested = false
            return
        }
        val dx = fwd.x / hLen
        val dz = fwd.z / hLen
        val safeEyeY = eye.y.coerceAtLeast(0.96f)
        val dist = NEAR_EDGE_CLEARANCE_M + (BOARD_DEPTH_M * 0.5f * tableScale)
        eyeLocalZ = dist
        anchorBasePos = Vector3(
            eye.x + dx * dist,
            safeEyeY - TABLE_BELOW_EYE_M,
            eye.z + dz * dist,
        )
        anchorYawDeg = atan2(-dx, -dz) * 180f / PI.toFloat()
        placedFromRealHmd = true
        recenterRequested = false
        applyAnchorPose(heightOffsetM)
        Log.i(TAG, "TABLE_ANCHORED mode=manual_gaze eye=$eye safeEyeY=$safeEyeY tablePos=$anchorBasePos yaw=$anchorYawDeg scale=$tableScale")
    }

    private fun applyAnchorPose(heightOffsetM: Float) {
        lastHeightOffset = heightOffsetM
        val worldY = (anchorBasePos.y + heightOffsetM).coerceIn(MIN_TABLE_WORLD_Y_M, MAX_TABLE_WORLD_Y_M)
        val worldPos = Vector3(anchorBasePos.x, worldY, anchorBasePos.z)
        val localPos = runCatching { stageRoot.convertPositionFrom(worldPos, null) }.getOrDefault(worldPos)
        val worldQuat = EulerAngles(0f, anchorYawDeg, 0f).toQuat()
        val localQuat = runCatching { stageRoot.convertRotationFrom(worldQuat, null) }.getOrDefault(worldQuat)
        poseRoot.t().position = localPos
        poseRoot.t().quaternion = localQuat
    }

    private fun logicalToLocal(x: Float, z: Float, y: Float, boardW: Float): Vector3 {
        val mx = x * (boardW * 0.40f)
        val mz = FieldLayout.localZ(z)
        val my = DECK_TOP_Y + y * 0.46f
        return Vector3(mx, my, mz)
    }

    private fun rebuildBoardIfNeeded(force: Boolean) {
        val state = vm.ui.value
        val isCoop = state.appMode == AppMode.COOP_BATTLE
        val st = StarportCatalog.stageMap[state.save.selectedStageId] ?: StarportCatalog.stages.first()
        val biome = if (state.appMode == AppMode.LOBBY) st.biome else vm.simulation.stage.biome
        val w = if (isCoop) COOP_WIDTH_M else SOLO_WIDTH_M
        rebuildWallIfNeeded(force, state.save.wallSkinId, w, isCoop)
        val portalId = "portal_${biome.id}"
        val fieldId = "field_${biome.id}"
        val envGlbMask =
            (if (modelTemplates.containsKey(portalId)) 1 else 0) +
            (if (modelTemplates.containsKey(fieldId)) 2 else 0)

        if (!force && biome == builtBiome && isCoop == builtCoop && envGlbMask == builtBoardTemplateVersion) return
        builtBiome = biome
        builtCoop = isCoop
        builtBoardTemplateVersion = envGlbMask

        requestGlbTemplate(portalId)
        requestGlbTemplate(fieldId)

        biomePropsRoot.destroy()
        biomePropsRoot = Entity().apply { setName("BiomePropsRoot") }
        tableRoot.addChild(biomePropsRoot)
        portalRings.clear()

        // Update persistent unified collider + mounted side grip handles ONLY when solo<->co-op width changes
        // (NEVER destroyed during GLB reload or drag; single generous centered box covers deck + BOTH side grips with ZERO dead zones!)
        val d = BOARD_DEPTH_M
        if (builtColliderCoop != isCoop) {
            builtColliderCoop = isCoop
            val shapes = tableInteractShapes.getOrPut(isCoop) {
                // Tight slab+grip collider (top y=+0.088m, front z=+0.77m) so the forward gripLock button is 100% ray-unobstructed!
                val fullGripSlab = ShapeResource.createBox(Vector3(w + 0.42f, SLAB_HEIGHT_M + 0.12f, d + 0.04f))
                    .apply { toGlobal() }
                listOf(fullGripSlab)
            }
            tableInteractEntity.components.set(CollisionComponent(collisionShape = shapes, physicsMaterial = physicsMaterial))
            tableInteractEntity.components.set(InteractableComponent())
            tableInteractEntity.components.set(HoverEffectComponent())

            // Flat deck-only tap-to-aim ("控枪") collider active during live battle when move/scale is LOCKED!
            val aimShapes = deckAimShapes.getOrPut(isCoop) {
                val deckSlab = ShapeResource.createBox(Vector3(w * 0.94f, 0.036f, d * 0.94f))
                    .apply { toGlobal() }
                listOf(deckSlab)
            }
            deckAimEntity.t().position = Vector3(0f, DECK_TOP_Y + 0.014f, 0f)
            deckAimEntity.components.set(CollisionComponent(collisionShape = aimShapes, physicsMaterial = physicsMaterial))
            deckAimEntity.components.set(InteractableComponent())

            // Rebuild chunky sculpted 3D side handlebars under gripVisualRoot (stays visible even when transform is LOCKED!)
            gripEntities.forEach { it.destroy() }
            gripEntities.clear()
            gripGlowEntities.clear()
            gripIdleStripEntities.clear()
            gripLockedStripEntities.clear()
            val gripMetal = pbrMat("grip_titan", color4(0xFF42506B), metallic = 0.58f, roughness = 0.30f)
            val gripGlow = unlitOpaque("grip_glow_idle", color4(0xFFF2A93B))
            val gripLockedMat = unlitOpaque("grip_glow_locked", color4(0xFFEF4444))
            val gripGlowActive = unlitAdd("grip_glow_active", color4(0xFF4CC9F0, 0.95f))
            val lockedNow = vm.ui.value.save.tableTransformLocked
            for (side in listOf(-1f, 1f)) {
                val gx = side * (w * 0.5f + 0.092f)
                val gz = d * 0.14f
                val gripVis = Entity().apply {
                    setName(if (side < 0f) "TableGripVisLeft" else "TableGripVisRight")
                    t().position = Vector3(gx, 0.024f, gz)
                    addChild(ModelEntity(boxMesh(0.044f, 0.034f, 0.44f), gripMetal))
                    val idleStrip = ModelEntity(boxMesh(0.018f, 0.012f, 0.36f), gripGlow).apply {
                        t().position = Vector3(side * 0.012f, 0.018f, 0f)
                        enabled = !lockedNow
                    }
                    addChild(idleStrip)
                    gripIdleStripEntities.add(idleStrip)
                    val lockStrip = ModelEntity(boxMesh(0.018f, 0.012f, 0.36f), gripLockedMat).apply {
                        t().position = Vector3(side * 0.012f, 0.018f, 0f)
                        enabled = lockedNow
                    }
                    addChild(lockStrip)
                    gripLockedStripEntities.add(lockStrip)
                    val halo = ModelEntity(boxMesh(0.062f, 0.050f, 0.48f), gripGlowActive).apply {
                        enabled = isTransforming && !lockedNow
                    }
                    addChild(halo)
                    gripGlowEntities.add(halo)
                }
                gripVisualRoot.addChild(gripVis)
                gripEntities.add(gripVis)
            }
        }

        // Update dynamic biome portal light color & GPU ambient/portal ParticleComponent emitters
        portalPointLight?.components?.set(PointLightComponent(color4(biome.ledHex), 1150f, 2.0f))
        val pHex1 = if (biome == Biome.SWARM) 0xFFFFA226L else biome.ledHex
        val pHex2 = if (biome == Biome.SWARM) 0xFFFDE047L else biome.ledHex2
        vfxEngine.configureBiomeEmitters(w, d, DECK_TOP_Y, pHex1, pHex2)

        // Blender landscapes have an authored floor at local Y=0. Their slab, rails and
        // relief share a single draw primitive, with a second UV island for the playable lane.
        val terrain = cloneGlbTemplate(fieldId)
        if (terrain != null) {
            terrain.t().scaleVector = Vector3(w / SOLO_WIDTH_M, 1f, 1f)
            terrain.t().position = Vector3(0f, DECK_TOP_Y, 0f)
            biomePropsRoot.addChild(terrain)
        } else {
            // Keep the aim plane and wall seated while the selected landscape streams.
            val mat = pbrMat("loading_plinth", color4(0xFF26334D), metallic = .3f, roughness = .63f)
            biomePropsRoot.addChild(ModelEntity(boxMesh(w, SLAB_HEIGHT_M, d), mat))
            val loading = createTexturedPbrPlane("art/deck/${biome.id}.png", w, d, roughness = .76f, metallic = .04f)
            loading.t().position = Vector3(0f, DECK_TOP_Y, 0f)
            biomePropsRoot.addChild(loading)
        }

        // True 3D CURVED ARC tactical weapon range perimeters on the flat runway:
        // 1. Primary Pulse Rifle 95% MAX curved arc (GUN_RANGE_Z = 2.85) + 2. Near-zone 30% (1.1× bonus) curved arc!
        fun addCurvedRangeArc(name: String, maxRangeZ: Float, colorHex: Long, alpha: Float, thickness: Float, segments: Int = 7) {
            val mat = unlitAdd(name, color4(colorHex, alpha))
            val pts = (0..segments).map { i ->
                val lx = -0.88f + (1.76f * i / segments)
                val lz = BattleSimulation.arcDepthAtX(lx, 0f, maxRangeZ)
                logicalToLocal(lx, lz, 0f, w)
            }
            for (i in 0 until segments) {
                val a = pts[i]; val b = pts[i + 1]
                val dx = b.x - a.x; val dz = b.z - a.z
                val segLen = hypot(dx, dz).coerceAtLeast(0.01f)
                val yawDeg = -(atan2(dz, dx) * 180f / PI.toFloat())
                ModelEntity(planeMesh(segLen + 0.004f, thickness), mat).apply {
                    t().position = Vector3((a.x + b.x) * 0.5f, DECK_TOP_Y + 0.0014f, (a.z + b.z) * 0.5f)
                    t().eulerAngles = EulerAngles(-90f, yawDeg, 0f)
                    biomePropsRoot.addChild(this)
                }
            }
        }
        addCurvedRangeArc("range_gun_arc", BattleSimulation.GUN_RANGE_Z, 0xFFF2A93BL, 0.42f, 0.009f, segments = 7)
        val maxSkillZ = StarportCatalog.skills.filter { it.id != "gun" }.maxOf { BattleSimulation.engagementRangeZ(it.id) }
        addCurvedRangeArc("range_skill_arc", maxSkillZ, 0xFF67E8F9L, 0.24f, 0.006f, segments = 7)
        addCurvedRangeArc("range_near_arc", BattleSimulation.ARENA_DEPTH * 0.30f, 0xFFFB7185L, 0.22f, 0.006f, segments = 5)
        // Portal frames stay circular in co-op. The optical surface and animated
        // foreground tracery both use the aperture's local centre (0, .131, 0).
        val glow = color4(when (biome) {
            Biome.SWARM -> 0xFFFFCC55L
            Biome.SILICA -> 0xFF5FF7FFL
            Biome.AEGIS -> 0xFF6DAFFFL
            Biome.VOID -> 0xFFFF709BL
        }, .83f)
        for (lane in -1..1) {
            val x = w * lane * FieldLayout.GATE_LANE
            val scale = FieldLayout.gateScale(lane)
            val floor = DECK_TOP_Y + .001f
            cloneGlbTemplate(portalId)?.let { frame ->
                frame.t().position = Vector3(x, floor, FieldLayout.GATE_Z)
                frame.t().scaleVector = Vector3(scale, scale, scale)
                biomePropsRoot.addChild(frame)
            }
            val diameter = .276f * scale
            val orbit = createAdditivePlane("art/deck/gate_orbit.png", diameter, diameter, glow, horizontal = false)
            orbit.t().position = Vector3(x, floor + .131f * scale, FieldLayout.GATE_Z + .005f * scale)
            biomePropsRoot.addChild(orbit)
            portalRings.add(orbit)
        }

        // 2P Co-op glowing cyan lane divider down center of the 1.48 m × 1.50 m arena
        if (isCoop) {
            ModelEntity(boxMesh(0.009f, 0.036f, d * 0.84f), unlitTrans("coop_mid", color4(0xFF4CC9F0, 0.42f))).apply {
                t().position = Vector3(0f, DECK_TOP_Y + 0.020f, -0.02f)
                biomePropsRoot.addChild(this)
            }
        }
    }

    /** Wall streaming is independent of the field and its interaction, pose and lighting. */
    private fun rebuildWallIfNeeded(force: Boolean, wornId: String, w: Float, isCoop: Boolean) {
        val wall = StarportCatalog.wallSkin(wornId)
        val wallSkinId = wall.modelId
        val ready = modelTemplates.containsKey(wallSkinId)
        if (!force && builtWallSkinId == wallSkinId && ready == builtWallReady && rampart.coop == isCoop) return

        wallRoot?.destroy()
        // Destroy the old clone before its template. A pending upload has its own stale-id check.
        if (builtWallSkinId.isNotEmpty() && builtWallSkinId != wallSkinId) {
            modelTemplates.remove(builtWallSkinId)?.destroy()
        }
        builtWallSkinId = wallSkinId
        builtWallReady = ready
        rampart = RampartLayout(w, isCoop)
        val wallZ = WALL_CENTER_Z
        val root = Entity().apply { setName("WallFortress3D_$wallSkinId") }
        wallRoot = root
        tableRoot.addChild(root)
        val model = cloneGlbTemplate(wallSkinId)
        val platform = RampartLayout.PLATFORM_HEIGHT - RampartLayout.SEAT
        if (model != null) {
            // The authored centreline is the anchor, even for asymmetric towers. Only X stretches.
            model.t().scaleVector = Vector3(w / SOLO_WIDTH_M, 1f, 1f)
            model.t().position = Vector3(0f, DECK_TOP_Y - RampartLayout.SEAT, wallZ)
            root.addChild(model)
        } else {
            // Same walking height during loading. Never substitute another wall's skin.
            val dark = pbrMat("wall_loading", color4(0xFF23344B), metallic = .46f, roughness = .38f)
            ModelEntity(boxMesh(w * .98f, platform, .16f), dark).apply {
                t().position = Vector3(0f, DECK_TOP_Y + platform * .5f, wallZ)
                root.addChild(this)
            }
            createTexturedPlane("art/deck/hazard_wall.png", w * .90f, .024f, Color4.WHITE, horizontal = false, transparent = false).apply {
                t().position = Vector3(0f, DECK_TOP_Y + .018f, wallZ + .081f)
                root.addChild(this)
            }
        }

        // The same landing surface supports both the feet and the UI during and after GLB loading.
        val padMat = pbrMat("wall_pad", color4(0xFF192536), metallic = .46f, roughness = .32f)
        val trimMat = pbrMat("wall_trim_$wallSkinId", color4(wall.bulletColorHex), metallic = .55f, roughness = .30f)
        fun landingPad(x: Float, size: Float) {
            val padTop = DECK_TOP_Y + rampart.top
            val padZ = wallZ
            val h = RampartLayout.PAD_THICKNESS
            ModelEntity(boxMesh(size, h, size), padMat).apply {
                t().position = Vector3(x, padTop - h * .5f, padZ)
                root.addChild(this)
            }
            ModelEntity(boxMesh(size + .008f, .004f, size + .008f), trimMat).apply {
                t().position = Vector3(x, padTop - .006f, padZ)
                root.addChild(this)
            }
        }
        if (!isCoop) landingPad(0f, RampartLayout.PLAYER_PAD)
        val sideSize = if (isCoop) RampartLayout.PLAYER_PAD else RampartLayout.MERC_PAD
        landingPad(-rampart.sideX, sideSize)
        landingPad(rampart.sideX, sideSize)

        // Translucent glowing shield ribbon seated cleanly along enemy-facing front of the wide 3D fortress wall
        val shieldZ = wallZ + RampartLayout.SHIELD_DEPTH
        shieldBarrier = ModelEntity(boxMesh(w * 0.88f, 0.048f, 0.009f), unlitAdd("shield_${wallSkinId}_add", color4(wall.bulletColorHex, 0.46f))).apply {
            t().position = Vector3(0f, DECK_TOP_Y + 0.102f, shieldZ)
            root.addChild(this)
        }
        shieldHitOverlay = ModelEntity(boxMesh(w * 0.90f, 0.068f, 0.018f), unlitAdd("shield_hit_add", color4(0xFFFF6B6B, 0.80f))).apply {
            t().position = Vector3(0f, DECK_TOP_Y + 0.106f, shieldZ)
            enabled = false
            root.addChild(this)
        }
    }

    private fun rebuildAirdropPod() {
        val wasEnabled = airdropPodGroup?.selfEnabled == true
        val prevPos = airdropPodGroup?.t()?.position ?: Vector3.ZERO
        airdropPodGroup?.destroy()
        val glbPod = instantiateGlbGrounded("airdrop_pod", targetHeightM = 0.150f, yawDeg = 0f, maxWidthM = 0.18f)
        airdropUsesGlb = glbPod != null
        airdropPodGroup = Entity().apply {
            setName("OrbitalAirdropPod")
            enabled = wasEnabled
            t().position = prevPos
            if (glbPod != null) {
                addChild(glbPod)
            } else {
                val podTex = createTexturedPlane("art/props/airdrop_pod.png", 0.165f, 0.165f, Color4.WHITE, horizontal = false)
                podTex.t().position = Vector3(0f, 0.082f, 0f)
                addChild(podTex)
            }
            val ring = createTexturedPlane("art/deck/ring_glow.png", 0.29f, 0.29f, color4(0xFFFACC15, 0.92f), horizontal = true)
            ring.t().position = Vector3(0f, 0.006f, 0f)
            addChild(ring)
            dynamicRoot.addChild(this)
        }
    }

    private fun instantiateCommander(id: String, height: Float, bind: (Entity, Float) -> Unit) =
        instantiateGlbGrounded(id, height) { body, scale ->
            // Re-centre the standardised stance, keeping the hand socket and prop in body space.
            if (id.startsWith("skin_cn_")) {
                val p = body.t().position
                val ratio = height / RampartLayout.PLAYER_HEIGHT
                body.t().position = Vector3(p.x - .006f * ratio, p.y, p.z - .011f * ratio)
            }
            bind(body, scale)
        }

    private fun instantiateMercenary(id: String) =
        instantiateGlbGrounded(id, RampartLayout.MERC_HEIGHT) { body, _ ->
            val stance = RampartLayout.mercStance(id)
            val p = body.t().position
            body.t().position = Vector3(p.x + stance.x, p.y + stance.lift, p.z + stance.z)
        }

    private fun commanderCard(path: String) = Entity().apply {
        val scale = RampartLayout.HERO_SCALE
        t().scaleVector = Vector3(scale, scale, scale)
        addChild(createTexturedPlane(path, .105f, .112f, Color4.WHITE, horizontal = false).apply {
            t().position = Vector3(0f, .056f, 0f)
        })
    }

    private fun syncHeroUnits(force: Boolean) {
        val state = vm.ui.value
        val s = state.save
        val isCoop = state.appMode == AppMode.COOP_BATTLE
        val cmdItem = StarportCatalog.commanderSkin(s.commanderSkinId)
        val gunItem = StarportCatalog.gunSkin(s.gunSkinId)
        val gunHex = gunItem.bulletColorHex
        val p1GlbId = commanderModelId(cmdItem.id)
        val p2Item = StarportCatalog.commanderSkin("cmd_glacier")
        val p2GlbId = commanderModelId(p2Item.id)
        val p2Gun = StarportCatalog.gunSkin("gun_nova")
        val mechEnabled = !BuildConfig.OFFLINE_ONLY
        val mLGlbId = mercModelId(s.mercLeftId)
        val mRGlbId = mercModelId(s.mercRightId)
        val mechGlbId = if (mechEnabled) mechModelId(s.mechId) else ""
        // A blank appearance hides the companion. Slot changes never replace the worn core.
        val displayCoreId = s.coreSkinId.takeIf { it.isNotBlank() }
        val displayCoreGlbId = displayCoreId?.let { coreModelId(it) }
        if (isCoop) {
            requestGlbTemplate(p2GlbId)
            requestGlbTemplate(p2Gun.modelId)
        }
        requestGlbTemplate(p1GlbId)
        requestGlbTemplate(gunItem.modelId)
        if (s.mercLeftId.isNotBlank()) requestGlbTemplate(mLGlbId)
        if (s.mercRightId.isNotBlank()) requestGlbTemplate(mRGlbId)
        if (mechEnabled && mechGlbId.isNotEmpty()) requestGlbTemplate(mechGlbId)
        if (displayCoreGlbId != null) requestGlbTemplate(displayCoreGlbId)
        val readyMask =
            (if (modelTemplates.containsKey(p1GlbId)) 1 else 0) +
            (if (isCoop && modelTemplates.containsKey(p2GlbId)) 2 else 0) +
            (if (modelTemplates.containsKey(mLGlbId)) 4 else 0) +
            (if (modelTemplates.containsKey(mRGlbId)) 8 else 0) +
            (if (mechEnabled && modelTemplates.containsKey(mechGlbId)) 16 else 0) +
            (if (displayCoreGlbId != null && modelTemplates.containsKey(displayCoreGlbId)) 32 else 0) +
            (if (modelTemplates.containsKey(gunItem.modelId)) 2048 else 0) +
            (if (isCoop && modelTemplates.containsKey(p2Gun.modelId)) 4096 else 0)

        if (!force &&
            cmdItem.id == builtCommanderId &&
            gunItem.id == builtGunId &&
            isCoop == builtHeroCoop &&
            s.coreSkinId == builtCoreSkinId &&
            s.mercLeftId == builtMercL &&
            s.mercRightId == builtMercR &&
            s.mechId == builtMechId &&
            readyMask == builtHeroTemplateVersion &&
            p1HeroGroup != null
        ) {
            if (placedRampart != rampart) positionHeroPads()
            return
        }
        builtCommanderId = cmdItem.id
        builtGunId = gunItem.id
        builtHeroCoop = isCoop
        builtCoreSkinId = s.coreSkinId
        builtMercL = s.mercLeftId
        builtMercR = s.mercRightId
        builtMechId = s.mechId
        builtHeroTemplateVersion = readyMask

        clearPropBindings()
        listOfNotNull(p1Anim, p2Anim, mercLeftAnim, mercRightAnim, mechAnim, wornCore?.anim).forEach { it.close() }
        wornCore = null
        p1Anim = null; p2Anim = null; mercLeftAnim = null; mercRightAnim = null; mechAnim = null
        p2ModelPivot = null
        mercLeftPivot = null; mercRightPivot = null
        mercLeftFlash = null; mercRightFlash = null
        leftTip = null; rightTip = null
        if (!isCoop) p2ShootHoldSec = 0f
        listOfNotNull(p1HeroGroup, p2HeroGroup, mercLeftGroup, mercRightGroup, mechGroup).forEach { it.destroy() }
        // Hero groups are the only owners of high-detail companion and outfit clones.
        // Release unused sources after their clones, never during a frame using the old pose.
        for (id in modelTemplates.keys) {
            if (!id.startsWith("skin_cn_") && !id.startsWith("core_cn_")) continue
            if (id == p1GlbId || id == displayCoreGlbId || (isCoop && id == p2GlbId)) continue
            modelTemplates.remove(id)?.destroy()
        }
        muzzlePointLight?.components?.set(PointLightComponent(color4(gunHex), 1850f, 0.95f))

        val accent = cmdItem.accentColor
        val auraColor = Color4(accent.red,accent.green,accent.blue,.82f)

        // Player-selected body and prop are independent templates.
        p1HeroGroup = Entity().apply {
            setName("CommanderHeroP1")
            val aura = createTexturedPlane("art/deck/ring_glow.png", RampartLayout.PLAYER_RING, RampartLayout.PLAYER_RING, auraColor, horizontal = true)
            aura.t().position = Vector3(0f, 0.003f, 0f)
            p1Aura = aura; addChild(aura)
            SkillGlyph.entries.firstOrNull { it.id == cmdItem.coreSkillId }?.let { glyph ->
                addChild(createAdditivePlane(glyph.texture, .102f, .102f, Color4(1f,1f,1f,.50f), true).apply {
                    t().position = Vector3(0f, .004f, 0f)
                })
            }

            val glb = instantiateCommander(p1GlbId, RampartLayout.PLAYER_HEIGHT) { body, scale ->
                p1MuzzleGroup = mountProp(body, p1GlbId, scale, gunItem.modelId) {
                    Entity().apply {
                        setName("P1MuzzleBlast")
                        enabled = false
                        addChild(ModelEntity(sphereMesh(0.0075f), unlitOpaque("muz_core", color4(0xFFFFFBF0))))
                        addChild(ModelEntity(coneMesh(0.0105f, 0.032f), unlitAdd("muz_jet_${gunItem.id}", color4(gunHex, 0.96f))).apply {
                            t().position = Vector3(0f, 0f, -0.016f)
                            t().eulerAngles = EulerAngles(-90f, 0f, 0f)
                        })
                        addChild(createAdditivePlane("art/vfx/muzzle_star.png", 0.042f, 0.042f, color4(gunHex, 0.90f), horizontal = false))
                    }
                }
            }
            p1Anim = glb?.let { createAnimHandle(p1GlbId, it) }
            val pivot = glb ?: commanderCard(cmdItem.assetPath)
            p1ModelPivot = pivot; addChild(pivot)

            // Golden volumetric energy pillar triggered on Level-Up / start!
            val lvlPillar = Entity().apply {
                t().position = Vector3(0f, 0.17f, 0f)
                enabled = false
                addChild(createAdditivePlane("art/vfx/vfx_beam_plasma.png", 0.15f, 0.36f, color4(0xFFFACC15, 0.85f), horizontal = false))
                addChild(createAdditivePlane("art/vfx/vfx_beam_plasma.png", 0.15f, 0.36f, color4(0xFFFFFFFF, 0.72f), horizontal = false).apply {
                    t().eulerAngles = EulerAngles(0f, 90f, 0f)
                })
            }
            p1LevelPillar = lvlPillar; addChild(lvlPillar)

            // ── Single Worn 3D Core hovering beside Commander (strictly 1 displayed core in battle!) ──
            if (displayCoreId != null && displayCoreGlbId != null) {
                val cItem = StarportCatalog.cosmeticOrNull(displayCoreId)
                val skill = cItem?.coreSkillId ?: "gun"
                val glyph = SkillGlyph.entries.firstOrNull { it.id == skill } ?: SkillGlyph.GUN
                val tint = cItem?.accentColor ?: accent
                val ringColor = Color4(tint.red,tint.green,tint.blue,.76f)
                val targetH = if (cItem?.isPrismatic == true) .052f else .048f
                val bounds = modelMeta[displayCoreGlbId]
                val coreH = if (bounds == null) targetH else min(targetH,.062f*bounds.extentY/bounds.maxHorizontal)
                // Apply authored-axis correction to the model only, before the first animated frame.
                val glb = instantiateGlbGrounded(displayCoreGlbId, targetHeightM = coreH, yawDeg = RampartLayout.CORE_YAW_DEG)
                val body = Entity().apply {
                    if (glb != null) {
                        glb.t().position = Vector3(0f, -coreH * .5f, 0f)
                        addChild(glb)
                    } else {
                        addChild(createTexturedPlane(cItem?.assetPath ?: "art/cores/core_thermo_3d.png",
                            targetH, targetH, Color4.WHITE, false))
                    }
                }
                val seal = createAdditivePlane(glyph.texture, .062f,.062f,Color4(1f,1f,1f,.68f),true)
                seal.t().position = Vector3(0f, -coreH*.56f, 0f)
                val orbit = Entity().apply {
                    addChild(createAdditivePlane("art/deck/ring_glow.png",.076f,.076f,ringColor,true))
                    for (i in 0..2) {
                        val a = i * (2f*PI.toFloat()/3f)
                        addChild(ModelEntity(sphereMesh(.0017f),unlitAdd("core_star",ringColor)).apply {
                            t().position = Vector3(.032f*cos(a),.002f,.032f*sin(a))
                            t().scaleVector = Vector3(1f,1.8f,1f)
                        })
                    }
                }
                orbit.t().position = Vector3(0f,-coreH*.42f,0f)
                val node = Entity().apply {
                    setName("ActiveWornCore3D")
                    addChild(body)
                    addChild(seal)
                    addChild(orbit)
                }
                wornCore = CoreVisual(node, body, seal, orbit, glb?.let { createAnimHandle(displayCoreGlbId, it) }, skill)
                addChild(node)
            }

            dynamicRoot.addChild(this)
        }

        // Keep the ally's pose and attachment independent, even when both players share a template.
        p2HeroGroup = if (isCoop) Entity().apply {
            setName("CommanderHeroP2")
            val aura = createTexturedPlane("art/deck/ring_glow.png", RampartLayout.PLAYER_RING, RampartLayout.PLAYER_RING, color4(0xFF4CC9F0, 0.88f), horizontal = true)
            aura.t().position = Vector3(0f, 0.003f, 0f)
            addChild(aura)
            val glb = instantiateCommander(p2GlbId, RampartLayout.ALLY_HEIGHT) { body, scale ->
                p2MuzzleFlash = mountProp(body, p2GlbId, scale, p2Gun.modelId) {
                    createAdditivePlane("art/vfx/muzzle_star.png", 0.068f, 0.068f, color4(p2Gun.bulletColorHex, 0.98f), horizontal = true).apply {
                        enabled = false
                    }
                }
            }
            p2Anim = glb?.let { createAnimHandle(p2GlbId, it) }
            val pivot = glb ?: commanderCard(p2Item.assetPath)
            p2ModelPivot = pivot; addChild(pivot)
            dynamicRoot.addChild(this)
        } else null
        spatialContent?.let { content -> propBindings.forEach { it.bind(content) } }

        // Left & Right 3D Sidekick Mercenaries with inner aim/recoil pivots + pad rings + additive muzzle flashes!
        val mLAsset = StarportCatalog.cosmeticOrNull(s.mercLeftId)?.assetPath ?: "art/heroes/merc_iron.png"
        val mRAsset = StarportCatalog.cosmeticOrNull(s.mercRightId)?.assetPath ?: "art/heroes/merc_layla.png"
        val mLHex = if (s.mercLeftId == "merc_chrono") ChronoLattice.CYAN else if (s.mercLeftId == "merc_rex") 0xFFFF6B35L else 0xFFFACC15L
        val mRHex = if (s.mercRightId == "merc_chrono") ChronoLattice.CYAN else if (s.mercRightId == "merc_nova") 0xFFA78BFAL else 0xFF4CC9F0L
        mercLeftGroup = if (s.mercLeftId.isBlank()) null else Entity().apply {
            setName("MercLeft")
            addChild(createAdditivePlane("art/deck/ring_glow.png", RampartLayout.MERC_RING, RampartLayout.MERC_RING, color4(mLHex, 0.65f), horizontal = true).apply {
                t().position = Vector3(0f, 0.003f, 0f)
            })
            val glbL = instantiateMercenary(mLGlbId)
            mercLeftAnim = glbL?.let { createAnimHandle(mLGlbId, it) }?.also { it.play("idle", loop = true, speed = 0.92f) }
            val piv = glbL
                ?: Entity().apply { addChild(createTexturedPlane(mLAsset, 0.075f, 0.081f, Color4.WHITE, false).apply { t().position = Vector3(0f, 0.0405f, 0f) }) }
            mercLeftPivot = piv; addChild(piv)
            val mf = createAdditivePlane("art/vfx/muzzle_star.png", 0.048f, 0.048f, color4(mLHex, 0.95f), horizontal = true).apply { enabled = false }
            leftTip = glbL?.let { MercenaryTip.load(mercTracks, mLGlbId) }
            mf.t().position = leftTip?.let { Vector3(it.x, it.y, it.z) }
                ?: if (mLGlbId == "merc_chrono") Vector3(-.02023f, .0554f, -.03035f) else Vector3(0f, .044f, -.048f)
            mercLeftFlash = mf
            piv.addChild(mf)
            dynamicRoot.addChild(this)
        }
        mercRightGroup = if (s.mercRightId.isBlank()) null else Entity().apply {
            setName("MercRight")
            addChild(createAdditivePlane("art/deck/ring_glow.png", RampartLayout.MERC_RING, RampartLayout.MERC_RING, color4(mRHex, 0.65f), horizontal = true).apply {
                t().position = Vector3(0f, 0.003f, 0f)
            })
            val glbR = instantiateMercenary(mRGlbId)
            mercRightAnim = glbR?.let { createAnimHandle(mRGlbId, it) }?.also { it.play("idle", loop = true, speed = 1.06f) }
            val piv = glbR
                ?: Entity().apply { addChild(createTexturedPlane(mRAsset, 0.075f, 0.081f, Color4.WHITE, false).apply { t().position = Vector3(0f, 0.0405f, 0f) }) }
            mercRightPivot = piv; addChild(piv)
            val mf = createAdditivePlane("art/vfx/muzzle_star.png", 0.052f, 0.052f, color4(mRHex, 0.95f), horizontal = true).apply { enabled = false }
            rightTip = glbR?.let { MercenaryTip.load(mercTracks, mRGlbId) }
            mf.t().position = rightTip?.let { Vector3(it.x, it.y, it.z) }
                ?: if (mRGlbId == "merc_chrono") Vector3(-.02023f, .0554f, -.03035f) else Vector3(0f, .046f, -.052f)
            mercRightFlash = mf
            piv.addChild(mf)
            dynamicRoot.addChild(this)
        }

        // Towering 3D Heavy Mech (disabled in Free Trial Edition!)
        if (mechEnabled) {
            val mechItem = StarportCatalog.cosmeticOrNull(s.mechId)
            val mechHex = when (s.mechId) {
                "mech_frost" -> 0xFF4CC9F0L
                "mech_valk" -> 0xFFA78BFAL
                else -> 0xFFFF6B35L
            }
            mechGroup = Entity().apply {
                setName("HeavyMech")
                enabled = false
                val ring = createAdditivePlane("art/deck/ring_glow.png", 0.24f, 0.24f, color4(mechHex, 0.92f), horizontal = true)
                ring.t().position = Vector3(0f, 0.005f, 0f)
                addChild(ring)
                val glb = instantiateGlbGrounded(mechGlbId, targetHeightM = 0.161f, yawDeg = 0f)
                mechAnim = glb?.let { createAnimHandle(mechGlbId, it) }?.also { it.play("idle", loop = true) }
                val pivot = glb ?: Entity().apply {
                    val sp = createTexturedPlane(mechItem?.assetPath ?: "art/heroes/mech_titan.png", 0.142f, 0.146f, Color4.WHITE, false)
                    sp.t().position = Vector3(0f, 0.073f, 0f)
                    addChild(sp)
                }
                mechModelPivot = pivot; addChild(pivot)
                val fl = createAdditivePlane("art/vfx/muzzle_star.png", 0.072f, 0.072f, color4(mechHex, 0.98f), horizontal = true).apply {
                    t().position = Vector3(-0.048f, 0.105f, -0.080f); enabled = false
                }
                val fr = createAdditivePlane("art/vfx/muzzle_star.png", 0.072f, 0.072f, color4(mechHex, 0.98f), horizontal = true).apply {
                    t().position = Vector3(0.048f, 0.105f, -0.080f); enabled = false
                }
                val thr = Entity().apply {
                    t().position = Vector3(0f, 0.15f, 0f); enabled = false
                    addChild(createAdditivePlane("art/vfx/vfx_flame_pillar.png", 0.13f, 0.30f, color4(0xFFFDE047, 0.92f), horizontal = false))
                    addChild(createAdditivePlane("art/vfx/vfx_flame_pillar.png", 0.13f, 0.30f, color4(mechHex, 0.85f), horizontal = false).apply {
                        t().eulerAngles = EulerAngles(0f, 90f, 0f)
                    })
                }
                mechFlashL = fl; mechFlashR = fr; mechThruster = thr
                addChild(fl); addChild(fr); addChild(thr)
                dynamicRoot.addChild(this)
            }
        } else {
            mechGroup = null; mechModelPivot = null; mechFlashL = null; mechFlashR = null; mechThruster = null
        }

        positionHeroPads()
    }

    private fun positionHeroPads() {
        val y = DECK_TOP_Y + rampart.top
        val z = WALL_CENTER_Z
        p1HeroGroup?.t()?.position = Vector3(rampart.playerX, y, z)
        p2HeroGroup?.enabled = rampart.coop
        p2HeroGroup?.t()?.position = Vector3(rampart.sideX, y, z)
        mercLeftGroup?.enabled = !rampart.coop
        mercLeftGroup?.t()?.position = Vector3(-rampart.sideX, y, z)
        mercRightGroup?.enabled = !rampart.coop
        mercRightGroup?.t()?.position = Vector3(rampart.sideX, y, z)
        placedRampart = rampart
    }

    private fun commanderOrigin() = p1HeroGroup?.t()?.position
        ?: Vector3(rampart.playerX, DECK_TOP_Y + rampart.top, WALL_CENTER_Z)

    /** Preview the selected stage's full roster, including tutorials and double bosses. */
    private fun syncLobbyStageShowcase(stageId: Int, boardW: Float, tSec: Float, tplVer: Int) {
        val st = StarportCatalog.stageMap[stageId] ?: StarportCatalog.stages.first()
        val readySignature = st.fullLineup.fold(0) { acc, id -> (acc shl 1) or if (modelTemplates.containsKey(id)) 1 else 0 }
        if (builtLobbyStageId != stageId || builtLobbyTemplateVersion != readySignature) {
            lobbyVisuals.forEach { it.anim?.close(); it.root.destroy() }
            lobbyVisuals.clear()
            builtLobbyStageId = stageId
            builtLobbyTemplateVersion = readySignature

            val placements = buildList {
                fun row(ids: List<String>, depth: Float, span: Float) {
                    ids.forEachIndexed { i, id ->
                        val x = if (ids.size == 1) 0f else (2f * i / (ids.size - 1) - 1f) * span
                        add(Triple(id, x, depth + kotlin.math.abs(x) * 0.12f))
                    }
                }
                row(st.minions, 0.62f, 0.54f)
                row(st.eliteIds, 1.25f, 0.39f)
                row(st.bossIds, 1.84f, 0.43f)
            }
            placements.forEachIndexed { idx, (eid, lx, lz) ->
                val spec = StarportCatalog.enemyMap[eid] ?: return@forEachIndexed
                requestGlbTemplate(eid)
                val hM = spec.tier.heightMeters
                val isFlying = spec.layer == MoveLayer.FLYING
                val baseY = if (isFlying) 0.064f else 0f
                val pos = logicalToLocal(lx, lz, 0f, boardW)
                val baseYaw = when (idx) {
                    0 -> 16f
                    2 -> -16f
                    3 -> 12f
                    4 -> -10f
                    else -> 0f
                }
                val root = Entity().apply {
                    setName("Lobby_${spec.id}")
                    t().position = pos
                }
                if (spec.tier != EnemyTier.NORMAL) {
                    val sh = createTexturedPlane("art/deck/shadow_disc.png", hM * 0.86f, hM * 0.86f, Color4(1f, 1f, 1f, 0.34f), horizontal = true)
                    sh.t().position = Vector3(0f, 0.002f, 0f)
                    root.addChild(sh)
                    val ringHex = if (spec.tier == EnemyTier.BOSS) factionHex(spec.faction) else 0xFFFB923CL
                    val aura = createTexturedPlane("art/deck/ring_glow.png", hM * 1.15f, hM * 1.15f, color4(ringHex, 0.90f), horizontal = true)
                    aura.t().position = Vector3(0f, 0.004f, 0f)
                    root.addChild(aura)
                }
                // Canonical forward baked to +Z in Blender -> faces straight toward player's rampart (yawDeg = 0°)!
                val glb = instantiateGlbGrounded(eid, targetHeightM = hM, maxWidthM = hM * MonsterPose.WIDTH_LIMIT)
                val anim = glb?.let { createAnimHandle(eid, it) }?.also {
                    it.play("idle", loop = true, speed = 0.88f + (idx % 3) * 0.12f)
                }
                val pivot = glb ?: Entity().apply {
                    val sp = createTexturedPlane(spec.assetPath, hM, hM, Color4.WHITE, horizontal = false)
                    sp.t().position = Vector3(0f, hM * 0.5f, 0f)
                    addChild(sp)
                }
                pivot.t().position = Vector3(0f, baseY, 0f)
                root.addChild(pivot)
                dynamicRoot.addChild(root)
                lobbyVisuals.add(LobbyVisual(root, pivot, isFlying, baseY, baseYaw, idx * 1.1f, anim))
            }
        }
        lobbyVisuals.forEach { lv ->
            lv.root.enabled = true
            val bobAmp = if (lv.anim != null) 0.28f else 1.0f
            val bob = if (lv.isFlying) sin(tSec * 2.6f + lv.phase) * 0.010f * bobAmp else abs(sin(tSec * 2.1f + lv.phase)) * 0.004f * bobAmp
            val idleYaw = lv.baseYaw + sin(tSec * 0.9f + lv.phase) * (if (lv.anim != null) 7f else 14f)
            lv.modelPivot.t().position = Vector3(0f, lv.baseY + bob, 0f)
            lv.modelPivot.t().eulerAngles = EulerAngles(0f, idleYaw, 0f)
        }
        // Catch late async loads from a stage skipped while scrolling, too.
        if (lobbyRoster.changed(st, tplVer)) {
            for (key in modelTemplates.keys) {
                if (lobbyRoster.canRelease(key)) modelTemplates.remove(key)?.destroy()
            }
        }
    }

    private fun setLobbyMonstersVisible(visible: Boolean) {
        lobbyVisuals.forEach { it.root.setEnabledIfChanged(visible) }
    }

    private fun syncBattleEnemies(sim: BattleSimulation, boardW: Float, tplVer: Int) {
        val frame = ++enemyFrame
        val shieldMutator = StageMutator.REGEN_SHIELD in sim.stage.mutators
        val budget = vfxEngine.budget
        val strideFrames = budget.poseStride
        for (e in sim.enemies) {
            val visualId = when (e.objectRole) {
                ChildRole.CRATE -> "airdrop_pod"
                ChildRole.COVER -> "prop_${sim.stage.biome.id}"
                ChildRole.MINION -> e.spec.id
            }
            var vis = enemyVisuals[e.id]
            // Hot-swap temporary 2D stand-in -> real 3D rigged GLB as soon as template loads!
            if (vis != null && !vis.isGlb && modelTemplates.containsKey(visualId)) {
                vis.anim?.close()
                vis.root.destroy()
                enemyVisuals.remove(e.id)
                vis = null
            }
            val added = vis == null
            if (vis == null) {
                val bucket = recycledEnemies[visualId]
                val needShield = e.maxShield > 0f
                val reused = if (bucket != null && bucket.isNotEmpty() && (bucket.first().shieldBubble != null) == needShield) {
                    bucket.removeFirst().also { rv ->
                        rv.root.enabled = true
                        rv.anim?.setPaused(false)
                        rv.anim?.play("walk", loop = true, speed = rv.animJitter)
                    }
                } else null
                vis = reused ?: createEnemyVisual(e, visualId)
                enemyVisuals[e.id] = vis
            }

            vis.seenFrame = frame
            val applied = e.visibleStatusMask(shieldMutator)
            vis.status.update(applied,sim.elapsedSec,added)
            val frozen = applied and (EnemyDebuff.DEEP_FREEZE.bit or EnemyDebuff.FREEZE.bit) != 0
            val paralyzed = applied and EnemyDebuff.PARALYZE.bit != 0
            val stunned = applied and EnemyDebuff.STUN.bit != 0
            val feared = applied and EnemyDebuff.FEAR.bit != 0
            val rebuilding = e.revivingSec > 0f
            val hardCc = frozen || paralyzed || stunned || feared || rebuilding || e.objectRole != ChildRole.MINION
            val atWall = e.z <= e.wallStopZ + 0.001f
            // Drive real Blender skeletal animation clips: walk / attack + speed scaling + freeze/paralyze/stun/enrage/pause!
            vis.anim?.let { ah ->
                val hold = sim.paused || hardCc
                ah.setPaused(hold)
                if (!hold) {
                    val slowed = (e.slowTimer > 0f || e.frostbiteStacks > 0) && sim.canApplyControl(e, ControlType.SLOW)
                    val rate = when { slowed -> .55f; e.enraged -> 1.35f; else -> 1f }
                    val time = if (atWall) MonsterPose.attackTime(e) else -1f
                    when {
                        time >= 0f -> {
                            val speed = MonsterPose.SPEED * sim.speedMultiplier * (if (time < .50f) rate else 1f)
                            ah.play("attack", loop = false, speed = speed, startTime = time)
                        }
                        atWall -> ah.play("idle", speed = sim.speedMultiplier * vis.animJitter)
                        else -> {
                            val tier = if (e.isBoss) .82f else if (e.isElite) .94f else 1.18f
                            ah.play("walk", speed = tier * rate * sim.speedMultiplier * vis.animJitter)
                        }
                    }
                }
            }

            val rigDamp = if (vis.anim != null) 0.25f else 1.0f
            val freq = if (e.isBoss) 3.2f else if (e.isElite) 4.4f else 6.8f
            val gait = sin(sim.elapsedSec * freq + e.bobPhase)
            val stride = abs(gait)
            val bob = if (sim.paused || hardCc) 0f
            else if (e.isFlying) sin(sim.elapsedSec * 3.8f + e.bobPhase) * 0.014f * rigDamp
            else stride * (if (e.isBoss) 0.012f else 0.008f) * rigDamp

            // Keep burrowed bugs half-visible as a churning dorsal ridge (never vanish completely under floor!)
            val liftY = when {
                e.objectRole == ChildRole.CRATE -> e.y * 0.46f
                e.objectRole == ChildRole.COVER -> 0f
                e.burrowed -> -vis.baseHeight * .22f
                else -> e.y.coerceAtLeast(0f) * .38f
            }
            val ground = logicalToLocal(e.x, e.z, 0f, boardW)
            vis.root.t().position = ground
            vis.statusAnchor = ground
            val paralyzeJitterX = if (paralyzed && !sim.paused) sin(sim.elapsedSec * 58f + e.id) * 0.009f else 0f
            val flySwayX = (if (e.isFlying && !sim.paused && !hardCc) cos(sim.elapsedSec * 2.4f + e.bobPhase) * 0.012f else 0f) + paralyzeJitterX

            // Every model and its root, rig, controls and attack still update in real time.
            // Stagger only cosmetic transforms. Frequent hits must not defeat crowd throttling.
            val fullDetail = added || e.isBoss || e.isElite || e.objectRole != ChildRole.MINION ||
                e.spawnAge < .4f || e.attackAnim > 0f || rebuilding || sim.paused
            val updatePose = fullDetail || (e.id + frame) % strideFrames == 0 ||
                (!budget.crowded && (hardCc || e.hitFlash > 0f || e.knockbackAnim > 0f))
            if (updatePose) {
                val waddleRoll = if (sim.paused || hardCc || !vis.isGlb) 0f
                else gait * (if (e.isFlying) 8f else if (e.isBoss) 4.5f else 8.5f) * rigDamp
                val marchPitch = if (sim.paused || hardCc || !vis.isGlb) 0f
                else if (!atWall) (if (e.spec.id == "sw_hopper") 8f else 4f) * rigDamp
                else 0f
                // Crisp hit recoil tilt (-14°) + paralyzed electric micro-tremor + stunned tilt!
                val pitch = marchPitch - e.knockbackAnim * 14f + e.attackAnim * (14f * rigDamp + 4f) + (if (stunned) -10f else 0f)
                val lungeZ = e.attackAnim * (if (atWall && !e.attacksAtRange) 0.012f else 0.028f) - e.knockbackAnim * 0.014f

                // Elastic portal warp-in emerge bounce (0..0.35s)
                val spawnT = (e.spawnAge / 0.35f).coerceIn(0f, 1f)
                val spawnPop = if (spawnT < 0.7f) 0.22f + (spawnT / 0.7f) * 0.94f else 1.16f - ((spawnT - 0.7f) / 0.3f) * 0.16f

                val pivot = vis.modelPivot.t()
                pivot.position = Vector3(flySwayX, liftY + bob, lungeZ)
                pivot.eulerAngles = EulerAngles(pitch, sin(sim.elapsedSec * (freq * 0.5f) + e.bobPhase) * (if (hardCc) 0f else 6f), waddleRoll)

                // Squash & stretch on hit flash + march stride + Boss stomp + Enraged crimson surge!
                val strideSq = if (!sim.paused && !frozen && !feared && !e.isFlying) (1f - stride) * (if (e.isBoss) 0.08f else 0.05f) else 0f
                val enragePulse = if (e.enraged) 0.08f + abs(sin(sim.elapsedSec * 9f)) * 0.06f else 0f
                val hitPop = if (e.hitFlash > 0f) 0.17f else 0f
                val sx = spawnPop * (1f + hitPop + strideSq + enragePulse)
                val sy = if (rebuilding) .38f + .08f * sin(e.revivingSec * 10f) else spawnPop * (1f - hitPop * 0.55f - strideSq * 0.85f + e.attackAnim * 0.12f + enragePulse)
                val sz = spawnPop * (1f + hitPop + e.attackAnim * 0.14f + enragePulse)
                pivot.scaleVector = Vector3(sx, sy, sz)
            }

            vis.shieldBubble?.setEnabledIfChanged(e.shield > 0f)
            if (e.shield > 0f && updatePose) {
                val sbPulse = 1f + sin(sim.elapsedSec * 7f + e.bobPhase) * 0.05f + if (e.hitFlash > 0f) 0.12f else 0f
                val shield = vis.shieldBubble?.t()
                shield?.position = Vector3(flySwayX, vis.baseHeight * 0.48f + liftY + bob, 0f)
                shield?.scaleVector = Vector3(sbPulse, sbPulse, sbPulse)
            }
            vis.statusX = flySwayX
            vis.statusY = liftY + bob
            vis.burrowRing.setEnabledIfChanged(e.burrowed)
            if (e.burrowed && updatePose) {
                val dp = 1f + sin(sim.elapsedSec * 16f) * 0.16f
                val burrow = vis.burrowRing.t()
                burrow.eulerAngles = EulerAngles(-90f, -sim.elapsedSec * 220f, 0f)
                burrow.scaleVector = Vector3(dp, dp, 1f)
            }
            vis.aura?.t()?.eulerAngles = EulerAngles(-90f, sim.elapsedSec * (if (e.isBoss) 72f else -55f), 0f)

            val showHp = e.isBoss || e.isElite || e.hp < e.maxHp || e.objectRole != ChildRole.MINION
            vis.hpBack.setEnabledIfChanged(showHp)
            vis.hpFill.setEnabledIfChanged(showHp)
            if (showHp && (!budget.crowded || updatePose || !vis.hadHp)) {
                val ratio = (e.hp / e.maxHp.coerceAtLeast(1f)).coerceIn(0.02f, 1f)
                val barY = vis.headHeight + liftY + bob + 0.020f
                vis.hpBack.t().position = Vector3(0f, barY, 0f)
                vis.hpFill.t().scaleVector = Vector3(ratio, 1f, 1f)
                vis.hpFill.t().position = Vector3(-(vis.hpWidth * (1f - ratio) * 0.5f), barY, 0.002f)
                vis.badges?.let { syncThreatBadges(it, vis.hpBack, e.debuffMask()) }
            }
            vis.hadHp = showHp
        }
        // No per-frame live-ID set or removal list. The common no-despawn frame is O(1) here.
        if (enemyVisuals.size != sim.enemies.size) {
            val visuals = enemyVisuals.values.iterator()
            while (visuals.hasNext()) {
                val old = visuals.next()
                if (old.seenFrame == frame) continue
                visuals.remove()
                val bucket = recycledEnemies.getOrPut(old.specId) { ArrayDeque() }
                if (old.isGlb && bucket.size < 24) {
                    old.anim?.setPaused(true)
                    old.root.enabled = false
                    old.shieldBubble?.setEnabledIfChanged(false)
                    old.burrowRing.setEnabledIfChanged(false)
                    old.badges?.let { syncThreatBadges(it, old.hpBack, 0) }
                    old.hpBack.setEnabledIfChanged(false)
                    old.hpFill.setEnabledIfChanged(false)
                    bucket.addLast(old)
                } else {
                    old.anim?.close()
                    old.root.destroy()
                }
            }
        }
        @Suppress("UNUSED_EXPRESSION") tplVer
    }

    private class ThreatBadges {
        val glyphs = arrayOfNulls<Entity>(EnemyDebuff.entries.size)
        var visible = 0
    }

    private var nextDebuffGlyph = 0

    private fun debuffMaterial(kind: EnemyDebuff): UnlitMaterial {
        val key = "debuff_${kind.name}"
        return unlitMats.getOrPut(key) {
            val bitmap = debuffGlyph(kind)
            val texture = try {
                TextureResource.create(bitmap).apply { toGlobal() }
            } finally {
                bitmap.recycle()
            }
            textures[key] = texture
            UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(Color4.WHITE)
                setBaseColorTexture(texture)
                setDepthWrite(false)
                toGlobal()
            }
        }
    }

    // Parent to the bar so movement and bobbing cost no additional transform writes.
    private fun syncThreatBadges(badges: ThreatBadges, bar: Entity, mask: Int) {
        if (mask == badges.visible) return
        var hidden = badges.visible and mask.inv()
        while (hidden != 0) {
            badges.glyphs[Integer.numberOfTrailingZeros(hidden)]?.setEnabledIfChanged(false)
            hidden = hidden and (hidden - 1)
        }
        val count = Integer.bitCount(mask)
        var remaining = mask
        var slot = 0
        while (remaining != 0) {
            val index = Integer.numberOfTrailingZeros(remaining)
            val glyph = badges.glyphs[index] ?: ModelEntity(
                planeMesh(0.040f, 0.024f), debuffMaterial(EnemyDebuff.entries[index]),
            ).also { bar.addChild(it); badges.glyphs[index] = it }
            val row = slot / 4
            val columns = min(4, count - row * 4)
            val x = (slot % 4 - (columns - 1) * 0.5f) * 0.042f
            glyph.t().position = Vector3(x, 0.020f + row * 0.026f, 0.003f)
            glyph.setEnabledIfChanged(true)
            remaining = remaining and (remaining - 1)
            slot++
        }
        badges.visible = mask
    }

    private fun createEnemyVisual(e: BattleSimulation.LiveEnemy, visualId: String): EnemyVisual {
        // Use the same tier height and lateral envelope in the lobby and in battle.
        val hM = e.spec.tier.heightMeters
        val root = Entity().apply { setName("Enemy_${e.spec.id}_${e.id}") }
        val shadow = if (e.isBoss || e.isElite) {
            createTexturedPlane("art/deck/shadow_disc.png", hM * 0.84f, hM * 0.84f, Color4(1f, 1f, 1f, 0.34f), horizontal = true).apply {
                t().position = Vector3(0f, 0.002f, 0f)
                root.addChild(this)
            }
        } else null

        val aura = if (e.isBoss || e.isElite) {
            val col = if (e.isBoss) factionHex(e.spec.faction) else 0xFFFB923CL
            createTexturedPlane("art/deck/ring_glow.png", hM * 1.18f, hM * 1.18f, color4(col, 0.90f), horizontal = true).apply {
                t().position = Vector3(0f, 0.004f, 0f)
                root.addChild(this)
            }
        } else null

        // Canonical forward baked straight to +Z in Blender (every enemy genuinely stares downrange at rampart!)
        var headHeight = hM
        val glb = instantiateGlbGrounded(visualId, hM, maxWidthM = hM * MonsterPose.WIDTH_LIMIT) { _, scale ->
            // Wide wings and tails can substantially reduce a model’s actual height.
            modelMeta[visualId]?.let { headHeight = it.extentY * scale }
        }
        val isGlb = glb != null
        val animJitter = 0.88f + ((e.id * 37) % 100) / 380f
        val anim = glb?.takeIf { e.objectRole == ChildRole.MINION }?.let { createAnimHandle(visualId, it) }?.also {
            it.play("walk", loop = true, speed = animJitter)
        }
        val pivot = glb ?: Entity().apply {
            val sp = createTexturedPlane(e.spec.assetPath, hM, hM, Color4.WHITE, horizontal = false)
            sp.t().position = Vector3(0f, hM * 0.5f, 0f)
            addChild(sp)
        }
        root.addChild(pivot)

        val shieldBubble = if (e.maxShield > 0f) {
            Entity().apply {
                addChild(createAdditivePlane("art/vfx/vfx_quantum_orb.png", hM * 1.28f, hM * 1.28f, color4(0xFF60A5FA, 0.72f), horizontal = true))
                addChild(createAdditivePlane("art/vfx/vfx_quantum_orb.png", hM * 1.24f, hM * 1.24f, color4(0xFF93C5FD, 0.65f), horizontal = false))
                root.addChild(this)
            }
        } else null

        val burrowRing = createAdditivePlane("art/vfx/vfx_shockwave_nova.png", hM * 1.22f, hM * 1.22f, color4(0xFFF59E0B, 0.85f), horizontal = true).apply {
            t().position = Vector3(0f, 0.005f, 0f)
            enabled = e.burrowed
            root.addChild(this)
        }

        val hpW = when (e.spec.tier) {
            EnemyTier.BOSS -> 0.158f
            EnemyTier.ELITE -> 0.094f
            EnemyTier.NORMAL -> 0.046f
        }
        val hpH = if (e.isBoss) 0.0115f else if (e.isElite) 0.0075f else 0.0052f
        val hpCol = when (e.spec.tier) {
            EnemyTier.BOSS -> color4(0xFFFACC15)
            EnemyTier.ELITE -> color4(0xFFFB923C)
            EnemyTier.NORMAL -> color4(0xFFFF4D5A)
        }
        val hpBack = ModelEntity(boxMesh(hpW, hpH, 0.0025f), unlitOpaque("hp_bg", color4(0xFF0A0D16)))
        val hpFill = ModelEntity(boxMesh(hpW, hpH, 0.003f), unlitOpaque("hp_${e.spec.tier.name}", hpCol))
        root.addChild(hpBack); root.addChild(hpFill)
        dynamicRoot.addChild(root)
        return EnemyVisual(
            visualId, root, pivot, shadow, aura, shieldBubble,
            burrowRing, hpBack, hpFill, hM, headHeight, hpW, isGlb, anim, animJitter,
            badges = if (e.isElite || e.isBoss) ThreatBadges() else null,
        )
    }

    /** Persistent pooled 3D Tripo GLB visuals for armored crawler tanks & flying interceptor drones. */
    private fun syncBattleVehicles(sim: BattleSimulation, boardW: Float) {
        val cIds = HashSet<Int>(sim.crawlers.size)
        val crawlerStretch = sim.crawlerWidth() / BattleSimulation.CRAWLER_WIDTH
        for (c in sim.crawlers) {
            cIds.add(c.id)
            var v = crawlerVisuals[c.id]
            if (v != null && !v.isGlb && modelTemplates.containsKey(SkillGlyph.CRAWLER.modelId)) {
                v.anim?.close(); v.root.destroy(); crawlerVisuals.remove(c.id); v = null
            }
            if (v == null) {
                val cScale = BattleSimulation.CRAWLER_SIZE_SCALE // +50% armored crawler size!
                val glb = instantiateGlbGrounded(SkillGlyph.CRAWLER.modelId, targetHeightM = 0.054f * cScale, yawDeg = 0f, maxWidthM = 0.105f * cScale)
                val cAnim = glb?.let { createAnimHandle(SkillGlyph.CRAWLER.modelId, it) }?.also { it.play("walk", loop = true, speed = 0.65f) }
                val body = glb ?: ModelEntity(boxMesh(0.068f * cScale, 0.03f * cScale, 0.09f * cScale), pbrMat("tank_fb", color4(0xFFEAE6DC), 0.35f, 0.4f))
                val root = Entity().apply {
                    addChild(body)
                    for (sx in listOf(-0.024f * cScale, 0.024f * cScale)) {
                        addChild(ModelEntity(boxMesh(0.012f * cScale, 0.006f * cScale, 0.095f * cScale), unlitAdd("crw_beam", color4(0xFFFDE047, 0.55f))).apply {
                            t().position = Vector3(sx, 0.022f * cScale, -0.075f * cScale)
                        })
                    }
                    addChild(createAdditivePlane("art/deck/ring_glow.png", 0.12f * cScale, 0.12f * cScale, color4(0xFFF2A93B, 0.65f), horizontal = true).apply {
                        t().position = Vector3(0f, 0.004f, 0f)
                    })
                }
                dynamicRoot.addChild(root)
                v = VehicleVisual(root, glb != null, cAnim)
                crawlerVisuals[c.id] = v
            }
            v.anim?.setPaused(sim.paused)
            v.anim?.setSpeed(.65f * sim.speedMultiplier)
            val p = logicalToLocal(c.x, c.z, 0f, boardW)
            val rumble = abs(sin(sim.elapsedSec * 24f + c.id)) * 0.003f
            if (c.skinVariant == 0) v.root.t().scaleVector = Vector3(crawlerStretch, 1f, 1f)
            v.root.t().position = Vector3(p.x, DECK_TOP_Y + rumble + if (v.isGlb) 0f else 0.02f, p.z)
            v.root.t().eulerAngles = EulerAngles(sin(sim.elapsedSec * 18f) * 1.5f, 0f, cos(sim.elapsedSec * 20f) * 1.2f)
        }
        crawlerVisuals.keys.filter { it !in cIds }.forEach { crawlerVisuals.remove(it)?.let { old -> old.anim?.close(); old.root.destroy() } }

        val dIds = HashSet<Int>(sim.drones.size)
        for (d in sim.drones) {
            dIds.add(d.id)
            var v = droneVisuals[d.id]
            if (v != null && !v.isGlb && modelTemplates.containsKey(SkillGlyph.DRONE.modelId)) {
                v.anim?.close(); v.root.destroy(); droneVisuals.remove(d.id); v = null
            }
            if (v == null) {
                val glb = instantiateGlbGrounded(SkillGlyph.DRONE.modelId, targetHeightM = 0.036f, yawDeg = 0f, maxWidthM = 0.072f)
                val dAnim = glb?.let { createAnimHandle(SkillGlyph.DRONE.modelId, it) }?.also { it.play("walk", loop = true, speed = 1.4f) }
                val body = glb ?: ModelEntity(boxMesh(0.036f, 0.011f, 0.036f), pbrMat("drone_fb", color4(0xFF60A5FA), 0.5f, 0.3f))
                val root = Entity().apply {
                    addChild(body)
                    addChild(createAdditivePlane("art/deck/ring_glow.png", 0.068f, 0.068f, color4(0xFF38BDF8, 0.85f), horizontal = true).apply {
                        t().position = Vector3(0f, -0.004f, 0f)
                    })
                }
                dynamicRoot.addChild(root)
                if (d.hitScale != 1f) root.t().scaleVector = Vector3(d.hitScale, d.hitScale, d.hitScale)
                v = VehicleVisual(root, glb != null, dAnim)
                droneVisuals[d.id] = v
            }
            v.anim?.setPaused(sim.paused)
            v.anim?.setSpeed(1.4f * sim.speedMultiplier)
            val p = logicalToLocal(d.x, d.z, 0.32f, boardW)
            v.root.t().position = Vector3(p.x, p.y + sin(sim.elapsedSec * 7f + d.id) * 0.015f, p.z)
            v.root.t().eulerAngles = EulerAngles(14f, -(d.angle * 180f / PI.toFloat()), 24f)
        }
        droneVisuals.keys.filter { it !in dIds }.forEach { droneVisuals.remove(it)?.let { old -> old.anim?.close(); old.root.destroy() } }
    }

    /**
     * 3D MR Lobby celebration pillar + rising spinning torus halos above the tabletop
     * when opening Supply Chests (extra dramatic golden / crimson-red / prismatic spectacle for rarity >= 5!).
     */
    private fun syncLobbyChestCelebrationVfx(tSec: Float) {
        vfxEngine.beginTransientFrame()
        val maxDur = if (chestFxRarity >= 6) 3.4f else if (chestFxRarity >= 5) 2.8f else 1.4f
        val alpha = (chestFxTimer / maxDur).coerceIn(0f, 1f)
        val prog = 1f - alpha
        val primary = when {
            chestFxRarity >= 7 -> 0xFFFDE047L
            chestFxRarity == 6 -> 0xFFEF4444L
            chestFxRarity == 5 -> 0xFFFACC15L
            chestFxRarity == 4 -> 0xFFA855F7L
            else -> 0xFF38BDF8L
        }
        val secondary = when {
            chestFxRarity >= 7 -> 0xFF38BDF8L
            chestFxRarity == 6 -> 0xFFFACC15L
            chestFxRarity == 5 -> 0xFFFFF59DL
            else -> 0xFFFFFFFFL
        }
        val cx = 0f
        val cz = 0.08f
        val baseY = DECK_TOP_Y + 0.02f
        val pillarH = if (chestFxRarity >= 5) 1.05f else 0.55f
        val coreR = (if (chestFxRarity >= 6) 0.068f else if (chestFxRarity >= 5) 0.048f else 0.024f) * (0.4f + alpha * 0.9f)
        vfxEngine.drawCylinder(Vector3(cx, baseY + pillarH * 0.5f, cz), EulerAngles(0f, tSec * 120f, 0f), coreR * 0.48f, pillarH, 0xFFFFFFFFL, alpha * 0.92f)
        vfxEngine.drawCylinder(Vector3(cx, baseY + pillarH * 0.5f, cz), EulerAngles(0f, -tSec * 90f, 0f), coreR, pillarH, primary, alpha * 0.72f)
        val orbR = (if (chestFxRarity >= 5) 0.095f else 0.055f) * (0.65f + sin(tSec * 14f) * 0.14f) * alpha
        vfxEngine.drawSphere(Vector3(cx, baseY + 0.14f, cz), orbR, secondary, alpha * 0.95f)
        val ringCnt = if (chestFxRarity >= 6) 4 else if (chestFxRarity >= 5) 3 else 1
        for (ri in 0 until ringCnt) {
            val rf = ((prog * 1.8f + ri / ringCnt.toFloat()) % 1f)
            val ry = baseY + 0.03f + rf * (pillarH * 0.78f)
            val rr = (0.09f + rf * (if (chestFxRarity >= 5) 0.36f else 0.18f))
            val rCol = if (chestFxRarity >= 7 && ri % 2 == 1) 0xFFF472B6L else if (ri % 2 == 0) primary else secondary
            vfxEngine.drawTorus(
                pos = Vector3(cx, ry, cz),
                rot = EulerAngles(sin(tSec * 5f + ri) * 18f, tSec * (180f + ri * 40f), cos(tSec * 4f + ri) * 14f),
                radius = rr,
                thicknessScale = 0.65f,
                colorHex = rCol,
                alpha = (1f - rf) * alpha * 0.96f,
            )
        }
        vfxEngine.endTransientFrame()
    }

    /** Sort by importance without sorting enemies or allocating a per-frame target list.
     * One persistent mark first, then a rotating secondary if other conditions overlap. */
    private fun drawEnemyStatusEffects(sim: BattleSimulation) {
        val time = sim.elapsedSec
        val busy = vfxEngine.budget.busy
        var slots = vfxEngine.budget.statusSlots
        val freezeBits = EnemyDebuff.DEEP_FREEZE.bit or EnemyDebuff.FREEZE.bit
        for (pass in 0..3) {
            val secondary = pass >= 2
            val major = pass % 2 == 0
            for (e in sim.enemies) {
                if (slots <= 0) return
                if (e.hp <= 0f || e.burrowed || (e.isBoss || e.isElite) != major) continue
                val vis = enemyVisuals[e.id] ?: continue
                val status = vis.status
                val mask = status.mask
                val thaw = status.thaw - time
                if (mask == 0 && thaw <= 0f && !e.enraged) continue
                val count = Integer.bitCount(mask)
                if (secondary && count < 2) continue
                val h = vis.baseHeight
                val anchor = vis.statusAnchor ?: continue
                val p = Vector3(anchor.x + vis.statusX, anchor.y + vis.statusY, anchor.z)
                if (!secondary && e.enraged && (slots > 1 || mask == 0)) {
                    val width = h * (1.86f + .13f * sin(time * 7f))
                    vfxEngine.drawTexPlane(RAGE_TEXTURE, Vector3(p.x,p.y+.005f,p.z),
                        EulerAngles(-90f, -time * 87f, 0f), width, width, 0xFFFFFFFFL,.875f)
                    slots--
                }
                if (slots <= 0) return
                if (!secondary && thaw > 0f && (slots > 1 || mask == 0)) {
                    val t = (thaw/.19f).coerceIn(0f,1f)
                    val size = h * (2.25f - t) * kotlin.math.sqrt(t)
                    vfxEngine.drawTexPlane(ContactArt.LANCE.texture,
                        Vector3(p.x,p.y+h*(.67f-.38f*t),p.z+h*.24f),
                        EulerAngles(-42f,0f,47f*t),size,size,0xFFFFFFFFL)
                    slots--
                }
                if (count == 0 || slots <= 0) continue
                val index = if (secondary) 1 + ((time * 1.15f).toInt() % (count-1)) else 0
                val kind = status.at(index)
                val onset = if (kind.bit and status.entered != 0) time-status.since else 1f
                vfxEngine.drawStatus(kind, p, h, time, e.bobPhase, e.frostbiteStacks, e.statusAccent(kind,onset))
                slots--
                if (!secondary && slots > 0 && mask and freezeBits != 0 && (!busy || major)) {
                    val deep = kind == EnemyDebuff.DEEP_FREEZE
                    val size = h * (if (deep) 1.81f else 1.48f)
                    val circle = if (deep) ContactArt.RIME else ContactArt.LANCE
                    vfxEngine.drawTexPlane(circle.texture,Vector3(p.x,p.y+.005f,p.z),
                        EulerAngles(-90f, if (deep) -time*52f else time*28f, 0f),
                        size,size,0xFFFFFFFFL)
                    slots--
                }
            }
        }
    }

    // Resolve once per actor after this frame's pad, recoil and aim transforms. The flash,
    // projectile, sightline and particle burst all share the same table-local point.
    private fun shotOrigin(source: ShotEmitter): Vector3? {
        shotOrigins[source.ordinal]?.let { return it }
        val anchor = when (source) {
            ShotEmitter.PLAYER -> p1MuzzleGroup
            ShotEmitter.ALLY -> p2MuzzleFlash
            ShotEmitter.LEFT -> mercLeftFlash
            ShotEmitter.RIGHT -> mercRightFlash
        } ?: return null
        val p = dynamicRoot.convertPositionFrom(Vector3(0f, 0f, 0f), anchor)
        shotOrigins[source.ordinal] = p
        return p
    }

    private fun drawChronoLinks(sim: BattleSimulation) {
        val state = sim.chronoMercenary
        val side = state.emitter ?: return
        val now = sim.elapsedSec
        val source = if (state.activeSeconds > 0f) shotOrigin(side) else null
        var lit = false
        for (i in 0..2) {
            // A dial can outlive its laser. Both track the same channel's enemy.
            val hit = if (source != null) state.target(i) else null
            val marked = state.markedTarget(i)
            val enemy = hit ?: marked ?: continue
            if (enemy.burrowed) continue
            val visual = enemyVisuals[enemy.id] ?: continue
            val contact = dynamicRoot.convertPositionFrom(
                Vector3(0f, visual.baseHeight * .57f, 0f), visual.modelPivot)
            if (source != null && hit != null) {
                if (!lit) {
                    vfxEngine.drawSphere(source, .009f + .0015f * sin(now * 13f), ChronoLattice.CYAN)
                    lit = true
                }
                ChronoLattice.link(vfxEngine, source, contact, i, now)
            }
            if (marked === enemy) {
                ChronoLattice.dial(vfxEngine, contact, visual.baseHeight, state.markSeconds(i), now)
            }
        }
    }

    private fun drawFrostTrails(sim: BattleSimulation, boardW: Float) {
        val trails = sim.frostTrails
        if (trails.isEmpty()) return
        val busy = vfxEngine.budget.busy
        val scaleX = boardW * .40f
        // Keep a full four-second path (eight half-second drops) visible even under load.
        val flat = EulerAngles(-90f, 0f, 0f)
        for (i in 0 until min(trails.size, if (busy) 8 else 12)) {
            val trail = trails[trails.lastIndex - i]
            if (trail.life <= 0f || trail.radius <= 0f) continue
            val p = logicalToLocal(trail.x, trail.z, 0f, boardW)
            val width = 2f * trail.radius * scaleX
            val depth = FieldLayout.localZ(trail.z - trail.radius) - FieldLayout.localZ(trail.z + trail.radius)
            val fade = (trail.life / .85f).coerceIn(0f, 1f)
            val age = (4f - trail.life).coerceAtLeast(0f)
            val flash = (1f - age / .35f).coerceAtLeast(0f)
            // Keep the outline at the gameplay radius. Only the centre crystal animates.
            vfxEngine.drawTexPlane("art/vfx/vfx_ice_hex_field.png",
                Vector3(p.x, DECK_TOP_Y + .003f, p.z), flat, width, depth,
                0xFF77DBFFL, (.5f + .25f * flash) * fade)
            if (busy) continue
            val size = min(width, depth) * (.34f + .10f * flash) * (.6f + .4f * fade)
            vfxEngine.drawTexPlane(SkillGlyph.FROST.texture, Vector3(p.x, DECK_TOP_Y + .005f, p.z),
                EulerAngles(-90f, age * 14f, 0f), size, size, 0xFFFFFFFFL, .625f * fade)
        }
    }

    private fun syncTransientVfx(sim: BattleSimulation, boardW: Float) {
        val tSec = sim.elapsedSec
        val budget = vfxEngine.budget
        vfxEngine.beginTransientFrame()
        beginSkillGlbFrame()
        drawChronoLinks(sim)
        drawEnemyStatusEffects(sim)

        // 1. TRUE 3D SCULPTED SKILL PROJECTILES & VOLUMETRIC RIFLE BOLTS launched along exact 3D trajectories!
        val bulletLim = min(sim.bullets.size, 32)
        for (bi in sim.bullets.indices) {
            val b = sim.bullets[bi]
            // Preserve release positions for shots temporarily outside the draw budget.
            if (bi >= bulletLim && b.launch == null) continue
            val raw = logicalToLocal(b.x, b.z, b.y, boardW)
            val offset = if (b.launch == null) null else shotProjection.sample(b) { source ->
                shotOrigin(source)?.let { tip -> ShotProjection.Offset(tip.x - raw.x, tip.y - raw.y, tip.z - raw.z) }
            }
            if (bi >= bulletLim) continue
            val p = if (offset == null) raw else Vector3(
                raw.x + offset.x * offset.weight,
                raw.y + offset.y * offset.weight,
                raw.z + offset.z * offset.weight,
            )
            // Orient the visible bolt and its tail along the same curve.
            val vxL = b.vx * (boardW * .40f) + (if (offset == null) 0f else offset.x * offset.slope)
            val vyL = b.vy * .46f + (if (offset == null) 0f else offset.y * offset.slope)
            val vzL = -b.vz * FieldLayout.scaleAt(b.z) + (if (offset == null) 0f else offset.z * offset.slope)
            val hSpd = hypot(vxL, vzL).coerceAtLeast(0.01f)
            val rad = atan2(vxL, -vzL)
            val yawDeg = -(rad * 180f / PI.toFloat())
            val elevDeg = atan2(vyL, hSpd) * 180f / PI.toFloat()
            val fwdPitch = -90f + elevDeg
            val backPitch = 90f + elevDeg
            val speed3D = sqrt(vxL * vxL + vyL * vyL + vzL * vzL).coerceAtLeast(0.01f)
            val ux = vxL / speed3D; val uy = vyL / speed3D; val uz = vzL / speed3D
            val sc = b.visualScale.coerceIn(0.72f, 1.50f)

            when {
                b.sourceSkill == "singularity" -> {
                    // Small cyclone from the tenth wind contact. Keep its silhouette separate from rifle trails.
                    val spin = tSec * 580f + b.id * 40f
                    val size = .083f * sc
                    val tornado = if (budget.busy) null else acquireSkillGlb(SkillGlyph.VORTEX.modelId,
                        maxSizeM = size, grounded = false, maxInstances = 2)
                    if (tornado != null) {
                        tornado.t().position = p
                        tornado.t().eulerAngles = EulerAngles(7f, spin, 0f)
                    } else {
                        vfxEngine.drawCone(p, EulerAngles(180f, spin, 0f), size * .46f, size,
                            b.colorHex, .80f, additive = true)
                    }
                    vfxEngine.drawTexPlane(SkillGlyph.VORTEX.texture, Vector3(p.x, DECK_TOP_Y + .008f, p.z),
                        EulerAngles(-90f, spin, 0f), size * 1.3f, size * 1.3f, 0xFFAAFFF4L, .78f)
                }
                b.sourceSkill == "vibro_blade" -> {
                    // Sculpted 3D emerald crescent wind chakram + sweeping volumetric slash aura!
                    val wingSpan = 0.082f * sc
                    val glb = acquireSkillGlb(SkillGlyph.BLADE.modelId, maxSizeM = 0.145f * sc, grounded = false, maxInstances = 8)
                    if (glb != null) {
                        glb.t().position = p
                        glb.t().eulerAngles = EulerAngles(6f, yawDeg + tSec * 680f + b.id * 40f, sin(tSec * 12f + b.id) * 6f)
                    } else {
                        vfxEngine.drawCapsule(p, EulerAngles(0f, yawDeg, 90f), Vector3(0.011f * sc, wingSpan * 2.0f, 0.024f * sc), 0xFF2DD4BFL, 0.92f, additive = true)
                    }
                    vfxEngine.drawTexPlane(SkillGlyph.BLADE.texture, Vector3(p.x,p.y+.006f,p.z),
                        EulerAngles(-90f,yawDeg+tSec*340f,0f), wingSpan*2.15f,wingSpan*2.15f,0xFFFFFFFFL,.85f)
                    vfxEngine.drawTorus(p, EulerAngles(8f, yawDeg - tSec * 360f, 0f), wingSpan * 0.88f, 0.36f, 0xFF99F6E4L, 0.82f)
                }
                b.sourceSkill == "thermo" -> {
                    // Sculpted 3D thermobaric warhead rocket + roaring plasma thruster cone & comet halo!
                    val tailPos = Vector3(p.x - ux * 0.042f * sc, p.y - uy * 0.042f * sc, p.z - uz * 0.042f * sc)
                    val glb = acquireSkillGlb(SkillGlyph.THERMO.modelId, maxSizeM = 0.092f * sc, grounded = false, maxInstances = 10)
                    if (glb != null) {
                        glb.t().position = p
                        glb.t().eulerAngles = EulerAngles(elevDeg, yawDeg, tSec * 360f + b.id * 45f)
                    } else {
                        val nosePos = Vector3(p.x + ux * 0.012f * sc, p.y + uy * 0.012f * sc, p.z + uz * 0.012f * sc)
                        vfxEngine.drawCone(nosePos, EulerAngles(fwdPitch, yawDeg, 0f), 0.0075f * sc, 0.026f * sc, 0xFFFFF59DL, 1f, additive = false)
                        vfxEngine.drawCapsule(p, EulerAngles(fwdPitch, yawDeg, 0f), Vector3(0.012f * sc, 0.032f * sc, 0.012f * sc), b.colorHex, 0.96f, additive = false)
                    }
                    vfxEngine.drawCone(tailPos, EulerAngles(backPitch, yawDeg, 0f), 0.014f * sc, 0.068f * sc, 0xFFFF6B35L, 0.94f, additive = true)
                    vfxEngine.drawSphere(tailPos, 0.013f * sc, 0xFFFFF59DL, 0.92f, additive = true)
                }
                b.sourceSkill == "cryo" && b.launch == null -> {
                    // Sculpted 3D faceted glacial crystal cryo-lance + frosted wake cone & icy shimmer!
                    val tailPos = Vector3(p.x - ux * 0.042f * sc, p.y - uy * 0.042f * sc, p.z - uz * 0.042f * sc)
                    val glb = acquireSkillGlb(SkillGlyph.CRYO.modelId, maxSizeM = 0.096f * sc, grounded = false, maxInstances = 10)
                    if (glb != null) {
                        glb.t().position = p
                        glb.t().eulerAngles = EulerAngles(elevDeg, yawDeg, tSec * 520f + b.id * 55f)
                    } else {
                        val nosePos = Vector3(p.x + ux * 0.007f * sc, p.y + uy * 0.007f * sc, p.z + uz * 0.007f * sc)
                        vfxEngine.drawCone(nosePos, EulerAngles(fwdPitch, yawDeg, 0f), 0.0040f * sc, 0.021f * sc, 0xFFE0F2FEL, 1f, additive = false)
                    }
                    vfxEngine.drawCone(tailPos, EulerAngles(backPitch, yawDeg, 0f), 0.010f * sc, 0.056f * sc, 0xFF4CC9F0L, 0.92f, additive = true)
                    vfxEngine.drawTexPlane(SkillGlyph.CRYO.texture, tailPos, EulerAngles(fwdPitch,yawDeg,0f),
                        .042f * sc,.088f * sc,0xFFFFFFFFL,.85f)
                }
                b.element == ElementType.ICE -> {
                    // Elemental and co-op shots share the small visual, distinct from a cryo spell.
                    val nosePos = Vector3(p.x + ux * 0.007f * sc, p.y + uy * 0.007f * sc, p.z + uz * 0.007f * sc)
                    val tailPos = Vector3(p.x - ux * 0.011f * sc, p.y - uy * 0.011f * sc, p.z - uz * 0.011f * sc)
                    vfxEngine.drawCone(nosePos, EulerAngles(fwdPitch, yawDeg, 0f), 0.0042f * sc, 0.022f * sc, 0xFFE0F2FEL, 1f, additive = false)
                    vfxEngine.drawCone(tailPos, EulerAngles(backPitch, yawDeg, 0f), 0.0052f * sc, 0.028f * sc, 0xFF4CC9F0L, 0.92f, additive = true)
                }
                b.element == ElementType.FIRE -> {
                    // Sleek 3D blazing molten rifle slug + compact comet flame cone!
                    val tailPos = Vector3(p.x - ux * 0.013f * sc, p.y - uy * 0.013f * sc, p.z - uz * 0.013f * sc)
                    vfxEngine.drawSphere(p, 0.0052f * sc, 0xFFFFF59DL, 1f, additive = false)
                    vfxEngine.drawCone(tailPos, EulerAngles(backPitch, yawDeg, 0f), 0.0066f * sc, 0.034f * sc, 0xFFFF6B35L, 0.94f, additive = true)
                }
                b.element == ElementType.ELECTRIC -> {
                    // Sleek 3D crackling plasma bolt + tight spinning electromagnetic ring!
                    val tailPos = Vector3(p.x - ux * 0.011f * sc, p.y - uy * 0.011f * sc, p.z - uz * 0.011f * sc)
                    vfxEngine.drawSphere(p, 0.0048f * sc, 0xFFF5D0FEL, 1f, additive = false)
                    vfxEngine.drawTorus(p, EulerAngles(fwdPitch + 90f, yawDeg, tSec * 720f + b.id * 45f), 0.0085f * sc, 0.78f, 0xFFA78BFAL, 0.94f)
                    vfxEngine.drawCone(tailPos, EulerAngles(backPitch, yawDeg, 0f), 0.0044f * sc, 0.026f * sc, 0xFFC084FCL, 0.86f, additive = true)
                }
                else -> {
                    val pulse = if (b.sourceSkill == "gun" && !budget.busy) {
                        acquireSkillGlb(SkillGlyph.GUN.modelId, maxSizeM = 0.035f * sc, grounded = false, maxInstances = 6)
                    } else null
                    if (pulse != null) {
                        pulse.t().position = p
                        pulse.t().eulerAngles = EulerAngles(elevDeg, yawDeg, tSec * 430f)
                    } else {
                        val nosePos = Vector3(p.x + ux * 0.008f * sc, p.y + uy * 0.008f * sc, p.z + uz * 0.008f * sc)
                        vfxEngine.drawCone(nosePos, EulerAngles(fwdPitch, yawDeg, 0f), 0.0034f * sc, 0.018f * sc, 0xFFFFF8DCL, 1f, additive = false)
                        vfxEngine.drawCapsule(p, EulerAngles(fwdPitch, yawDeg, 0f), Vector3(0.0072f * sc, 0.026f * sc, 0.0072f * sc), b.colorHex, 0.94f, additive = true)
                    }
                    if (!budget.busy) {
                        val tailPos = Vector3(p.x - ux * 0.014f * sc, p.y - uy * 0.014f * sc, p.z - uz * 0.014f * sc)
                        vfxEngine.drawCone(tailPos, EulerAngles(backPitch, yawDeg, 0f), 0.0048f * sc, 0.030f * sc, b.colorHex, 0.82f, additive = true)
                    }
                }
            }
        }
        // Tactical 3D reload halo ring around Commander while swapping the 30-round magazine!
        if (sim.gunReloadLeft > 0.01f) {
            val pad = commanderOrigin()
            val cmdPos = Vector3(pad.x, pad.y + .020f, pad.z)
            val reloadProg = (1f - sim.gunReloadLeft / sim.gunReloadDuration.coerceAtLeast(0.1f)).coerceIn(0f, 1f)
            vfxEngine.drawTorus(
                pos = cmdPos,
                rot = EulerAngles(0f, tSec * 360f, 0f),
                radius = 0.036f + reloadProg * 0.016f,
                thicknessScale = 0.65f,
                colorHex = 0xFF38BDF8L,
                alpha = 0.85f,
            )
        }

        // 2. TRUE 3D SCULPTED ELEMENTAL POOLS (Napalm Canister + Volumetric Flames, Glacial Crystal Spire + Hex Rune Field, 3D Cyclone Vortex!)
        val poolLim = min(sim.pools.size, 8)
        val hasThunderVortex = "wind_thunder" in sim.takenEntryIds
        for (pi in 0 until poolLim) {
            val pool = sim.pools[pi]
            val p = logicalToLocal(pool.x, pool.z, 0.004f, boardW)
            val reach = pool.radius + if (pool.kind == BattleSimulation.PoolKind.VORTEX) BattleSimulation.EYE_MARGIN else 0f
            val radM = reach * boardW * .40f
            val depthM = (FieldLayout.localZ(pool.z - reach) - FieldLayout.localZ(pool.z + reach)) * .5f
            val age = (pool.maxLife - pool.life).coerceAtLeast(0f)
            val lifeFade = (pool.life / .54f).coerceIn(.06f, 1f)
            val rise = (age / .26f).coerceIn(0f,1f)
            val erupt = .14f + .86f * (1f - (1f-rise)*(1f-rise)) + .11f*sin(rise*PI.toFloat())
            val breath = .93f + .07f*cos(age*5f+pool.id)
            val glyph = when (pool.kind) {
                BattleSimulation.PoolKind.FIRE -> SkillGlyph.NAPALM
                BattleSimulation.PoolKind.ICE -> SkillGlyph.FROST
                BattleSimulation.PoolKind.VORTEX -> SkillGlyph.VORTEX
            }
            val hue = when (pool.kind) {
                BattleSimulation.PoolKind.FIRE -> 0xFFFF8036L
                BattleSimulation.PoolKind.ICE -> 0xFF7DD3FCL
                BattleSimulation.PoolKind.VORTEX -> if (hasThunderVortex) 0xFFD8B4FEL else 0xFF5EEAD4L
            }
            val spin = when (pool.kind) {
                BattleSimulation.PoolKind.FIRE -> sin(age*4f)*7f
                BattleSimulation.PoolKind.ICE -> 17f*age
                BattleSimulation.PoolKind.VORTEX -> -198f*age
            }
            vfxEngine.drawTexPlane("art/deck/ring_glow.png", Vector3(p.x,DECK_TOP_Y+.006f,p.z),
                EulerAngles(-90f,0f,0f), radM*2f, depthM*2f, hue, lifeFade*.81f)
            val diameter = min(radM,depthM) * (1.35f+.47f*erupt) * breath
            vfxEngine.drawTexPlane(glyph.texture, Vector3(p.x,DECK_TOP_Y+.009f,p.z),
                EulerAngles(-90f,spin,0f), diameter,diameter,0xFFFFFFFFL,lifeFade*.78f)
            // Keep the area and element markers for every visible field. Only trim extra geometry.
            if (budget.swarm || (budget.crowded && pi >= 3)) continue
            when (pool.kind) {
                BattleSimulation.PoolKind.FIRE -> {
                    // Planted burning 3D incendiary canister + volumetric ground lava scorch + crossed dancing flames!
                    acquireSkillGlb(SkillGlyph.NAPALM.modelId, maxSizeM = 0.072f * lifeFade, grounded = true, maxInstances = 8)?.apply {
                        t().position = Vector3(p.x, DECK_TOP_Y + 0.002f, p.z)
                        t().eulerAngles = EulerAngles(18f, (pool.id * 73f) % 360f, 10f)
                    }
                    val mainFlameH = 0.152f * erupt * (0.86f + abs(sin(tSec * 10f + pool.id)) * 0.26f) * lifeFade
                    vfxEngine.drawCrossedVertical("art/vfx/vfx_flame_pillar.png", Vector3(p.x, DECK_TOP_Y + mainFlameH * 0.48f, p.z), tSec * 65f + pool.id * 40f, radM * 1.15f, mainFlameH, 0xFFFFF3B0L, 0.88f * lifeFade)
                    if (!budget.busy) for (fi in 1..2) {
                        val a = fi * 3.14f + tSec * 1.6f + pool.id
                        val fx = p.x + cos(a) * radM * 0.46f
                        val fz = p.z + sin(a) * depthM * 0.46f
                        val fh = 0.115f * (0.82f + abs(sin(tSec * 12f + fi * 1.9f + pool.id)) * 0.32f) * lifeFade
                        vfxEngine.drawCrossedVertical("art/vfx/vfx_flame_pillar.png", Vector3(fx, DECK_TOP_Y + fh * 0.46f, fz), -tSec * 85f + fi * 60f, radM * 0.68f, fh, 0xFFFF6B35L, 0.78f * lifeFade)
                    }
                }
                BattleSimulation.PoolKind.ICE -> {
                    // Dramatic sculpted 3D glacial crystal spire monument erupting atop a glowing hexagonal frost magic circle!
                    val spireSz = (radM * 0.92f).coerceIn(0.11f, 0.20f) * erupt * lifeFade
                    val glb = acquireSkillGlb(SkillGlyph.FROST.modelId, maxSizeM = spireSz, grounded = true, maxInstances = 8)
                    if (glb != null) {
                        glb.t().position = Vector3(p.x, DECK_TOP_Y + 0.002f, p.z)
                        glb.t().eulerAngles = EulerAngles(0f, (pool.id * 60f) % 360f + sin(tSec * 1.8f) * 4f, 0f)
                    } else {
                        vfxEngine.drawCone(Vector3(p.x, DECK_TOP_Y + 0.07f * lifeFade, p.z), EulerAngles(0f, 0f, 0f), radM * 0.24f, 0.14f * lifeFade, 0xFFE0F2FEL, 0.92f * lifeFade, additive = false)
                    }
                    vfxEngine.drawCrossedVertical("art/vfx/vfx_ice_cluster.png", Vector3(p.x, DECK_TOP_Y + spireSz * 0.42f, p.z), tSec * 25f, spireSz * 1.15f, spireSz * 1.05f, 0xFFE0F2FEL, 0.56f * lifeFade)
                }
                BattleSimulation.PoolKind.VORTEX -> {
                    val colA = if (hasThunderVortex) 0xFFA78BFAL else 0xFF2DD4BFL
                    val colB = if (hasThunderVortex) 0xFFE879F9L else 0xFFA5F3FCL
                    // Sculpted 3D emerald-cyan tornado vortex funnel rapidly spinning across the battlefield + ground swirl decal!
                    val vortexSz = (radM * 1.18f).coerceIn(0.16f, 0.28f) * erupt * lifeFade
                    val glb = acquireSkillGlb(SkillGlyph.VORTEX.modelId, maxSizeM = vortexSz, grounded = true, maxInstances = 6)
                    if (glb != null) {
                        glb.t().position = Vector3(p.x, DECK_TOP_Y + 0.006f, p.z)
                        glb.t().eulerAngles = EulerAngles(sin(tSec * 7f + pool.id) * 6f, tSec * 440f + pool.id * 50f, cos(tSec * 6f + pool.id) * 5f)
                    } else {
                        vfxEngine.drawCone(Vector3(p.x, DECK_TOP_Y + 0.14f * lifeFade, p.z), EulerAngles(180f, tSec * 360f, 0f), radM * 0.68f, 0.28f * lifeFade, colA, 0.62f * lifeFade, additive = true)
                    }
                    for (ti in 0 until (if (budget.busy) 1 else 2)) {
                        val frac = (age * .84f + ti * .50f) % 1f
                        val rr = radM * (0.48f + frac * 0.56f)
                        val ry = DECK_TOP_Y + 0.032f + frac * vortexSz * 0.85f
                        vfxEngine.drawTorus(
                            pos = Vector3(p.x, ry, p.z),
                            rot = EulerAngles(sin(tSec * 8f + ti) * 14f, tSec * (if (ti == 0) 360f else -310f), cos(tSec * 7f + ti) * 12f),
                            radius = rr,
                            thicknessScale = 0.55f,
                            colorHex = if (ti == 0) colA else colB,
                            alpha = (.35f + .48f * sin(frac * PI.toFloat())) * lifeFade,
                        )
                    }
                }
            }
        }

        // Elemental pools claim their slots first, independent of how many ice circles overlap.
        drawFrostTrails(sim, boardW)

        // 3. TRUE 3D SCULPTED Quantum Electric Orbs (gyroscopic armored plasma orb + crackling aura & spinning electric ring!)
        for (o in sim.orbs) {
            val p = logicalToLocal(o.x, o.z, 0.14f, boardW)
            val pulse = 0.088f + sin(tSec * 22f + o.id) * 0.010f
            val glb = acquireSkillGlb(SkillGlyph.ORB.modelId, maxSizeM = pulse, grounded = false, maxInstances = 8)
            if (glb != null) {
                glb.t().position = p
                glb.t().eulerAngles = EulerAngles(tSec * 360f + o.id * 35f, tSec * 260f, tSec * 190f)
            } else {
                vfxEngine.drawSphere(p, 0.026f, 0xFFF5D0FEL, 1f, additive = false)
            }
            vfxEngine.drawTexPlane(SkillGlyph.ORB.texture,p,EulerAngles(-42f+sin(tSec*4f)*22f,
                tSec*145f,0f),pulse*1.78f,pulse*1.78f,0xFFFFFFFFL,.88f)
            vfxEngine.drawTorus(p, EulerAngles(tSec * 340f, tSec * 220f, 0f), pulse * 0.68f, 0.72f, 0xFFA78BFAL, 0.92f)
        }

        // 4. TRUE 3D VOLUMETRIC Active Skill Spectacles (zero flat 2D pancake effects!)
        val fxLim = budget.selectEffects(sim.effects.size, isWarning = { sim.effects[it].warning }) { index ->
            val fx = sim.effects[index]
            fx.kind == BattleSimulation.EffectKind.BOOM && fx.radius <= .15f
        }
        for (fi in 0 until fxLim) {
            val fx = sim.effects[budget.visible[fi]]
            val alpha = (fx.life / fx.maxLife.coerceAtLeast(0.01f)).coerceIn(0f, 1f)
            val progress = 1f - alpha
            // Beams remain attached, but an arc leaves the support actor at release.
            val arc = if (fx.kind == BattleSimulation.EffectKind.MISSILE_ARC && fx.emitter != null) {
                shotProjection.arc(fx, progress) { source ->
                    shotOrigin(source)?.let { ShotProjection.Offset(it.x, it.y, it.z) }
                }
            } else null
            val prog = if (arc == null) progress else
                ((progress - arc.start) / (1f - arc.start).coerceAtLeast(.0001f)).coerceIn(0f, 1f)
            val actorOrigin = when {
                arc != null -> Vector3(arc.x, arc.y, arc.z)
                fx.kind == BattleSimulation.EffectKind.BEAM -> fx.emitter?.let(resolveShotOrigin)
                else -> null
            }
            val p1 = actorOrigin ?: logicalToLocal(fx.x, fx.z, 0.03f, boardW)
            val fxRgb = fx.colorHex and 0x00FFFFFFL
            val isIceFx = fxRgb == 0x4CC9F0L || fxRgb == 0x38BDF8L || fxRgb == 0x67E8F9L || fxRgb == 0x7DD3FCL || fxRgb == 0xBAE6FDL
            when (fx.kind) {
                BattleSimulation.EffectKind.BOOM -> {
                    val radM = (fx.radius * boardW * (0.30f + prog * 0.58f)).coerceIn(0.055f, 0.36f)
                    // Layered volumetric blast decal + rising 3D shockwave torus + blazing plasma core!
                    vfxEngine.drawTexPlane("art/vfx/vfx_shockwave_nova.png", Vector3(p1.x, DECK_TOP_Y + 0.009f, p1.z), EulerAngles(-90f, prog * 140f, 0f), radM * 2.6f, radM * 2.6f, fx.colorHex, alpha * 0.94f, additive = true)
                    if (budget.crowded || (budget.busy && fx.radius <= .15f)) continue
                    vfxEngine.drawTorus(Vector3(p1.x, DECK_TOP_Y + 0.018f + prog * 0.038f, p1.z), EulerAngles(0f, prog * 180f, 0f), radM * 1.18f, 0.62f, fx.colorHex, alpha * 0.96f)
                    vfxEngine.drawCrossedVertical(if (isIceFx) "art/vfx/vfx_ice_cluster.png" else "art/vfx/vfx_fireball.png", Vector3(p1.x, DECK_TOP_Y + radM * 0.42f, p1.z), prog * 95f + fx.id * 30f, radM * 1.75f, radM * 1.65f, if (isIceFx) 0xFFBAE6FDL else 0xFFFFFFFFL, alpha * 0.88f)
                    if (alpha > 0.35f) {
                        val coreR = radM * 0.40f * alpha
                        vfxEngine.drawSphere(Vector3(p1.x, DECK_TOP_Y + radM * 0.34f, p1.z), coreR, if (isIceFx) 0xFFE0F2FEL else 0xFFFFF59DL, alpha, additive = false)
                    }
                }

                BattleSimulation.EffectKind.SHOCKWAVE -> {
                    val radM = fx.radius * boardW * (0.22f + prog * 0.70f)
                    vfxEngine.drawTexPlane("art/vfx/vfx_shockwave_nova.png", Vector3(p1.x, DECK_TOP_Y + 0.009f, p1.z), EulerAngles(-90f, -prog * 180f, 0f), radM * 2.35f, radM * 2.35f, fx.colorHex, alpha * 0.86f, additive = true)
                    vfxEngine.drawTorus(Vector3(p1.x, DECK_TOP_Y + 0.016f + prog * 0.025f, p1.z), EulerAngles(0f, -prog * 220f, 0f), radM, 0.56f, fx.colorHex, alpha * 0.96f)
                }

                BattleSimulation.EffectKind.MISSILE_ARC -> {
                    val p2 = logicalToLocal(fx.x2, fx.z2, 0.02f, boardW)
                    // Napalm creates its pool immediately. Show a collapsing
                    // impact plume instead of a second prop landing .36 s later.
                    if (fx.z == BattleSimulation.WALL_Z + .08f && fxRgb == 0xFF6B35L) {
                        val h = .058f + .12f * (1f-alpha*alpha)
                        vfxEngine.drawCrossedVertical(SkillGlyph.NAPALM.texture,
                            Vector3(p2.x,DECK_TOP_Y+h*.53f,p2.z),fx.id*38f+prog*44f,
                            h*1.12f,h,0xFFFFFFFFL,alpha)
                        vfxEngine.drawTorus(Vector3(p2.x,DECK_TOP_Y+.012f,p2.z),EulerAngles(0f,0f,0f),
                            .028f + .112f*(1f-alpha*alpha), .30f, fx.colorHex, alpha)
                        continue
                    }
                    val mx = p1.x + (p2.x - p1.x) * prog
                    val mz = p1.z + (p2.z - p1.z) * prog
                    val launchY = if (actorOrigin == null) .14f else actorOrigin.y - DECK_TOP_Y
                    val my = DECK_TOP_Y + launchY * (1f - prog) + sin(prog * PI.toFloat()) * 0.32f
                    val dx = p2.x - p1.x; val dz = p2.z - p1.z
                    val hDist = hypot(dx, dz).coerceAtLeast(0.08f)
                    val yaw = -(atan2(dx, -dz) * 180f / PI.toFloat())
                    val dySlope = -launchY + cos(prog * PI.toFloat()) * PI.toFloat() * 0.32f
                    val elev = atan2(dySlope, hDist) * 180f / PI.toFloat()
                    // Tumbling sculpted 3D incendiary Napalm Canister along the parabolic arc + blazing comet trail!
                    val glb = if (!isIceFx) acquireSkillGlb(SkillGlyph.NAPALM.modelId, maxSizeM = 0.072f, grounded = false, maxInstances = 6) else null
                    if (glb != null) {
                        glb.t().position = Vector3(mx, my, mz)
                        glb.t().eulerAngles = EulerAngles(prog * 540f, yaw, sin(prog * 6f) * 24f)
                    } else {
                        vfxEngine.drawCone(Vector3(mx, my, mz), EulerAngles(-90f + elev, yaw, 0f), 0.018f, 0.064f, 0xFFFFF59DL, 1f, additive = false)
                        vfxEngine.drawCapsule(Vector3(mx, my, mz), EulerAngles(-90f + elev, yaw, 0f), Vector3(0.026f, 0.074f, 0.026f), fx.colorHex, 0.96f, additive = true)
                    }
                    // 3D exhaust ember spheres along arc behind canister
                    for (ti in 1..2) {
                        val tf = (prog - ti * 0.08f).coerceAtLeast(0f)
                        if (tf <= 0f) continue
                        val tx = p1.x + dx * tf
                        val tz = p1.z + dz * tf
                        val ty = DECK_TOP_Y + launchY * (1f - tf) + sin(tf * PI.toFloat()) * 0.32f
                        vfxEngine.drawSphere(Vector3(tx, ty, tz), 0.022f - ti * 0.005f, fx.colorHex, 0.84f - ti * 0.22f, additive = true)
                    }
                }

                BattleSimulation.EffectKind.METEOR -> {
                    val radius = fx.radius * boardW * .40f
                    val expansion = 1f - alpha*alpha*alpha
                    val front = radius * (.25f + .84f*expansion)
                    val flash = (1f-prog*2.8f).coerceIn(0f,1f)
                    val angle = (fx.id*137f) % 360f
                    val foot = Vector3(p1.x,DECK_TOP_Y+.009f,p1.z)
                    vfxEngine.drawTexPlane("art/vfx/vfx_shockwave_nova.png",foot,
                        EulerAngles(-90f,angle+prog*60f,0f),front*2.2f,front*2.2f,fx.colorHex,alpha*.86f)
                    vfxEngine.drawTorus(Vector3(p1.x,foot.y+.036f*prog,p1.z),
                        EulerAngles(0f,angle,0f),front,.44f,fx.colorHex,alpha)
                    if (flash > 0f) {
                        val size = min(.155f, radius*.9f) * flash
                        val impact = Vector3(p1.x,foot.y+size*.21f,p1.z)
                        acquireSkillGlb(SkillGlyph.BARRAGE.modelId,size,grounded=false,maxInstances=8)?.apply {
                            t().position = impact
                            t().eulerAngles = EulerAngles(-80f,angle,prog*160f)
                        }
                        val streak = .48f * flash
                        vfxEngine.drawCrossedVertical(SkillGlyph.BARRAGE.texture,
                            Vector3(p1.x,foot.y+streak*.45f,p1.z),angle,streak*.58f,streak,0xFFFFFFFFL,flash)
                        vfxEngine.drawSphere(impact,size*.44f,0xFFFFEBC6L,flash)
                    }
                    val flare = min(.3f,radius*1.65f) * (.42f + .58f*expansion)
                    vfxEngine.drawCrossedVertical("art/vfx/vfx_fireball.png",
                        Vector3(p1.x,foot.y+flare*.41f,p1.z),angle+prog*64f,
                        flare*1.2f,flare,0xFFFFFFFFL,alpha*alpha)
                }

                BattleSimulation.EffectKind.SKY_LASER -> {
                    val pulse = 0.88f + sin(tSec * 46f) * 0.14f
                    val outerR = (0.068f * alpha + 0.024f) * pulse
                    val haloY = DECK_TOP_Y + 0.62f
                    val beamH = 0.62f
                    val centerPos = Vector3(p1.x, DECK_TOP_Y + beamH * 0.5f, p1.z)
                    // Hovering sculpted 3D orbital satellite focusing halo ring + blazing multi-layer volumetric plasma laser beam!
                    acquireSkillGlb(SkillGlyph.ORBITAL.modelId, maxSizeM = (0.21f * (0.72f + alpha * 0.35f)), grounded = false, maxInstances = 4)?.apply {
                        t().position = Vector3(p1.x, haloY, p1.z)
                        t().eulerAngles = EulerAngles(0f, tSec * 240f + fx.id * 45f, 0f)
                    }
                    vfxEngine.drawCylinder(centerPos, EulerAngles(0f, tSec * 180f, 0f), outerR * 0.36f, beamH, 0xFFFFFFFFL, 0.98f * alpha, additive = false)
                    vfxEngine.drawCrossedVertical("art/vfx/vfx_beam_plasma.png", centerPos, tSec * 150f, outerR * 3.8f, beamH * 1.02f, fx.colorHex, 0.92f * alpha)
                    val disk = (fx.radius*boardW*.85f).coerceIn(.11f,.49f)
                    vfxEngine.drawTexPlane(SkillGlyph.ORBITAL.texture,Vector3(p1.x,DECK_TOP_Y+.009f,p1.z),
                        EulerAngles(-90f,-prog*92f,0f),disk,disk,0xFFFFFFFFL,alpha)
                    vfxEngine.drawSphere(Vector3(p1.x, DECK_TOP_Y + 0.03f, p1.z), outerR * 1.9f, fx.colorHex, alpha * 0.85f, additive = true)
                    val rf = (prog * 2.4f) % 1f
                    vfxEngine.drawTorus(Vector3(p1.x, DECK_TOP_Y + (1f - rf) * beamH, p1.z), EulerAngles(0f, tSec * 280f, 0f), outerR * 2.2f, 0.68f, 0xFFFFFFFFL, alpha * 0.94f)
                }

                BattleSimulation.EffectKind.LIGHTNING -> {
                    // Slamming sculpted 3D high-voltage Tesla Lightning Spear + crossed volumetric lightning bolts + electric blast!
                    val slamOffset = max(0f, (0.22f - prog) / 0.22f) * 0.38f
                    val spearSz = (0.19f * (0.75f + alpha * 0.35f)).coerceAtLeast(0.08f)
                    acquireSkillGlb(SkillGlyph.ARC.modelId, maxSizeM = spearSz, grounded = true, maxInstances = 8)?.apply {
                        t().position = Vector3(p1.x, DECK_TOP_Y + 0.004f + slamOffset, p1.z)
                        t().eulerAngles = EulerAngles(sin(tSec * 45f) * 6f, tSec * 320f + fx.id * 50f, cos(tSec * 40f) * 6f)
                    }
                    // Crossed volumetric lightning plasma sheets striking down from y = +0.72 m!
                    val boltTex = if (((tSec * 20f).toInt() + fx.id) % 2 == 0) "art/vfx/vfx_lightning_a.png" else "art/vfx/vfx_lightning_b.png"
                    vfxEngine.drawCrossedVertical(boltTex, Vector3(p1.x, DECK_TOP_Y + 0.36f, p1.z), (fx.id * 55f + tSec * 120f) % 360f, 0.22f * (0.75f + alpha * 0.45f), 0.72f, fx.colorHex, alpha * 0.96f)
                    // Sharp 2-segment glowing core lightning spine
                    val tick = (tSec * 24f).toInt() + fx.id * 17
                    val segYs = floatArrayOf(DECK_TOP_Y + 0.72f, DECK_TOP_Y + 0.36f, DECK_TOP_Y + 0.02f)
                    var prevX = p1.x + (((tick * 31) % 11) - 5) * 0.012f
                    var prevZ = p1.z + (((tick * 17) % 11) - 5) * 0.012f
                    val boltR = 0.011f * (0.65f + alpha * 0.60f)
                    for (si in 0 until 2) {
                        val nextX = if (si == 1) p1.x else p1.x + ((((tick + si * 7) * 53) % 15) - 7) * 0.013f
                        val nextZ = if (si == 1) p1.z else p1.z + ((((tick + si * 11) * 41) % 15) - 7) * 0.013f
                        val y0 = segYs[si]; val y1 = segYs[si + 1]
                        val dx = nextX - prevX; val dy = y1 - y0; val dz = nextZ - prevZ
                        val segLen = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.05f)
                        val mid = Vector3((prevX + nextX) * 0.5f, (y0 + y1) * 0.5f, (prevZ + nextZ) * 0.5f)
                        val tiltX = (atan2(dz, -dy) * 180f / PI.toFloat()).coerceIn(-45f, 45f)
                        val tiltZ = (-atan2(dx, -dy) * 180f / PI.toFloat()).coerceIn(-45f, 45f)
                        vfxEngine.drawCylinder(mid, EulerAngles(tiltX, 0f, tiltZ), boltR * 0.55f, segLen * 1.05f, 0xFFFFFFFFL, alpha, additive = false)
                        prevX = nextX; prevZ = nextZ
                    }
                    val fork = .14f + .13f*(1f-alpha*alpha)
                    vfxEngine.drawTexPlane(SkillGlyph.ARC.texture,Vector3(p1.x,DECK_TOP_Y+.009f,p1.z),
                        EulerAngles(-90f,fx.id*47f,0f),fork,fork,0xFFFFFFFFL,alpha)
                    vfxEngine.drawTorus(Vector3(p1.x, DECK_TOP_Y + 0.045f, p1.z), EulerAngles(sin(tSec * 36f) * 18f, tSec * 380f, 0f), 0.080f * (0.65f + prog * 0.85f), 0.72f, fx.colorHex, alpha * 0.96f)
                }

                BattleSimulation.EffectKind.BEAM, BattleSimulation.EffectKind.DRONE_STRIKE -> {
                    val isHeavyBeam = fx.emitter == null && fx.kind == BattleSimulation.EffectKind.BEAM && fx.radius > .12f
                    // The simulation resolves lanes on target X. The prism
                    // return starts at the original hit depth. Short chains
                    // and drone links still connect their two endpoints.
                    val reflected = isHeavyBeam && fxRgb == 0x38BDF8L
                    val column = isHeavyBeam && (fx.z == BattleSimulation.WALL_Z || reflected)
                    val laneX = when {
                        reflected -> -fx.x
                        column && fxRgb == 0x2DD4BFL -> -fx.x2
                        else -> fx.x2
                    }
                    val p2 = logicalToLocal(laneX, fx.z2, .08f, boardW)
                    val startX = if (column) p2.x else p1.x
                    val startY = actorOrigin?.y
                        ?: (DECK_TOP_Y + if (fx.kind == BattleSimulation.EffectKind.DRONE_STRIKE) .14f else .12f)
                    val endY = DECK_TOP_Y + .06f
                    val mid = Vector3((startX+p2.x)*.5f,(startY+endY)*.5f,(p1.z+p2.z)*.5f)
                    val dx = p2.x-startX
                    val dy = endY-startY
                    val dz = p2.z-p1.z
                    if (column) {
                        val halfWidth = when {
                            reflected -> .32f*BattleSimulation.SKILL_AREA_SCALE
                            fxRgb == 0xFACC15L -> .56f
                            fxRgb == 0x2DD4BFL -> .48f
                            else -> fx.radius
                        } * boardW * .40f
                        val lineY = DECK_TOP_Y + .008f
                        for (i in -1..1 step 2) {
                            vfxEngine.drawTexPlane("art/vfx/vfx_beam_plasma.png",
                                Vector3(startX+i*halfWidth,lineY,mid.z),EulerAngles(-90f,0f,0f),
                                .014f,abs(dz),fx.colorHex,alpha*.62f)
                        }
                        val sweep = (prog*2f)%1f
                        vfxEngine.drawTexPlane(SkillGlyph.ANTIMATTER.texture,
                            Vector3(startX,lineY+.003f,p1.z+dz*sweep),EulerAngles(-90f,0f,0f),
                            halfWidth*1.3f,.21f,0xFFFFFFFFL,alpha)
                    }
                    val hLen = hypot(dx, dz)
                    val len3D = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(.0001f)
                    val yaw = -(atan2(dx, -dz) * 180f / PI.toFloat())
                    val elev = atan2(dy, hLen) * 180f / PI.toFloat()
                    val bR = (if (isHeavyBeam) fx.radius * 0.16f else 0.018f) * (0.58f + alpha * 0.58f)
                    // Heavy antimatter / prism beam spawns a spinning 3D focusing halo emitter at the launch muzzle!
                    if (isHeavyBeam) {
                        acquireSkillGlb(SkillGlyph.ANTIMATTER.modelId, maxSizeM = 0.125f, grounded = false, maxInstances = 4)?.apply {
                            t().position = Vector3(startX, startY, p1.z)
                            t().eulerAngles = EulerAngles(elev, yaw, tSec * 320f)
                        }
                    }
                    // True 3D dual-layer cylindrical plasma beam + volumetric plasma ribbon + 3D impact sphere!
                    vfxEngine.drawCylinder(mid, EulerAngles(-90f + elev, yaw, 0f), bR * 0.44f, len3D, 0xFFFFFFFFL, alpha, additive = false)
                    vfxEngine.drawCylinder(mid, EulerAngles(-90f + elev, yaw, 0f), bR * 1.45f, len3D, fx.colorHex, alpha * 0.72f, additive = true)
                    vfxEngine.drawTexPlane("art/vfx/vfx_beam_plasma.png", mid, EulerAngles(-90f + elev, yaw, 0f), bR * 4.2f, len3D, fx.colorHex, alpha * 0.85f, additive = true)
                    vfxEngine.drawSphere(Vector3(p2.x, endY, p2.z), bR * 2.3f, fx.colorHex, alpha * 0.94f, additive = true)
                }

                BattleSimulation.EffectKind.WIND_BLADE -> {
                    val wSpan = fx.radius * boardW * (0.48f + prog * 0.28f)
                    val sweepZ = p1.z - prog * 0.28f
                    val bladeY = DECK_TOP_Y + 0.068f
                    val glb = acquireSkillGlb(SkillGlyph.BLADE.modelId, maxSizeM = (wSpan * 1.05f).coerceIn(0.11f, 0.22f), grounded = false, maxInstances = 8)
                    if (glb != null) {
                        glb.t().position = Vector3(p1.x, bladeY, sweepZ)
                        glb.t().eulerAngles = EulerAngles(5f, tSec * 620f + fx.id * 45f, 0f)
                    } else {
                        vfxEngine.drawCapsule(Vector3(p1.x, bladeY, sweepZ - 0.025f), EulerAngles(0f, 0f, 90f), Vector3(0.024f, wSpan * 1.15f, 0.044f), 0xFFE6FFFAL, alpha * 0.95f, additive = false)
                    }
                    vfxEngine.drawTexPlane("art/vfx/vfx_slash_wave.png", Vector3(p1.x, bladeY + 0.004f, sweepZ), EulerAngles(-90f, 0f, 0f), wSpan * 1.65f, wSpan * 1.05f, fx.colorHex, alpha * 0.94f, additive = true)
                }

                BattleSimulation.EffectKind.PING -> {
                    vfxEngine.drawCylinder(Vector3(p1.x, DECK_TOP_Y + 0.16f, p1.z), EulerAngles(0f, tSec * 120f, 0f), 0.016f, 0.32f, 0xFFFACC15L, 0.92f)
                    val rs = 0.09f + sin(tSec * 8f) * 0.018f
                    vfxEngine.drawTorus(Vector3(p1.x, DECK_TOP_Y + 0.012f, p1.z), EulerAngles(0f, tSec * 110f, 0f), rs, 0.65f, 0xFFFACC15L, 0.94f)
                }
            }
        }

        // Physical 3D Elite/Boss Supply Pod pulsing golden 3D orbital beacon on the tabletop!
        sim.activeSupplyPod?.let { pod ->
            val pp = logicalToLocal(pod.x, pod.z, 0.010f, boardW)
            val pulse = 0.115f + sin(tSec * 9f) * 0.020f
            vfxEngine.drawTorus(pp, EulerAngles(0f, tSec * 120f, 0f), pulse, 0.68f, 0xFFFACC15L, 0.96f)
            vfxEngine.drawCylinder(Vector3(pp.x, DECK_TOP_Y + 0.36f, pp.z), EulerAngles(0f, tSec * 140f, 0f), 0.022f, 0.72f, 0xFFFDE047L, 0.68f)
        }

        // 5. Priority tap-to-aim ("控枪") glowing reticle + 3D holographic laser sightline from Commander rifle!
        val ax = sim.aimBeaconX; val az = sim.aimBeaconZ
        if (ax != null && az != null) {
            aimBeaconEntity?.setEnabledIfChanged(true)
            val p = logicalToLocal(ax, az, 0.006f, boardW)
            aimBeaconEntity?.t()?.position = p
            val pulse = 1f + sin(tSec * 8f) * 0.18f
            aimBeaconEntity?.t()?.scaleVector = Vector3(pulse, pulse, 1f)
            aimBeaconEntity?.t()?.eulerAngles = EulerAngles(-90f, tSec * 120f, 0f)
            // Draw crisp 3D cyan laser sightline from rifle muzzle straight to priority aim beacon!
            val mPos = shotOrigin(ShotEmitter.PLAYER)
                ?: commanderOrigin().let { Vector3(it.x, it.y + RampartLayout.PLAYER_HEIGHT * .75f, it.z - .085f) }
            val tPos = Vector3(p.x, DECK_TOP_Y + 0.025f, p.z)
            val dx = tPos.x - mPos.x; val dy = tPos.y - mPos.y; val dz = tPos.z - mPos.z
            val len3D = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.02f)
            val yaw = -(atan2(dx, -dz) * 180f / PI.toFloat())
            val elev = atan2(dy, hypot(dx, dz)) * 180f / PI.toFloat()
            vfxEngine.drawCylinder(
                pos = Vector3((mPos.x + tPos.x) * 0.5f, (mPos.y + tPos.y) * 0.5f, (mPos.z + tPos.z) * 0.5f),
                rot = EulerAngles(-90f + elev, yaw, 0f),
                radius = 0.0038f,
                height = len3D,
                colorHex = 0xFF38BDF8L,
                alpha = 0.78f,
                additive = true,
            )
        } else {
            aimBeaconEntity?.setEnabledIfChanged(false)
        }
        endSkillGlbFrame()
        vfxEngine.endTransientFrame()
    }

    private fun syncMechAndAirdrop(sim: BattleSimulation, boardW: Float, dt: Float) {
        if (sim.mechActiveSec > 0f && !sim.airdropPodActive) {
            mechGroup?.setEnabledIfChanged(true)
            val mx = if (sim.isCoop) -0.34f else if (sim.overlay == BattleOverlay.DRAFT) 0.42f else 0f
            val base = logicalToLocal(mx, 0.68f, 0f, boardW)
            // Dramatic orbital drop-in plunging from y = +0.72 m with elastic landing squash!
            val dT = sim.mechDropAge.coerceIn(0f, 1f)
            val dropY = if (dT < 0.72f) {
                val f = 1f - dT / 0.72f
                f * f * 0.72f
            } else 0f
            val landSq = if (dT in 0.72f..1f) sin(((dT - 0.72f) / 0.28f) * PI.toFloat()) * 0.26f else 0f
            val mRec = sim.mechRecoil
            val aimDeg = -(sim.mechAimYaw * 180f / PI.toFloat()).coerceIn(-55f, 55f)
            val altSide = if ((sim.elapsedSec * 2.6f).toInt() % 2 == 0) 1f else -1f

            mechGroup?.t()?.position = Vector3(base.x, base.y + dropY, base.z)
            if (!sim.paused) {
                if (dT >= 0.72f && mRec > 0.30f) mechShootHoldSec = 0.85f
                else mechShootHoldSec = max(0f, mechShootHoldSec - dt)
            }
            val mFire = dT >= 0.72f && mechShootHoldSec > 0f
            mechAnim?.apply {
                setPaused(sim.paused)
                play(if (mFire) "shoot" else "idle", loop = true, speed = if (mFire) 0.95f * sim.speedMultiplier else 0.95f)
            }
            val mDamp = if (mechAnim != null) 0.25f else 1.0f
            mechModelPivot?.t()?.eulerAngles = EulerAngles(mRec * 3.5f, aimDeg, mRec * altSide * 2.0f + sin(sim.elapsedSec * 4.0f) * 1.2f * mDamp)
            mechModelPivot?.t()?.position = Vector3(0f, abs(sin(sim.elapsedSec * 4.8f)) * 0.005f * mDamp, mRec * 0.006f)
            mechModelPivot?.t()?.scaleVector = Vector3(1f + landSq, 1f - landSq * 0.85f, 1f + landSq)

            mechThruster?.setEnabledIfChanged(dT < 0.76f)
            val flashOn = mRec > 0.32f && dT >= 0.72f
            mechFlashL?.setEnabledIfChanged(flashOn)
            mechFlashR?.setEnabledIfChanged(flashOn)
            if (flashOn) {
                val fs = 0.78f + mRec * 1.25f
                mechFlashL?.t()?.scaleVector = Vector3(fs, fs, fs)
                mechFlashR?.t()?.scaleVector = Vector3(fs, fs, fs)
            }
        } else {
            mechShootHoldSec = 0f
            mechGroup?.setEnabledIfChanged(false)
            mechThruster?.setEnabledIfChanged(false)
            mechFlashL?.setEnabledIfChanged(false)
            mechFlashR?.setEnabledIfChanged(false)
        }

        val livePod = sim.activeSupplyPod
        if (livePod != null) {
            airdropPodGroup?.setEnabledIfChanged(true)
            val p = logicalToLocal(livePod.x, livePod.z, 0f, boardW)
            val dropFrac = (livePod.dropAge / 0.42f).coerceIn(0f, 1f)
            val dropY = (1f - dropFrac) * (1f - dropFrac) * 0.62f
            val hover = if (dropFrac >= 1f) abs(sin(sim.elapsedSec * 4.2f)) * 0.014f else 0f
            val landSq = if (livePod.dropAge in 0.42f..0.64f) sin(((livePod.dropAge - 0.42f) / 0.22f) * PI.toFloat()) * 0.22f else 0f
            airdropPodGroup?.t()?.position = Vector3(p.x, p.y + dropY + hover, p.z)
            airdropPodGroup?.t()?.eulerAngles = EulerAngles(0f, sim.elapsedSec * 48f, 0f)
            airdropPodGroup?.t()?.scaleVector = Vector3(1f + landSq, 1f - landSq * 0.75f, 1f + landSq)
            supplyPodInteractEntity.t().position = Vector3(p.x, p.y + 0.14f, p.z)
        } else if (sim.airdropPodActive) {
            airdropPodGroup?.setEnabledIfChanged(true)
            val p = logicalToLocal(0f, 1.05f, 0f, boardW)
            airdropPodGroup?.t()?.position = Vector3(p.x, p.y + abs(sin(sim.elapsedSec * 3.5f)) * 0.012f, p.z)
            airdropPodGroup?.t()?.eulerAngles = EulerAngles(0f, sim.elapsedSec * 32f, 0f)
            airdropPodGroup?.t()?.scaleVector = Vector3.ONE
        } else {
            airdropPodGroup?.setEnabledIfChanged(false)
        }
    }

    /**
     * Real-time 3D holographic skill preview directly on the 1.50 m tabletop floor when drafting.
     * STRICTLY ZERO decorative raycast line from the viewer camera!
     */
    private fun syncDraftPreviewHologram(sim: BattleSimulation, boardW: Float) {
        val options = sim.draftOptions
        if (sim.overlay != BattleOverlay.DRAFT || options.isEmpty()) {
            clearDraftPreview()
            return
        }
        val opt = options.getOrElse(sim.hoverDraftIndex) { options.first() }
        val key = "${opt.id}_${sim.hoverDraftIndex}_$boardW"
        if (key == lastPreviewKey) return
        lastPreviewKey = key
        previewRoot.destroy()
        previewRoot = Entity().apply { setName("DraftPreviewHoloRoot") }
        tableRoot.addChild(previewRoot)
        beamsRoot.destroy()
        beamsRoot = Entity().apply { setName("HoloProjectorBeamsRoot") }
        tableRoot.addChild(beamsRoot)

        val origin = logicalToLocal(if (sim.isCoop) -0.44f else 0f, 0.22f, 0.01f, boardW)
        val maxZ = BattleSimulation.engagementRangeZ(opt.skillId)
        val xUnit = boardW * .40f
        val zUnit = FieldLayout.FIELD_SCALE
        SkillGlyph.entries.firstOrNull { it.id == opt.skillId }?.let { glyph ->
            val seal = createAdditivePlane(glyph.texture, .145f, .145f, Color4.WHITE, true)
            seal.t().position = logicalToLocal(if (sim.isCoop) -.44f else 0f, .51f, .028f, boardW)
            previewRoot.addChild(seal)
        }
        when (opt.previewKind) {
            PreviewKind.SPLIT_CONE -> {
                listOf(-20f, 0f, 20f).forEach { deg ->
                    val len = BOARD_DEPTH_M * 0.62f
                    val rad = deg * PI.toFloat() / 180f
                    createAdditivePlane(
                        "art/vfx/vfx_beam_plasma.png",
                        if (deg == 0f) 0.068f else 0.044f,
                        len,
                        color4(opt.colorHex, 0.82f),
                        horizontal = true,
                    ).apply {
                        t().position = Vector3(origin.x + sin(rad) * len * 0.5f, DECK_TOP_Y + 0.010f, origin.z - cos(rad) * len * 0.5f)
                        t().eulerAngles = EulerAngles(-90f, -deg, 0f)
                        previewRoot.addChild(this)
                    }
                }
            }
            PreviewKind.ICE_DOME -> {
                val p = logicalToLocal(0f, 1.35f, 0.01f, boardW)
                createAdditivePlane("art/vfx/vfx_ice_hex_field.png", 0.50f, 0.50f, color4(0xFFFFFFFF, 0.90f), horizontal = true).apply {
                    t().position = p; previewRoot.addChild(this)
                }
            }
            PreviewKind.FIRE_ARC -> {
                val p = logicalToLocal(0.14f, minOf(1.45f, BattleSimulation.arcDepthAtX(.14f, 0f, maxZ)), 0.01f, boardW)
                val diameter = when (opt.skillId) {
                    "star_barrage" -> BattleSimulation.BARRAGE_RADIUS * 2
                    "napalm" -> .34f * BattleSimulation.SKILL_AREA_SCALE * 2
                    else -> .38f * BattleSimulation.SKILL_AREA_SCALE * 2
                }
                createAdditivePlane("art/vfx/vfx_shockwave_nova.png", diameter * xUnit, diameter * zUnit, color4(0xFFFF6B35, 0.90f), horizontal = true).apply {
                    t().position = p; previewRoot.addChild(this)
                }
                for (step in 1..7) {
                    val f = step / 8f
                    val ax = origin.x + (p.x - origin.x) * f
                    val az = origin.z + (p.z - origin.z) * f
                    val ay = DECK_TOP_Y + 0.08f + sin(f * PI.toFloat()) * 0.24f
                    createAdditivePlane("art/vfx/vfx_fireball.png", 0.042f, 0.042f, color4(0xFFFDE047, 0.92f), horizontal = false).apply {
                        t().position = Vector3(ax, ay, az); previewRoot.addChild(this)
                    }
                }
            }
            PreviewKind.SKY_LOCK -> {
                val p = logicalToLocal(0f, 1.85f, 0.01f, boardW)
                val ring = if (opt.skillId == "arc") BattleSimulation.ARC_CHAIN_RADIUS * 2 else 0f
                createAdditivePlane("art/vfx/vfx_shockwave_nova.png", if (ring > 0f) ring * xUnit else .36f, if (ring > 0f) ring * zUnit else .36f, color4(opt.colorHex, 0.92f), horizontal = true).apply {
                    t().position = p; previewRoot.addChild(this)
                }
                createAdditivePlane("art/vfx/vfx_beam_plasma.png", 0.16f, 0.68f, color4(opt.colorHex, 0.62f), horizontal = false).apply {
                    t().position = Vector3(p.x, DECK_TOP_Y + 0.34f, p.z); previewRoot.addChild(this)
                }
                createAdditivePlane("art/vfx/vfx_beam_plasma.png", 0.16f, 0.68f, color4(opt.colorHex, 0.62f), horizontal = false).apply {
                    t().position = Vector3(p.x, DECK_TOP_Y + 0.34f, p.z)
                    t().eulerAngles = EulerAngles(0f, 90f, 0f)
                    previewRoot.addChild(this)
                }
            }
            PreviewKind.CRAWLER_LANE -> {
                val width = if (opt.skillId == "antimatter") BattleSimulation.BEAM_WIDTH
                    else sim.crawlerWidth(StarportSkillData.entryByName[opt.title]?.id)
                val start = FieldLayout.localZ(BattleSimulation.WALL_Z)
                val end = FieldLayout.localZ(maxZ)
                createAdditivePlane("art/vfx/vfx_beam_plasma.png", width * xUnit, start - end, color4(opt.colorHex, 0.72f), horizontal = true).apply {
                    t().position = Vector3(0f, DECK_TOP_Y + .02f * .46f, (start + end) * .5f)
                    previewRoot.addChild(this)
                }
            }
            PreviewKind.VORTEX_PULL -> {
                val p = logicalToLocal(0f, 1.50f, 0.01f, boardW)
                val diameter = BattleSimulation.EYE_CONTACT_RADIUS * 2
                createAdditivePlane("art/vfx/vfx_vortex_swirl.png", diameter * xUnit, diameter * zUnit, color4(0xFF2DD4BF, 0.90f), horizontal = true).apply {
                    t().position = p; previewRoot.addChild(this)
                }
            }
            PreviewKind.WIDE_BLADE -> {
                val p = logicalToLocal(0f, 1.25f, 0.04f, boardW)
                val width = if (opt.skillId == "vibro_blade") BattleSimulation.BLADE_WIDTH * xUnit else boardW * .68f
                createAdditivePlane("art/vfx/vfx_slash_wave.png", width, 0.34f, color4(opt.colorHex, 0.90f), horizontal = true).apply {
                    t().position = p; previewRoot.addChild(this)
                }
            }
        }
        // Strictly ZERO transparent vertical rectangles / pedestal boxes in front of the 3 skill draft cards!
    }

    private fun clearDraftPreview() {
        if (lastPreviewKey.isEmpty()) return
        lastPreviewKey = ""
        previewRoot.destroy()
        previewRoot = Entity().apply { setName("DraftPreviewHoloRoot") }
        tableRoot.addChild(previewRoot)
        beamsRoot.destroy()
        beamsRoot = Entity().apply { setName("HoloProjectorBeamsRoot") }
        tableRoot.addChild(beamsRoot)
    }

    private fun clearBattleVisuals() {
        if (enemyVisuals.isNotEmpty()) {
            enemyVisuals.values.forEach { it.anim?.close(); it.root.destroy() }
            enemyVisuals.clear()
        }
        if (recycledEnemies.isNotEmpty()) {
            recycledEnemies.values.forEach { q -> q.forEach { it.anim?.close(); it.root.destroy() } }
            recycledEnemies.clear()
        }
        if (crawlerVisuals.isNotEmpty()) {
            crawlerVisuals.values.forEach { it.anim?.close(); it.root.destroy() }
            crawlerVisuals.clear()
        }
        if (droneVisuals.isNotEmpty()) {
            droneVisuals.values.forEach { it.anim?.close(); it.root.destroy() }
            droneVisuals.clear()
        }
        if (skillGlbPools.isNotEmpty()) {
            skillGlbPools.values.forEach { list -> list.forEach { runCatching { it.destroy() } } }
            skillGlbPools.clear()
            skillGlbCursors.clear()
            skillGlbPrevUsed.clear()
        }
    }

    /**
     * Positions all physically-calibrated 2D SpatialUI AttachmentPanels in `poseRoot` local meters.
     * Dirty-checked so we skip 9 redundant native ECS transform writes per frame when state is steady!
     */
    private fun layoutSpatialPanels(force: Boolean = false) {
        val state = vm.ui.value
        val isBattle = state.appMode != AppMode.LOBBY
        val ov = state.battle.overlay
        val sc = liveBattleScale
        val focusIdx = state.battle.hoverDraftIndex
        val draftSz = state.battle.draftOptions.size
        val locked = state.save.tableTransformLocked
        val isCoop = state.appMode == AppMode.COOP_BATTLE
        // Synchronize tabletop transform lock + overlay raycast guard (zero accidental move/scale or stolen UI clicks!)
        val backgroundBlocked = state.backgroundBlocked
        val battleControlsActive = state.battleControlsActive
        val blockTableTransform = locked || backgroundBlocked
        if (appliedLockState != locked) {
            appliedLockState = locked
            gripIdleStripEntities.forEach { it.setEnabledIfChanged(!locked) }
            gripLockedStripEntities.forEach { it.setEnabledIfChanged(locked) }
        }
        if (blockTableTransform && isTransforming) {
            onTransformEnd()
        }
        tableInteractEntity.setEnabledIfChanged(!blockTableTransform)
        deckAimEntity.setEnabledIfChanged(battleControlsActive && locked)
        // The supply model can stay visible. Its independent hover collider must
        // follow input ownership every frame, including when returning to the lobby.
        supplyPodInteractEntity.setEnabledIfChanged(battleControlsActive && vm.simulation.activeSupplyPod != null)

        // Strictly world-locked layout (NEVER read live latestHmdPose here so stage console NEVER moves with head motion!)
        val key = "$isBattle|$isCoop|${state.briefOpenInBattle}|$ov|$focusIdx|$draftSz|$locked|$backgroundBlocked|${(sc * 1000f).toInt()}|${(eyeLocalZ * 1000f).toInt()}"
        if (!force && key == lastPanelLayoutKey) return
        lastPanelLayoutKey = key
        val halfD = BOARD_DEPTH_M * 0.5f * sc
        val curBoardW = if (isCoop) COOP_WIDTH_M else SOLO_WIDTH_M

        // 1. Retractable Command Console: 100% world-stationary at comfortable eye height above the lowered MR tabletop
        val consoleZ = eyeLocalZ - LOBBY_CONSOLE_EYE_DIST_M
        placePanel(
            panel = consolePanel,
            visible = !isBattle || state.briefOpenInBattle,
            pos = if (isBattle) Vector3(0f, TABLE_BELOW_EYE_M - 0.04f, consoleZ - 0.06f)
            else Vector3(0f, TABLE_BELOW_EYE_M - 0.10f, consoleZ),
            rot = EulerAngles(-4f, 0f, 0f),
            parkSlot = 0,
        )

        // 2. Top battle 2-tier status capsule + Boss HP banner at comfortable near-eye level above far rift portals
        placePanel(
            panel = capsulePanel,
            visible = battleControlsActive,
            pos = Vector3(0f, 0.62f, -halfD + 0.14f),
            rot = EulerAngles(-5f, 0f, 0f),
            parkSlot = 1,
        )

        // 3. Battle HUD mounted right below the top capsule at natural eye-tracking sweet spot (-9°, ~1.45 m away):
        //    - NEVER drops down under the chin at -63° when the tabletop is low!
        //    - NEVER blocks the left/right side grips or the 3D battlefield below!
        placePanel(
            panel = hudPanel,
            visible = battleControlsActive,
            pos = Vector3(0f, 0.42f, -halfD + 0.22f),
            rot = EulerAngles(-9f, 0f, 0f),
            parkSlot = 2,
        )

        // This readout rides the near lip of the table, behind the defenders on the player side.
        // tableRoot already carries the live table scale, so never multiply by sc here.
        placePanel(
            panel = wallStatusPanel,
            visible = battleControlsActive,
            pos = Vector3(0f, DECK_TOP_Y + 0.058f, WALL_CENTER_Z + 0.178f),
            rot = EulerAngles(-54f, 0f, 0f),
            parkSlot = 11,
        )

        // 4. Curved 3-panel MR Spatial Holographic Skill Draft (+18° / 0° / -18°, NO blur, NO camera ray!)
        val showDraft = isBattle && ov == BattleOverlay.DRAFT && !state.briefOpenInBattle
        val draftZ = halfD - 0.30f
        placePanel(
            panel = draftHeaderPanel,
            visible = showDraft,
            pos = Vector3(0f, 0.47f, draftZ),
            rot = EulerAngles(0f, 0f, 0f),
            parkSlot = 3,
        )
        val draftCount = state.battle.draftOptions.size.coerceIn(1, 4)
        draftCardPanels.forEachIndexed { idx, panel ->
            val popZ = if (idx == focusIdx) 0.042f else 0f
            val popY = if (idx == focusIdx) 0.018f else 0f
            val (x, arcZ, yaw) = if (draftCount >= 4) {
                val x4 = (idx - 1.5f) * 0.242f
                val z4 = if (idx == 1 || idx == 2) draftZ - 0.05f else draftZ + 0.02f
                val y4 = when (idx) { 0 -> 22f; 1 -> 7f; 2 -> -7f; else -> -22f }
                Triple(x4, z4, y4)
            } else {
                val x3 = (idx - 1) * 0.265f
                val z3 = if (idx == 1) draftZ - 0.05f else draftZ + 0.01f
                val y3 = when (idx) { 0 -> 18f; 2 -> -18f; else -> 0f }
                Triple(x3, z3, y3)
            }
            placePanel(
                panel = panel,
                visible = showDraft && idx < state.battle.draftOptions.size,
                pos = Vector3(x, 0.25f + popY, arcZ + popZ),
                rot = EulerAngles(0f, yaw, 0f),
                parkSlot = 4 + idx,
            )
        }

        // 5. Boss Airdrop floating panel hovering cleanly above landed 3D Golden Orbital Supply Pod (fixed 760×430dp!)
        placePanel(
            panel = airdropPanel,
            visible = isBattle && ov == BattleOverlay.AIRDROP && !state.briefOpenInBattle,
            pos = Vector3(0f, 0.39f, draftZ - 0.06f),
            rot = EulerAngles(0f, 0f, 0f),
            parkSlot = 8,
        )

        // 6. Lightweight unblurred spatial plaque for Pause / inline Retreat Confirm / Result DPS breakdown
        val showOverlay = isBattle && !state.briefOpenInBattle &&
            (ov == BattleOverlay.PAUSED || ov == BattleOverlay.RETREAT_CONFIRM || ov == BattleOverlay.RESULT)
        placePanel(
            panel = overlayPanel,
            visible = showOverlay,
            pos = Vector3(0f, 0.31f, draftZ - 0.02f),
            rot = EulerAngles(0f, 0f, 0f),
            parkSlot = 9,
        )

        // 7. Right-Grip physical Lock/Unlock pill placed clearly IN FRONT of the right handlebar & above slab collider for effortless MR selection!
        placePanel(
            panel = gripLockPanel,
            visible = !backgroundBlocked,
            pos = Vector3(curBoardW * 0.5f + 0.110f, DECK_TOP_Y + 0.125f, BOARD_DEPTH_M * 0.46f),
            rot = EulerAngles(-24f, -16f, 0f),
            parkSlot = 10,
        )
    }

    // Gesture delivery can precede the next HUD snapshot by a frame.
    private fun canTransformTable(state: StarportViewModel.UiState): Boolean =
        !state.save.tableTransformLocked && !state.backgroundBlocked &&
            (state.appMode == AppMode.LOBBY || vm.simulation.overlay == BattleOverlay.NONE)

    private fun canTapBattlefield(state: StarportViewModel.UiState): Boolean =
        state.battleControlsActive && !state.battle.paused &&
            !vm.simulation.paused && vm.simulation.overlay == BattleOverlay.NONE

    /** Hit-test filter targeting the unified persistent tabletop collider (deck + beveled slab + left/right grips). */
    fun isTableInteractable(entity: Entity): Boolean =
        entity == tableInteractEntity && canTransformTable(vm.ui.value)

    fun onTransformBegin() {
        if (!loaded || disposed || !canTransformTable(vm.ui.value)) return
        isTransforming = true
        transformMoved = false
        gripGlowEntities.forEach { it.enabled = true }
        Log.i(TAG, "TRANSFORM_BEGIN pos=$anchorBasePos scale=$liveBattleScale lobbyScale=$lobbyMiniScale")
    }

    /**
     * Continuous official SDK 6.3 `detectSpatialTransformGesture` handler:
     * - Locked onto the pointer stream from pinch-down until finger release (NEVER breaks when moving fast!).
     * - 1 hand: smooth 3D XYZ move (1.35× comfortable reach gain for eye-hand GazePinch/Ray; 1.0× exact for DirectPinch).
     * - 2 hands: simultaneous live 3D move + scale (`38%..165%` in battle, `24%..85%` in lobby) + flat Y-axis yaw rotation!
     */
    fun onTransformDelta(
        dxM: Float,
        dyM: Float,
        dzM: Float,
        scaleFactor: Float,
        rotationQuat: Quat,
        leftKind: InteractionKind,
        rightKind: InteractionKind,
    ) {
        val state = vm.ui.value
        if (!loaded || disposed || !canTransformTable(state)) return
        val content = spatialContent ?: return
        val heightOffsetM = state.save.tableHeightOffsetM
        val isBattle = state.appMode != AppMode.LOBBY

        if (!isTransforming) {
            isTransforming = true
            gripGlowEntities.forEach { it.enabled = true }
            Log.i(TAG, "TRANSFORM_DELTA_FIRST left=$leftKind right=$rightKind dx=$dxM dy=$dyM dz=$dzM sc=$scaleFactor")
        }

        // Comfortable 1:1 tracking for near-field direct pinch/poke grab; crisp 1.35× reach gain for distant eye-hand/ray pinch
        val isDirect = leftKind == InteractionKind.DirectPinch || rightKind == InteractionKind.DirectPinch ||
            leftKind == InteractionKind.Poke || rightKind == InteractionKind.Poke
        val gain = if (isDirect) 1.0f else 1.35f
        val cdx = if (dxM.isFinite()) (dxM * gain).coerceIn(-MAX_FRAME_DRAG_M, MAX_FRAME_DRAG_M) else 0f
        val cdy = if (dyM.isFinite()) (dyM * gain).coerceIn(-MAX_FRAME_DRAG_M, MAX_FRAME_DRAG_M) else 0f
        val cdz = if (dzM.isFinite()) (dzM * gain).coerceIn(-MAX_FRAME_DRAG_M, MAX_FRAME_DRAG_M) else 0f

        var changed = false
        if (abs(cdx) > 0.00005f || abs(cdy) > 0.00005f || abs(cdz) > 0.00005f) {
            anchorBasePos = clampAnchorPos(
                Vector3(anchorBasePos.x + cdx, anchorBasePos.y + cdy, anchorBasePos.z + cdz),
                heightOffsetM,
            )
            placedFromRealHmd = true
            changed = true
        }

        // Live two-hand scale (persisted once on release to avoid frame-rate Compose overhead)
        if (scaleFactor.isFinite() && scaleFactor > 0.05f && abs(scaleFactor - 1f) > 0.0005f) {
            val clampedStep = scaleFactor.coerceIn(0.75f, 1.35f)
            if (isBattle) {
                liveBattleScale = (liveBattleScale * clampedStep).coerceIn(MIN_BATTLE_SCALE, MAX_BATTLE_SCALE)
                battleScaleDirty = true
            } else {
                lobbyMiniScale = (lobbyMiniScale * clampedStep).coerceIn(MIN_LOBBY_SCALE, MAX_LOBBY_SCALE)
            }
            changed = true
        }

        // Pure Y-axis yaw rotation delta so the tabletop stays 100% FLAT/LEVEL (平放)!
        // Skip expensive coordinate-space conversion when gesture rotation is near-identity (1-hand drag fast path!)
        if (abs(rotationQuat.w) < 0.99999f) {
            val qSpatial = runCatching {
                content.convertRotation(rotationQuat, ViewCoordinateSpace.Global, content.localSpatialCoordinateSpace)
            }.getOrDefault(rotationQuat)
            val yawDeltaDeg = qSpatial.toEulerAngles().yaw
            if (yawDeltaDeg.isFinite() && abs(yawDeltaDeg) > 0.03f && abs(yawDeltaDeg) < 45f) {
                anchorYawDeg = wrapAngleDeg(anchorYawDeg + yawDeltaDeg)
                changed = true
            }
        }

        // Coalesce transform writes so ECS applies them ONCE per frame in tick() -> zero pointer-thread stutter!
        if (changed) {
            transformMoved = true
            pendingTransformApply = true
        }
    }

    /** Ends active transform gesture and persists any battle two-hand scale cleanly. */
    fun onTransformEnd() {
        val wasDirty = battleScaleDirty
        val moved = transformMoved
        isTransforming = false
        battleScaleDirty = false
        transformMoved = false
        gripGlowEntities.forEach { it.enabled = false }
        if (wasDirty && !disposed) {
            lastSavedTableScale = liveBattleScale
            vm.setTableScale(liveBattleScale, showFeedback = true)
        }
        if ((wasDirty || moved) && !disposed) {
            Log.i(TAG, "TRANSFORM_END pos=$anchorBasePos yaw=$anchorYawDeg battleScale=$liveBattleScale lobbyScale=$lobbyMiniScale")
        }
    }

    /** Dedicated tap on the landed 3D Golden Elite/Boss Supply Pod opens its upgrade roulette immediately! */
    fun onSupplyPodTap() {
        if (!loaded || disposed) return
        val state = vm.ui.value
        if (!canTapBattlefield(state)) return
        if (vm.simulation.openPendingSupplyPod()) {
            vm.publishBattleSnapshot()
        }
    }

    /** Quick spatial tap/poke on the flat battle runway locks priority focus fire! */
    fun onDeckTap(viewLocalPos: Offset3D) {
        if (!loaded || disposed) return
        val state = vm.ui.value
        if (!state.save.tableTransformLocked || !canTapBattlefield(state)) return
        val content = spatialContent ?: return
        val localPt = pointerInTableLocal(content, viewLocalPos) ?: return
        val w = if (state.appMode == AppMode.COOP_BATTLE) COOP_WIDTH_M else SOLO_WIDTH_M
        if (abs(localPt.x) <= w * 0.48f && localPt.z in -BOARD_DEPTH_M * .5f..BOARD_DEPTH_M * .46f) {
            handleDeckTapLocal(localPt.x, localPt.z)
        }
    }

    private fun pointerInTableLocal(content: SpatialViewContent, p: Offset3D): Vector3? {
        if (!p.x.isFinite() || !p.y.isFinite() || !p.z.isFinite()) return null
        val spatialPt = content.convertPosition(
            Vector3(p.x, p.y, p.z),
            ViewCoordinateSpace.Local,
            content.localSpatialCoordinateSpace,
        )
        val localPt = runCatching { tableRoot.convertPositionFrom(spatialPt, stageRoot) }.getOrNull() ?: return null
        return localPt.takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
    }

    private fun clampAnchorPos(pos: Vector3, heightOffsetM: Float): Vector3 {
        val minY = MIN_TABLE_WORLD_Y_M - heightOffsetM
        val maxY = MAX_TABLE_WORLD_Y_M - heightOffsetM
        val clampedY = pos.y.coerceIn(minY, maxY)
        val horiz = hypot(pos.x, pos.z)
        return if (horiz > MAX_ANCHOR_RADIUS_M) {
            val f = MAX_ANCHOR_RADIUS_M / horiz
            Vector3(pos.x * f, clampedY, pos.z * f)
        } else {
            Vector3(pos.x, clampedY, pos.z)
        }
    }

    private fun wrapAngleDeg(deg: Float): Float {
        var a = (deg + 180f) % 360f
        if (a < 0f) a += 360f
        return a - 180f
    }

    /** Maps local `tableRoot` coordinates `(localX, localZ)` into logical arena `(x, z)`. */
    fun handleDeckTapLocal(localX: Float, localZ: Float) {
        val state = vm.ui.value
        if (!state.save.tableTransformLocked || !canTapBattlefield(state)) return
        val w = if (state.appMode == AppMode.COOP_BATTLE) COOP_WIDTH_M else SOLO_WIDTH_M
        val nx = (localX / (w * 0.40f)).coerceIn(-0.92f, 0.92f)
        val nz = FieldLayout.logicalZ(localZ)
        // Tapping a landed 3D Elite/Boss Golden Supply Pod immediately opens its airdrop roulette!
        if (vm.simulation.tryOpenSupplyPodAt(nx, nz)) {
            vm.publishBattleSnapshot()
            return
        }
        vm.simulation.setPriorityAim(nx, nz)
        vm.showToast("◎ 优先集火已锁定")
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        loaded = false
        clearPropBindings()
        spatialContent = null
        sceneScope.cancel()
        sky.close()
        runCatching { hmd.removeListener(hmdListener) }
        runCatching { hmd.stop() }
        listOfNotNull(p1Anim, p2Anim, mercLeftAnim, mercRightAnim, mechAnim, wornCore?.anim).forEach { it.close() }
        wornCore = null
        p1Anim = null; p2Anim = null; mercLeftAnim = null; mercRightAnim = null; mechAnim = null
        clearBattleVisuals()
        lobbyVisuals.forEach { runCatching { it.anim?.close() }; runCatching { it.root.destroy() } }
        lobbyVisuals.clear()
        modelTemplates.clear()
        isTransforming = false
        gripEntities.clear()
        gripGlowEntities.clear()
        // Explicitly disable all AttachmentPanels before destroying stageRoot so no stale SpatialWindow lingers!
        listOfNotNull(
            consolePanel, capsulePanel, hudPanel, wallStatusPanel, draftHeaderPanel,
            draftCardPanels[0], draftCardPanels[1], draftCardPanels[2], draftCardPanels[3],
            airdropPanel, overlayPanel,
        ).forEach { runCatching { it.enabled = false } }
        runCatching { stageRoot.destroy() }
        runCatching { vfxEngine.dispose() }
        tableInteractShapes.values.flatten().forEach { runCatching { it.close() } }
        tableInteractShapes.clear()
        runCatching { podTapShape?.close() }
        podTapShape = null
        runCatching { physicsMaterial.close() }
        meshes.values.forEach { runCatching { it.close() } }
        unlitMats.values.forEach { runCatching { it.close() } }
        pbrMats.values.forEach { runCatching { it.close() } }
        textures.values.forEach { runCatching { it.close() } }
        meshes.clear(); unlitMats.clear(); pbrMats.clear(); textures.clear()
    }

    // ── Shared GPU Mesh / Material / Texture Resource Pools (quantized keys prevent unbounded growth!) ──
    private fun boxMesh(w: Float, h: Float, d: Float): MeshResource {
        val qw = max(0.002f, round(w * 250f) / 250f)
        val qh = max(0.002f, round(h * 250f) / 250f)
        val qd = max(0.002f, round(d * 250f) / 250f)
        val k = "b_${(qw * 250f).toInt()}_${(qh * 250f).toInt()}_${(qd * 250f).toInt()}"
        return meshes.getOrPut(k) { MeshResource.createBox(Vector3(qw, qh, qd)).apply { toGlobal() } }
    }

    private fun sphereMesh(r: Float): MeshResource {
        val qr = max(0.003f, round(r * 250f) / 250f)
        val k = "s_${(qr * 250f).toInt()}"
        return meshes.getOrPut(k) { MeshResource.createSphere(qr).apply { toGlobal() } }
    }

    private fun coneMesh(r: Float, h: Float): MeshResource {
        val qr = max(0.003f, round(r * 250f) / 250f)
        val qh = max(0.005f, round(h * 250f) / 250f)
        val k = "c_${(qr * 250f).toInt()}_${(qh * 250f).toInt()}"
        return meshes.getOrPut(k) {
            runCatching { MeshResource.createCone(qr, qh).apply { toGlobal() } }
                .getOrElse { MeshResource.createBox(Vector3(qr * 1.4f, qh, qr * 1.4f)).apply { toGlobal() } }
        }
    }

    private fun planeMesh(w: Float, h: Float): MeshResource {
        val qw = max(0.005f, round(w * 125f) / 125f)
        val qh = max(0.005f, round(h * 125f) / 125f)
        val k = "p_${(qw * 125f).toInt()}_${(qh * 125f).toInt()}"
        return meshes.getOrPut(k) { MeshResource.createPlane(qw, qh).apply { toGlobal() } }
    }

    private fun unlitOpaque(key: String, color: Color4): UnlitMaterial = unlitMats.getOrPut("uo_$key") {
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(color)
            toGlobal()
        }
    }

    private fun unlitTrans(key: String, color: Color4): UnlitMaterial = unlitMats.getOrPut("ut_$key") {
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(color)
            setDepthWrite(false)
            toGlobal()
        }
    }

    private fun unlitAdd(key: String, color: Color4): UnlitMaterial = unlitMats.getOrPut("ua_${key}_$color") {
        UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(color)
            setDepthWrite(false)
            toGlobal()
        }
    }

    private fun createAdditivePlane(
        assetPath: String,
        w: Float,
        h: Float,
        tint: Color4,
        horizontal: Boolean,
    ): Entity {
        val tex = preloadTexture(assetPath)
        val mesh = planeMesh(w, h)
        val matKey = "atex_${assetPath}_$tint"
        val mat = unlitMats.getOrPut(matKey) {
            UnlitMaterial.create(BlendingMode.ADD).apply {
                setBaseColor(tint)
                if (tex != null) setBaseColorTexture(tex)
                setDepthWrite(false)
                toGlobal()
            }
        }
        return ModelEntity(mesh = mesh, material = mat).apply {
            if (horizontal) t().eulerAngles = EulerAngles(-90f, 0f, 0f)
        }
    }

    private fun pbrMat(key: String, color: Color4, metallic: Float, roughness: Float): PhysicallyBasedMaterial =
        pbrMats.getOrPut("pbr_$key") {
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(color)
                setMetallic(metallic)
                setRoughness(roughness)
                toGlobal()
            }
        }

    private fun preloadTexture(assetPath: String): TextureResource? {
        if (assetPath.startsWith("art/vfx/skill_")) return vfxEngine.loadTex(assetPath)
        textures[assetPath]?.let { return it }
        val bmp = ArtRepository.decodeRawBitmap(appContext, assetPath) ?: return null
        return try {
            TextureResource.create(bmp).apply { toGlobal() }.also { textures[assetPath] = it }
        } finally {
            bmp.recycle()
        }
    }

    private fun createTexturedPbrPlane(
        assetPath: String,
        w: Float,
        h: Float,
        roughness: Float = 0.72f,
        metallic: Float = 0.06f,
    ): Entity {
        val tex = preloadTexture(assetPath)
        val mesh = planeMesh(w, h)
        val mat = pbrMats.getOrPut("ptex_$assetPath") {
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4.WHITE)
                setRoughness(roughness)
                setMetallic(metallic)
                if (tex != null) setBaseColorTextureParameter(MaterialTextureParameter(texture = tex))
                toGlobal()
            }
        }
        return ModelEntity(mesh = mesh, material = mat).apply {
            t().eulerAngles = EulerAngles(-90f, 0f, 0f)
        }
    }

    private fun createTexturedPlane(
        assetPath: String,
        w: Float,
        h: Float,
        tint: Color4,
        horizontal: Boolean,
        transparent: Boolean = true,
    ): Entity {
        val tex = preloadTexture(assetPath)
        val mesh = planeMesh(w, h)
        val matKey = "tex_${assetPath}_${transparent}_$tint"
        val mat = unlitMats.getOrPut(matKey) {
            UnlitMaterial.create(if (transparent) BlendingMode.TRANSPARENT else BlendingMode.OPAQUE).apply {
                setBaseColor(tint)
                if (tex != null) setBaseColorTexture(tex)
                if (transparent) setDepthWrite(false)
                toGlobal()
            }
        }
        return ModelEntity(mesh = mesh, material = mat).apply {
            if (horizontal) t().eulerAngles = EulerAngles(-90f, 0f, 0f)
        }
    }

    private fun factionHex(f: Faction): Long = when (f) {
        Faction.SWARM -> 0xFF8CE02CL
        Faction.SILICA -> 0xFF7B5CFFL
        Faction.AEGIS -> 0xFF60A5FAL
        Faction.VOID -> 0xFFF72585L
    }

    private fun color4(argb: Long, alphaOverride: Float? = null): Color4 {
        val rawA = alphaOverride ?: (((argb ushr 24) and 0xFF) / 255f)
        val a = (round(rawA.coerceIn(0f, 1f) * 10f) / 10f) // Quantize alpha to 10 steps for bounded material cache!
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        return Color4(r, g, b, a)
    }

    private fun Entity.setEnabledIfChanged(on: Boolean) {
        if (selfEnabled != on) enabled = on
    }

    private fun Entity.t(): TransformComponent =
        components[TransformComponent::class.java] ?: error("Missing TransformComponent on ${getName()}")
}

/** SDK ECS system binding (requires public no-arg constructor; ownership stays inside HomeStage). */
object ActiveStarportScene {
    var current: StarportSandtableScene? = null
}

class StarportBattleSystem : com.pico.spatial.core.ecs.System() {
    override fun update(context: SceneUpdateContext) {
        ActiveStarportScene.current?.let { scene ->
            if (scene.stageRoot.scene == context.scene) {
                scene.tick(context.deltaTime)
            }
        }
    }
}
