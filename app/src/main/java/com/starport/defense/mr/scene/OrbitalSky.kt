package com.starport.defense.mr.scene

import android.util.Log
import com.starport.defense.mr.state.SkyTransition
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.SortAsUIElementComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hmd.HMDPose
import kotlinx.coroutines.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val SKY_RADIUS_M = 18f
internal const val SKY_BANDS = 48
private const val TAG = "StarportSky"
private const val PREVIEW = "art/deck/galaxy_preview.jpg"
private const val DETAIL = "art/deck/galaxy_16k.ktx"

/** One head-centred, world-oriented panorama. Only the scalar dial value crosses threads. */
internal class OrbitalSky(private val root: Entity, private val scope: CoroutineScope) {
    private val transition = SkyTransition()
    private class Layer(val model: ModelEntity, val mat: UnlitMaterial) {
        private var alpha = -1f

        fun setAlpha(value: Float) {
            if (value == alpha) return
            if (value > 0f) mat.setOpacity(value)
            if ((value > 0f) != (alpha > 0f)) model.enabled = value > 0f
            alpha = value
        }

        fun bind(parameter: MaterialTextureParameter) {
            mat.setBaseColorTextureParameter(parameter)
            mat.setBaseColor(Color4.WHITE)
            if (alpha > 0f) mat.setOpacity(alpha)
        }
    }

    private var entity: Entity? = null
    private var full: Layer? = null
    private val bands = ArrayList<Layer>(SKY_BANDS)
    private var texture: TextureResource? = null
    private var loader: Job? = null
    private var detailRequested = false
    private var detailBound = false
    private var idleSeconds = 0f
    private var lastAmount = -1f

    fun update(dt: Float, head: HMDPose?, target: Int) {
        // Prewarm the cut meshes and 2K preview on attach. Keep them disabled at zero.
        if (loader == null) loader = scope.launch {
            try {
                val (model, rings) = withContext(Dispatchers.Default) {
                    val sphere = galaxyMesh()
                    sphere to splitSkyBands(sphere, SKY_BANDS, SKY_RADIUS_M)
                }
                val group = Entity().apply {
                    setName("OrbitalStarportSkyDome")
                    enabled = false
                    root.addChild(this)
                }
                entity = group
                full = createLayer(group, model, "Galaxy360")
                // Spread native mesh creation across frames, keeping the dome off until ready.
                for ((index, ring) in rings.withIndex()) {
                    if (index % 8 == 0 && index != 0) delay(12)
                    bands.add(createLayer(group, ring, "GalaxyRing$index"))
                }
                bindTexture(PREVIEW)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Cannot create panorama", e)
            }
        }
        // Do not spend the fade on IO. From a cold start the first visible frame must
        // be as dim as a warm start, even if texture loading took several seconds.
        val amount = if (texture == null) 0f else transition.advance(target, dt)
        if (target == 0 && amount == 0f) {
            entity?.let { if (it.selfEnabled) it.enabled = false }
            // Keep the light preview ready for the next sweep. Drop the 76 MiB KTX
            // after an idle delay, and avoid unloading all the meshes on every trip.
            idleSeconds += dt
            if ((detailRequested || detailBound) && idleSeconds >= 4f && loader?.isCompleted == true) {
                idleSeconds = 0f
                detailRequested = false
                if (detailBound) loader = scope.launch { bindTexture(PREVIEW) }
            }
            return
        }
        idleSeconds = 0f
        val dome = entity ?: return
        // A small movement near passthrough should not allocate the full panorama.
        if (!detailRequested && !detailBound && loader?.isCompleted == true && (amount >= .15f || texture == null)) {
            detailRequested = true
            loader = scope.launch { bindTexture(DETAIL) }
        }
        if (texture == null) return
        if (amount != lastAmount) {
            // At full immersion the original uncut sphere is a single draw. During a
            // sweep only the visible bands draw, and only feathered opacities change.
            val directional = amount < 1f && bands.size == SKY_BANDS
            full?.setAlpha(if (directional) 0f else skyOpacity(amount))
            for (i in bands.indices) {
                bands[i].setAlpha(if (directional) skyBandOpacity(amount, i) else 0f)
            }
            lastAmount = amount
        }
        head?.position?.let { p ->
            if (p.x.isFinite() && p.y.isFinite() && p.z.isFinite()) {
                dome.components[TransformComponent::class.java]?.position = Vector3(p.x, p.y, p.z)
            }
        }
        if (!dome.selfEnabled) dome.enabled = true
    }

