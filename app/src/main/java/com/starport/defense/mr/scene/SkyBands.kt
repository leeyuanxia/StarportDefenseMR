package com.starport.defense.mr.scene

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/** Partition the original triangles, from -Z to +Z. No projection back onto the sphere. */
internal fun splitSkyBands(model: MeshModel, count: Int, radius: Float): List<MeshModel> {
    require(count > 0 && radius.isFinite() && radius > 0f)
    if (count == 1) return listOf(model)
    val uv = requireNotNull(model.uv0)
    val cuts = FloatArray(count + 1) { (-radius * cos(it * PI / count)).toFloat() }
    // Eliminate round-off slivers where a cut passes through an existing grid vertex.
    val vertices = model.positions.map { p ->
        val k = cuts.binarySearch(p.z)
        if (k >= 0) p else {
            val i = -k - 1
            val z = when {
                i <= count && abs(p.z - cuts[i]) < radius * 1e-7f -> cuts[i]
                i > 0 && abs(p.z - cuts[i - 1]) < radius * 1e-7f -> cuts[i - 1]
                else -> p.z
            }
            if (z == p.z) p else Vector3(p.x, p.y, z)
        }
    }
    val bands = List(count) { SkyBand() }
    val indices = model.triangleIndices
    val polygon = IntArray(6)
    for (start in indices.indices step 3) {
        val a = indices[start]
        val b = indices[start + 1]
        val c = indices[start + 2]
        val low = minOf(vertices[a].z, vertices[b].z, vertices[c].z)
        val high = maxOf(vertices[a].z, vertices[b].z, vertices[c].z)
        val k = cuts.binarySearch(low)
        var band = (if (k < 0) -k - 2 else k).coerceIn(0, count - 1)
        do {
            val mesh = bands[band]
            val lo = cuts[band]
            val hi = cuts[band + 1]
            var n = 0
            // Walk each original edge in winding order, emitting only its portion in this slab.
            var i = c
            for (j in start..start + 2) {
                val end = indices[j]
                val z = vertices[i].z
                val w = vertices[end].z
                if (z >= lo && z <= hi) polygon[n++] = mesh.vertex(i, vertices[i], uv[i])
                if (z < w) {
                    if (z < lo && w > lo) polygon[n++] = mesh.cut(i, end, lo, false, vertices, uv)
                    if (z < hi && w > hi) polygon[n++] = mesh.cut(i, end, hi, true, vertices, uv)
                } else {
                    if (w < hi && z > hi) polygon[n++] = mesh.cut(end, i, hi, true, vertices, uv)
                    if (w < lo && z > lo) polygon[n++] = mesh.cut(end, i, lo, false, vertices, uv)
                }
                i = end
            }
            for (j in 2 until n) {
                mesh.indices.add(polygon[0])
                mesh.indices.add(polygon[j - 1])
                mesh.indices.add(polygon[j])
            }
            band++
        } while (band < count && high > cuts[band])
    }
    return bands.map { MeshModel(it.positions, it.indices, uv0 = it.tex) }
}

private class SkyBand {
    val positions = ArrayList<Vector3>()
    val tex = ArrayList<Vector2>()
    val indices = ArrayList<Int>()
    private val cache = HashMap<Long, Int>()

    fun vertex(id: Int, p: Vector3, uv: Vector2) = cache.getOrPut(id.toLong()) {
        positions.add(p)
        tex.add(uv)
        positions.lastIndex
    }

    // Always interpolate from lower to higher Z for bit-identical boundaries. Index keys
    // preserve distinct U=0 and U=1 vertices at the rear seam and distinct pole UVs.
    fun cut(i: Int, j: Int, z: Float, upper: Boolean, points: List<Vector3>, uv: List<Vector2>): Int {
        val edge = ((i + 1L) shl 32) or j.toLong()
        return cache.getOrPut(if (upper) edge.inv() else edge) {
            val a = points[i]
            val b = points[j]
            val t = (z.toDouble() - a.z) / (b.z.toDouble() - a.z)
            fun mix(x: Float, y: Float) = (x + (y.toDouble() - x) * t).toFloat()
            positions.add(Vector3(mix(a.x, b.x), mix(a.y, b.y), z))
            tex.add(Vector2(mix(uv[i].x, uv[j].x), mix(uv[i].y, uv[j].y)))
            positions.lastIndex
        }
    }
}
