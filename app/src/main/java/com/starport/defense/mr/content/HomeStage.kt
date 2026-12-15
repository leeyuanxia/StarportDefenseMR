package com.starport.defense.mr.content

import android.view.MotionEvent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTransformGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.LocalSpatialContainerRecenterManager
import com.pico.spatial.ui.platform.LocalStageImmersionManager
import com.pico.spatial.ui.platform.SpatialContainerRecenterListener
import com.pico.spatial.ui.platform.StageImmersionListener
import com.starport.defense.mr.domain.model.AppMode
import com.starport.defense.mr.domain.model.BattleOverlay
import com.starport.defense.mr.scene.ActiveStarportScene
import com.starport.defense.mr.scene.StarportBattleSystem
import com.starport.defense.mr.scene.StarportSandtableScene
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.state.StarportViewModelHolder
import com.starport.defense.mr.state.dialPercent
import com.starport.defense.mr.ui.battle.*
import com.starport.defense.mr.ui.console.CommandConsole
import com.starport.defense.mr.ui.theme.StarportTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private const val ID_CONSOLE = "starport_console"
private const val ID_CAPSULE = "starport_capsule"
private const val ID_HUD = "starport_hud"
private const val ID_WALL_STATUS = "starport_wall_status"
private const val ID_DRAFT_HDR = "starport_draft_hdr"
private const val ID_DRAFT_0 = "starport_draft_0"
private const val ID_DRAFT_1 = "starport_draft_1"
private const val ID_DRAFT_2 = "starport_draft_2"
private const val ID_DRAFT_3 = "starport_draft_3"
private const val ID_AIRDROP = "starport_airdrop"
private const val ID_OVERLAY = "starport_overlay"
private const val ID_GRIP_LOCK = "starport_grip_lock"

