package com.openbuds.app.three

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A solid, described by the signed distance to its surface: negative inside. */
fun interface Solid {
    fun at(x: Float, y: Float, z: Float): Float
}

fun ellipsoid(cx: Float, cy: Float, cz: Float, rx: Float, ry: Float, rz: Float) = Solid { x, y, z ->
    val px = (x - cx) / rx
    val py = (y - cy) / ry
    val pz = (z - cz) / rz
    val k0 = length(px, py, pz)
    val k1 = length(px / rx, py / ry, pz / rz)
    if (k1 < 1e-5f) -min(rx, min(ry, rz)) else k0 * (k0 - 1) / k1
}

fun capsule(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, r: Float): Solid {
    val dx = bx - ax
    val dy = by - ay
    val dz = bz - az
    val len2 = dx * dx + dy * dy + dz * dz
    return Solid { x, y, z ->
        val t = (((x - ax) * dx + (y - ay) * dy + (z - az) * dz) / len2).coerceIn(0f, 1f)
        length(x - ax - t * dx, y - ay - t * dy, z - az - t * dz) - r
    }
}

fun roundBox(cx: Float, cy: Float, cz: Float, hx: Float, hy: Float, hz: Float, r: Float) = Solid { x, y, z ->
    val qx = abs(x - cx) - hx + r
    val qy = abs(y - cy) - hy + r
    val qz = abs(z - cz) - hz + r
    length(max(qx, 0f), max(qy, 0f), max(qz, 0f)) + min(max(qx, max(qy, qz)), 0f) - r
}

/** A rounded rectangle; corners below the middle use [low]. */
fun roundRect(x: Float, y: Float, hx: Float, hy: Float, high: Float, low: Float): Float {
    val r = if (y < 0) low else high
    val qx = abs(x) - hx + r
    val qy = abs(y) - hy + r
    return hypot(max(qx, 0f), max(qy, 0f)) + min(max(qx, qy), 0f) - r
}

/** Gives a flat outline thickness [half], with edges rounded by [edge]. */
fun pillow(outline: Float, depth: Float, half: Float, edge: Float): Float {
    val a = outline + edge
    val b = abs(depth) - half + edge
    return min(max(a, b), 0f) + hypot(max(a, 0f), max(b, 0f)) - edge
}

/** Union with the seam blended over [k]. */
fun blend(a: Float, b: Float, k: Float): Float {
    val h = max(k - abs(a - b), 0f) / k
    return min(a, b) - h * h * k / 4
}

/** Intersection with the edge softened over [k]. */
fun carve(a: Float, b: Float, k: Float = 0.03f) = -blend(-a, -b, k)

private fun length(x: Float, y: Float, z: Float) = sqrt(x * x + y * y + z * z)

/** Triangles with [STRIDE] floats per vertex: position, normal, and how open to light the spot is. */
class Mesh(val vertices: FloatArray, val indices: ShortArray) {
    companion object {
        const val STRIDE = 7
    }
}

/** The region of space to search for a surface. */
class Bounds(val x0: Float, val y0: Float, val z0: Float, val x1: Float, val y1: Float, val z1: Float)