    private fun createLayer(parent: Entity, model: MeshModel, layerName: String): Layer {
        val mesh = MeshResource.createWithMeshModel(model, name = layerName)
        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(.008f, .014f, .045f, 1f))
            setOpacity(0f)
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(false)
        }
        val node = ModelEntity(mesh, mat).apply {
            setName(layerName)
            enabled = false
            components.set(SortAsUIElementComponent(-SKY_RADIUS_M))
            parent.addChild(this)
        }
        return Layer(node, mat)
    }

    private suspend fun bindTexture(asset: String) {
        var pending: TextureResource? = null
        try {
            // Never decode the 16K surface to a 512 MiB Android bitmap. KTX carries its own mips.
            withContext(Dispatchers.IO) {
                pending = TextureResource.load(asset, option = TextureCreateOption().apply {
                    mipmapMode = TextureMipmapMode.NONE
                    colorSpace = TextureColorSpace.SRGB
                    textureEncoding = TextureEncoding.SRGB
                })
            }
            val next = checkNotNull(pending)
            check(next.valid) { "Invalid texture $asset" }
            val dome = checkNotNull(full)
            next.toGlobal()
            val parameter = MaterialTextureParameter(next, MaterialTextureSampler().apply {
                sWrapMode = SamplerWrapMode.REPEAT
                tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
                minFilter = if (asset.endsWith(".ktx")) SamplerMinFilter.LINEAR_MIPMAP_LINEAR
                    else SamplerMinFilter.LINEAR
            })
            // All bands share a single texture allocation. Change resolution without moving the edge.
            dome.bind(parameter)
            for (layer in bands) layer.bind(parameter)
            val previous = texture
            texture = next
            detailBound = asset == DETAIL
            pending = null
            previous?.close()
            Log.i(TAG, "Panorama ready: $asset")
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            // Keep the bound preview under pressure. A new attempt requires a full return to MR.
            Log.w(TAG, "Insufficient memory for $asset", e)
        } catch (e: Exception) {
            Log.w(TAG, "Keeping current background after failing to load $asset", e)
        } finally {
            // Includes cancellation between native IO finishing and the main-thread continuation.
            runCatching { pending?.close() }
        }
    }

    fun close() {
        loader?.cancel()
        loader = null
        detailRequested = false
        detailBound = false
        // The entity owns its mesh and material. Only the active texture is persistent.
        runCatching { entity?.destroy() }
        runCatching { texture?.close() }
        entity = null
        bands.clear()
        full = null
        texture = null
        lastAmount = -1f
    }
}

/**
 * Ring zero faces stage forward (-Z). When lowering immersion, the room appears
 * behind the player first, then along the sides, finally at the table. The soft
 * edge stays in stage coordinates so looking behind never makes the sky swivel.
 */
internal fun skyBandOpacity(level: Float, index: Int): Float {
    val angle = (index + .5f) / SKY_BANDS
    val feather = .72f
    return skyOpacity((level * (1f + feather) - angle) / feather)
}


internal fun skyOpacity(level: Float): Float {
    val t = level.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Centre of the equirectangular image faces -Z. The rear seam has distinct UVs at identical positions. */
internal fun galaxyMesh(): MeshModel {
    val columns = 128
    val rows = 64
    val stride = columns + 1
    val positions = ArrayList<Vector3>(stride * (rows + 1))
    val uv = ArrayList<Vector2>(stride * (rows + 1))
    val indices = ArrayList<Int>(columns * (rows - 1) * 6)
    for (j in 0..rows) {
        val v = j.toFloat() / rows
        val latitude = (.5 - v) * PI
        val radius = if (j == 0 || j == rows) 0f else SKY_RADIUS_M * cos(latitude).toFloat()
        val y = SKY_RADIUS_M * sin(latitude).toFloat()
        for (i in 0..columns) {
            val u = i.toFloat() / columns
            val longitude = ((if (i == columns) 0f else u) - .5) * 2 * PI
            positions.add(Vector3(radius * sin(longitude).toFloat(), y, -radius * cos(longitude).toFloat()))
            uv.add(Vector2(u, v))
            if (j == rows || i == columns) continue
            val a = j * stride + i
            val b = a + stride
            if (j > 0) {
                indices.add(a)
                indices.add(b)
                indices.add(a + 1)
            }
            if (j < rows - 1) {
                indices.add(a + 1)
                indices.add(b)
                indices.add(b + 1)
            }
        }
    }
    return MeshModel(positions, indices, uv0 = uv)
}