/**
 * Full Space Mixed Stage with an always-mounted sandtable.
 * Hosts:
 * - ECS-owned full-3D Tripo P1 PBR Tabletop Sandtable ([StarportSandtableScene]) anchored at
 *   real HMD eye/chest height (Stage Y=0 is the physical floor!)
 * - Physically calibrated SpatialUI AttachmentPanels measured via [LocalPhysicalLengthConverter]
 * - 3 SEPARATE physically angled (+18°/0°/-18°) curved holographic Skill Draft panels
 *   (NO dark blur backdrop, NO fake camera raycast line!)
 * - Direct spatial pointer tap-to-aim on the 3×-long runway deck.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HomeStage() {
    val context = LocalContext.current
    val converter = LocalPhysicalLengthConverter.current
    val recenterManager = LocalSpatialContainerRecenterManager.current
    val immersionManager = LocalStageImmersionManager.current
    val vm = remember { StarportViewModelHolder.obtain(context) }
    val scene = remember { StarportSandtableScene(context, vm) }
    val backgroundBlocked by remember(vm) {
        vm.ui.map { it.backgroundBlocked }.distinctUntilChanged()
    }.collectAsState(initial = vm.ui.value.backgroundBlocked)
    val battleControlsActive by remember(vm) {
        vm.ui.map { it.battleControlsActive }.distinctUntilChanged()
    }.collectAsState(initial = vm.ui.value.battleControlsActive)

    val nativeConsoleW = converter.dpToLength(1240.dp, LengthUnit.Meters)
    val nativeCapsuleW = converter.dpToLength(1040.dp, LengthUnit.Meters)
    val nativeHudW = converter.dpToLength(1040.dp, LengthUnit.Meters)
    val nativeWallW = converter.dpToLength(WALL_STATUS_WIDTH, LengthUnit.Meters)
    val nativeDraftCardW = converter.dpToLength(252.dp, LengthUnit.Meters)
    val nativeAirdropW = converter.dpToLength(760.dp, LengthUnit.Meters)
    val nativeOverlayW = converter.dpToLength(640.dp, LengthUnit.Meters)
    val nativeGripLockW = converter.dpToLength(156.dp, LengthUnit.Meters)

    // Some runtimes may expose an adjustable range in Mixed. A fixed range must
    // never reset the in-game sky value, even when returning from the system menu.
    val dial = remember(immersionManager) {
        MutableStateFlow(immersionManager.currentImmersionLevel.intValue)
    }
    DisposableEffect(immersionManager) {
        val listener = object : StageImmersionListener {
            override fun onImmersionChanged(immersionLevel: Int) {
                if (immersionLevel in 0..100) dial.value = immersionLevel
            }
        }
        immersionManager.addImmersionListener(listener)
        dial.value = immersionManager.currentImmersionLevel.intValue
        onDispose { immersionManager.removeImmersionListener(listener) }
    }
    LaunchedEffect(immersionManager, vm) {
        val low = immersionManager.immersionMinLevel
        val high = immersionManager.immersionMaxLevel
        android.util.Log.i("StarportSky", "Stage dial $low..$high at ${dial.value}")
        dial.collect { raw ->
            if (raw in low..high) {
                val percent = dialPercent(raw, low, high) ?: return@collect
                android.util.Log.i("StarportSky", "Stage dial $raw -> sky $percent")
                vm.setLocalSky(percent)
            }
        }
    }
    DisposableEffect(recenterManager, scene) {
        val listener = object : SpatialContainerRecenterListener {
            override fun onRecenter() {
                scene.onSystemRecenter()
            }
        }
        recenterManager?.register(listener)
        onDispose { recenterManager?.unregister(listener) }
    }

    DisposableEffect(context, vm) {
        val owner = context as? androidx.lifecycle.LifecycleOwner
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> vm.audioEngine.setAppForeground(true)
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> vm.audioEngine.setAppForeground(false)
                else -> Unit
            }
        }
        owner?.lifecycle?.addObserver(obs)
        onDispose {
            owner?.lifecycle?.removeObserver(obs)
        }
    }

    DisposableEffect(scene, vm) {
        val prev = ActiveStarportScene.current
        if (prev != null && prev !== scene) {
            prev.dispose()
        }
        ActiveStarportScene.current = scene
        registerSystem<StarportBattleSystem>()
        onDispose {
            if (ActiveStarportScene.current === scene) ActiveStarportScene.current = null
            unregisterSystem<StarportBattleSystem>()
            scene.dispose()
        }
    }

    val consolePanelSize = panelSize(1240.dp, 650.dp)
    val wrapPanelSize = panelSize(Dp.Unspecified, Dp.Unspecified)
    val draftCardSize = panelSize(252.dp, Dp.Unspecified)
    val airdropPanelSize = panelSize(760.dp, 430.dp) // Explicit fixed bounds so stage 0->1 animation NEVER lags hit-test!
    val overlayPanelSize = panelSize(640.dp, Dp.Unspecified)
    val gripLockPanelSize = panelSize(156.dp, 58.dp)
    val wallPanelSize = panelSize(WALL_STATUS_WIDTH, WALL_STATUS_HEIGHT)

    SpatialView(
        modifier = Modifier
            .fillMaxSize()
            .motionEventSpy { event ->
                if (event.actionMasked == MotionEvent.ACTION_CANCEL || event.flags and MotionEvent.FLAG_CANCELED != 0) {
                    scene.onTransformEnd()
                }
            }
            // Re-keying cancels a pinch captured before the dialog opened. Closing
            // starts a fresh recognizer instead of resuming the previous drag.
            .pointerInput(scene, backgroundBlocked) {
                if (backgroundBlocked) return@pointerInput
                try {
                    // Official SDK 6.3 continuous 1-hand drag + 2-hand scale/yaw-rotate recognizer bound to tableInteractEntity + child grips!
                    detectSpatialTransformGesture(
                        context = context,
                        targetedToEntity = TargetEntity.hit(scene.tableInteractEntity),
                        constraintsRotationAxis = RotationAxis3D(0f, 1f, 0f),
                        onTransformBegin = { scene.onTransformBegin() },
                        onTransformEnd = { scene.onTransformEnd() },
                        onTransformCancel = { scene.onTransformEnd() },
                    ) { value ->
                        val dxM = converter.dpToLength(value.dragAmount.x.toDp(), LengthUnit.Meters)
                        val dyM = converter.dpToLength(-value.dragAmount.y.toDp(), LengthUnit.Meters)
                        val dzM = converter.dpToLength(value.dragAmount.z.toDp(), LengthUnit.Meters)
                        scene.onTransformDelta(
                            dxM = dxM,
                            dyM = dyM,
                            dzM = dzM,
                            scaleFactor = value.scaleValue,
                            rotationQuat = value.rotation.toQuaternion(),
                            leftKind = value.leftInteractionKind,
                            rightKind = value.rightInteractionKind,
                        )
                    }
                } finally {
                    scene.onTransformEnd()
                }
            }
            .pointerInput(scene, battleControlsActive) {
                if (!battleControlsActive) return@pointerInput
                // Dedicated tap gesture ONLY on landed 3D Elite/Boss Supply Pod (NEVER competes with tabletop grab!)
                detectSpatialTapGesture(
                    context = context,
                    targetedToEntity = TargetEntity.hit(scene.supplyPodInteractEntity),
                ) {
                    scene.onSupplyPodTap()
                }
            }
            .pointerInput(scene, battleControlsActive) {
                if (!battleControlsActive) return@pointerInput
                // Dedicated tap-to-aim ("控枪") on the flat battle deck when tabletop move/scale is LOCKED!
                detectSpatialTapGesture(
                    context = context,
                    targetedToEntity = TargetEntity.hit(scene.deckAimEntity),
                ) { tap ->
                    scene.onDeckTap(tap.position)
                }
            },
        initial = { content, attachments ->
            scene.attach(
                content = content,
                panelNativeWidths = StarportSandtableScene.PanelNativeWidths(
                    consoleM = nativeConsoleW,
                    capsuleM = nativeCapsuleW,
                    hudM = nativeHudW,
                    wallM = nativeWallW,
                    draftCardM = nativeDraftCardW,
                    airdropM = nativeAirdropW,
                    overlayM = nativeOverlayW,
                    gripLockM = nativeGripLockW,
                ),
                console = attachments.entity(ID_CONSOLE),
                capsule = attachments.entity(ID_CAPSULE),
                hud = attachments.entity(ID_HUD),
                wallStatus = attachments.entity(ID_WALL_STATUS),
                draftHeader = attachments.entity(ID_DRAFT_HDR),
                draft0 = attachments.entity(ID_DRAFT_0),
                draft1 = attachments.entity(ID_DRAFT_1),
                draft2 = attachments.entity(ID_DRAFT_2),
                draft3 = attachments.entity(ID_DRAFT_3),
                airdrop = attachments.entity(ID_AIRDROP),
                overlay = attachments.entity(ID_OVERLAY),
                gripLock = attachments.entity(ID_GRIP_LOCK),
            )
        },
        attachments = {
            AttachmentPanel(
                id = ID_CONSOLE,
                size = consolePanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                val showConsole by remember(vm) {
                    vm.ui.map { it.appMode == AppMode.LOBBY || it.briefOpenInBattle }.distinctUntilChanged()
                }.collectAsState(initial = true)
                if (showConsole) {
                    val state by vm.ui.collectAsState()
                    StarportTheme { CommandConsole(state, vm) }
                }
            }
            AttachmentPanel(
                id = ID_CAPSULE,
                size = wrapPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                if (battleControlsActive) {
                    val state by vm.ui.collectAsState()
                    StarportTheme { BattleTopCapsule(state, vm) }
                }
            }
            AttachmentPanel(
                id = ID_HUD,
                size = wrapPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                if (battleControlsActive) {
                    val state by vm.ui.collectAsState()
                    StarportTheme { BattleRampartHud(state, vm) }
                }
            }
            AttachmentPanel(
                id = ID_WALL_STATUS,
                size = wallPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                val wall by remember(vm) {
                    vm.ui.map { ui ->
                        if (ui.battleControlsActive) ui.battle.wallStatus() else null
                    }.distinctUntilChanged()
                }.collectAsState(initial = null)
                wall?.let { values -> StarportTheme { WallStatusStrip(values) } }
            }
            AttachmentPanel(
                id = ID_DRAFT_HDR,
                size = wrapPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                val showDraft by remember(vm) {
                    vm.ui.map { it.appMode != AppMode.LOBBY && it.battle.overlay == BattleOverlay.DRAFT && !it.briefOpenInBattle }.distinctUntilChanged()
                }.collectAsState(initial = false)
                if (showDraft) {
                    val state by vm.ui.collectAsState()
                    StarportTheme { SpatialDraftHeader(state, vm) }
                }
            }
            AttachmentPanel(
                id = ID_DRAFT_0,
                size = draftCardSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                DraftCardAttachment(vm, 0)
            }
            AttachmentPanel(
                id = ID_DRAFT_1,
                size = draftCardSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                DraftCardAttachment(vm, 1)
            }
            AttachmentPanel(
                id = ID_DRAFT_2,
                size = draftCardSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                DraftCardAttachment(vm, 2)
            }
            AttachmentPanel(
                id = ID_DRAFT_3,
                size = draftCardSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                DraftCardAttachment(vm, 3)
            }
            AttachmentPanel(
                id = ID_AIRDROP,
                size = airdropPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                val showDrop by remember(vm) {
                    vm.ui.map { it.appMode != AppMode.LOBBY && it.battle.overlay == BattleOverlay.AIRDROP && !it.briefOpenInBattle }.distinctUntilChanged()
                }.collectAsState(initial = false)
                if (showDrop) {
                    val state by vm.ui.collectAsState()
                    StarportTheme { SpatialAirdropPanel(state, vm) }
                }
            }
            AttachmentPanel(
                id = ID_OVERLAY,
                size = overlayPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                val showOv by remember(vm) {
                    vm.ui.map { s ->
                        val ov = s.battle.overlay
                        s.appMode != AppMode.LOBBY && !s.briefOpenInBattle &&
                            (ov == BattleOverlay.PAUSED || ov == BattleOverlay.RETREAT_CONFIRM || ov == BattleOverlay.RESULT)
                    }.distinctUntilChanged()
                }.collectAsState(initial = false)
                if (showOv) {
                    val state by vm.ui.collectAsState()
                    StarportTheme { BattleOverlayPlaque(state, vm) }
                }
            }
            AttachmentPanel(
                id = ID_GRIP_LOCK,
                size = gripLockPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                val locked by remember(vm) {
                    vm.ui.map { it.save.tableTransformLocked }.distinctUntilChanged()
                }.collectAsState(initial = false)
                if (!backgroundBlocked) StarportTheme {
                    GripLockPillButton(locked = locked, onToggle = {
                        if (!vm.ui.value.backgroundBlocked) vm.toggleTableTransformLock()
                    })
                }
            }
        },
    )
}

@Composable
private fun DraftCardAttachment(vm: StarportViewModel, index: Int) {
    val visibleDraft by remember(vm, index) {
        vm.ui.map { state ->
            state.battle.takeIf { battle ->
                state.appMode != AppMode.LOBBY && !state.briefOpenInBattle &&
                    battle.overlay == BattleOverlay.DRAFT && index in battle.draftOptions.indices
            }
        }.distinctUntilChanged()
    }.collectAsState(initial = null)
    val draft = visibleDraft ?: return
    // A refresh or a second pick can put a different card at the same index.
    // Capture this list now, never read the latest options from a delayed tap.
    val shown = draft.draftOptions
    key(System.identityHashCode(shown)) {
        StarportTheme {
            SpatialDraftCardPod(
                option = shown[index],
                index = index,
                focused = draft.hoverDraftIndex == index,
                onPreview = { vm.hoverDraftCard(index, shown) },
                onPick = { vm.pickDraftCard(index, shown) },
            )
        }
    }
}