/** Turns a solid into triangles ("surface nets"), then pulls every vertex exactly onto the surface. */
fun Solid.mesh(bounds: Bounds, cell: Float): Mesh {
    val nx = ceil((bounds.x1 - bounds.x0) / cell).toInt() + 1
    val ny = ceil((bounds.y1 - bounds.y0) / cell).toInt() + 1
    val nz = ceil((bounds.z1 - bounds.z0) / cell).toInt() + 1
    val stepY = nx
    val stepZ = nx * ny
    val field = FloatArray(nx * ny * nz)
    var i = 0
    for (z in 0 until nz) for (y in 0 until ny) for (x in 0 until nx) {
        field[i++] = at(bounds.x0 + x * cell, bounds.y0 + y * cell, bounds.z0 + z * cell)
    }

    val vertexOf = IntArray(field.size) { -1 }
    val out = Floats()
    var count = 0
    val g = FloatArray(3)
    for (z in 0 until nz - 1) for (y in 0 until ny - 1) for (x in 0 until nx - 1) {
        val base = x + y * stepY + z * stepZ
        var sx = 0f
        var sy = 0f
        var sz = 0f
        var crossings = 0
        for (edge in EDGES) {
            val a = field[base + (edge[0] and 1) + (edge[0] shr 1 and 1) * stepY + (edge[0] shr 2) * stepZ]
            val b = field[base + (edge[1] and 1) + (edge[1] shr 1 and 1) * stepY + (edge[1] shr 2) * stepZ]
            if ((a < 0) == (b < 0)) continue
            val t = a / (a - b)
            sx += (edge[0] and 1) + t * ((edge[1] and 1) - (edge[0] and 1))
            sy += (edge[0] shr 1 and 1) + t * ((edge[1] shr 1 and 1) - (edge[0] shr 1 and 1))
            sz += (edge[0] shr 2) + t * ((edge[1] shr 2) - (edge[0] shr 2))
            crossings++
        }
        if (crossings == 0) continue
        var px = bounds.x0 + (x + sx / crossings) * cell
        var py = bounds.y0 + (y + sy / crossings) * cell
        var pz = bounds.z0 + (z + sz / crossings) * cell
        repeat(2) {
            gradient(px, py, pz, cell * 0.2f, g)
            // A vertex may not leave its neighbourhood, or triangles would fold over.
            val d = at(px, py, pz).coerceIn(-cell / 2, cell / 2)
            px -= g[0] * d
            py -= g[1] * d
            pz -= g[2] * d
        }
        gradient(px, py, pz, cell * 0.4f, g)
        var shade = 0f
        for (tap in 1..4) {
            val h = tap * 0.05f
            shade += (h - at(px + g[0] * h, py + g[1] * h, pz + g[2] * h)).coerceAtLeast(0f) / (1 shl tap)
        }
        vertexOf[base] = count++
        out.add(px, py, pz)
        out.add(g[0], g[1], g[2])
        out.add((1 - 9f * shade).coerceIn(0.15f, 1f))
    }
    check(count <= 65_536) { "Too detailed: $count vertices" }

    val indices = ArrayList<Short>(count * 6)
    fun quad(a: Int, b: Int, c: Int, d: Int, flip: Boolean) {
        val order = if (flip) intArrayOf(a, c, b, a, d, c) else intArrayOf(a, b, c, a, c, d)
        for (n in order) indices += vertexOf[n].toShort()
    }
    for (z in 1 until nz - 1) for (y in 1 until ny - 1) for (x in 1 until nx - 1) {
        val n = x + y * stepY + z * stepZ
        val inside = field[n] < 0
        if (inside != field[n + 1] < 0) quad(n - stepY - stepZ, n - stepZ, n, n - stepY, !inside)
        if (inside != field[n + stepY] < 0) quad(n - 1 - stepZ, n - 1, n, n - stepZ, !inside)
        if (inside != field[n + stepZ] < 0) quad(n - 1 - stepY, n - stepY, n, n - 1, !inside)
    }
    return Mesh(out.toArray(), indices.toShortArray())
}

private fun Solid.gradient(x: Float, y: Float, z: Float, e: Float, into: FloatArray) {
    val gx = at(x + e, y, z) - at(x - e, y, z)
    val gy = at(x, y + e, z) - at(x, y - e, z)
    val gz = at(x, y, z + e) - at(x, y, z - e)
    val l = length(gx, gy, gz).coerceAtLeast(1e-9f)
    into[0] = gx / l
    into[1] = gy / l
    into[2] = gz / l
}

/** The twelve edges of a cube, as pairs of corner numbers whose bits are x, y, z. */
private val EDGES = buildList {
    for (a in 0..7) for (bit in intArrayOf(1, 2, 4)) if (a and bit == 0) add(intArrayOf(a, a or bit))
}.toTypedArray()

private class Floats {
    private var data = FloatArray(4096)
    private var size = 0
    fun add(vararg values: Float) {
        if (size + values.size > data.size) data = data.copyOf(data.size * 2)
        values.copyInto(data, size)
        size += values.size
    }
    fun toArray() = data.copyOf(size)
}
