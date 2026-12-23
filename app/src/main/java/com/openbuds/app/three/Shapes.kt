package com.openbuds.app.three

import kotlinx.coroutines.*
import kotlin.math.abs

/**
 * The shapes realme's cases come in. Lengths are relative to half a case's width.
 * [split] is the height where the lid starts and [back] the depth of the hinge.
 */
enum class CaseStyle(val height: Float, val split: Float, val back: Float, val restY: Float, val restZ: Float, val liesFlat: Boolean) {
    /** Flat top, round belly: Air6, T100. */
    PEBBLE(0.74f, 0.24f, 0.42f, 0.28f, 0f, false),

    /** A rounded block: T200, T300. */
    BOX(0.66f, 0.20f, 0.40f, 0.26f, 0f, false),

    /** A shallow clamshell that the buds lie down in: Air7, Air8. */
    CLAMSHELL(0.36f, 0.02f, 0.80f, 0.04f, -0.34f, true);

    fun outside(x: Float, y: Float, z: Float) = when (this) {
        // The faces bulge a little, which is what makes a glossy one catch the light.
        PEBBLE -> pillow(roundRect(x, y, 1f, height, 0.48f, 0.72f), abs(z) + 0.09f * x * x + 0.16f * y * y, back, 0.34f)
        BOX -> pillow(roundRect(x, y, 1f, height, 0.30f, 0.34f), z, back, 0.22f)
        CLAMSHELL -> pillow(roundRect(x, z, 0.95f, back, 0.34f, 0.34f), y, height, 0.2f)
    }
}

/** How one model looks in 3D. Colours are 0xRRGGBB. */
data class Look(
    val style: CaseStyle,
    val shell: Int,
    val liner: Int,
    val bud: Int = shell,
    val stem: Int = bud,
    val metallic: Float = 0f,
)

class Shapes(
    val base: Mesh, val tray: Mesh, val lid: Mesh, val lidLiner: Mesh, val light: Mesh,
    /** The left bud. The right one is its mirror image. */
    val bud: Mesh, val stem: Mesh, val tip: Mesh, val vent: Mesh,
) {
    val all get() = listOf(base, tray, lid, lidLiner, light, bud, stem, tip, vent)

    companion object {
        private const val CELL = 0.022f
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val cache = CaseStyle.entries.associateWith { scope.async(start = CoroutineStart.LAZY) { build(it) } }

        /** The buds are the same in every case. */
        private val buds = scope.async(start = CoroutineStart.LAZY) { buildBuds() }

        /** Takes a moment the first time. */
        suspend fun of(style: CaseStyle): Shapes = cache.getValue(style).await()

        private suspend fun build(style: CaseStyle): Shapes = coroutineScope {
            val split = style.split
            val wall = 0.065f
            val bottom = maxOf(split - 0.42f, -style.height + 0.09f)
            val room = Bounds(-1.08f, -style.height - 0.08f, -style.back - 0.08f, 1.08f, style.height + 0.08f, style.back + 0.08f)
            val below = Bounds(room.x0, room.y0, room.z0, room.x1, split + 0.08f, room.z1)
            val above = Bounds(room.x0, split - 0.08f, room.z0, room.x1, room.y1, room.z1)

            val hollows = listOf(-1f, 1f).map { side ->
                if (style.liesFlat) {
                    val head = ellipsoid(side * 0.46f, split, style.restZ, 0.36f, 0.21f, 0.33f)
                    val stem = capsule(side * 0.54f, split, style.restZ, side * 0.54f, split, 0.5f, 0.15f)
                    Solid { x, y, z -> blend(head.at(x, y, z), stem.at(x, y, z), 0.08f) }
                } else ellipsoid(side * 0.46f, split, 0f, 0.37f, 0.36f, 0.29f)
            }
            fun hollow(x: Float, y: Float, z: Float) = minOf(hollows[0].at(x, y, z), hollows[1].at(x, y, z))

            val base = async {
                Solid { x, y, z ->
                    val outside = style.outside(x, y, z)
                    carve(carve(outside, y - split + 0.006f, 0.05f), -maxOf(outside + wall, bottom - y), 0.05f)
                }.mesh(below, CELL)
            }
            val tray = async {
                Solid { x, y, z ->
                    val block = carve(style.outside(x, y, z) + wall - 0.004f, y - split + 0.04f)
                    carve(maxOf(block, bottom - 0.02f - y), -hollow(x, y, z), 0.05f)
                }.mesh(below, CELL)
            }
            val lid = async {
                Solid { x, y, z ->
                    val outside = style.outside(x, y, z)
                    carve(carve(outside, split + 0.006f - y, 0.05f), -(outside + wall), 0.05f)
                }.mesh(above, CELL)
            }
            val lidLiner = async {
                Solid { x, y, z ->
                    val block = carve(style.outside(x, y, z) + wall - 0.004f, split + 0.04f - y)
                    carve(block, -hollow(x, y, z), 0.05f)
                }.mesh(above, CELL)
            }
            val light = (if (style.liesFlat) roundBox(0f, -0.16f, style.back, 0.09f, 0.014f, 0.012f, 0.012f)
            else ellipsoid(0f, -0.3f, style.back - 0.012f, 0.022f, 0.022f, 0.02f)).around(0f, -0.23f, style.back, 0.12f, 0.12f, 0.05f, 0.007f)
            val (bud, stem, tip, vent) = buds.await()
            Shapes(base.await(), tray.await(), lid.await(), lidLiner.await(), light, bud, stem, tip, vent)
        }

        private suspend fun buildBuds(): List<Mesh> = coroutineScope {
            listOf(
                async { budBody.mesh(Bounds(-0.36f, -0.96f, -0.36f, 0.46f, 0.34f, 0.36f), 0.02f) },
                async {
                    roundBox(-0.05f, -0.46f, 0.17f, 0.062f, 0.33f, 0.045f, 0.044f)
                        .mesh(Bounds(-0.15f, -0.84f, 0.08f, 0.05f, -0.08f, 0.26f), 0.012f)
                },
                async {
                    val dome = ellipsoid(0.36f, 0.055f, -0.14f, 0.13f, 0.19f, 0.19f)
                    val hole = ellipsoid(0.5f, 0.07f, -0.17f, 0.09f, 0.075f, 0.075f)
                    Solid { x, y, z -> carve(dome.at(x, y, z), -hole.at(x, y, z)) }.mesh(Bounds(0.18f, -0.18f, -0.38f, 0.54f, 0.3f, 0.1f), 0.015f)
                },
                async { ellipsoid(0.02f, 0.13f, 0.215f, 0.055f, 0.02f, 0.02f).around(0.02f, 0.13f, 0.215f, 0.08f, 0.05f, 0.05f, 0.007f) },
            ).awaitAll()
        }

        private val budBody: Solid = run {
            val head = ellipsoid(0f, 0f, 0f, 0.27f, 0.25f, 0.24f)
            val nozzle = capsule(0f, 0f, 0f, 0.3f, 0.045f, -0.11f, 0.12f)
            val stem = capsule(-0.05f, -0.05f, 0.1f, -0.05f, -0.76f, 0.1f, 0.095f)
            Solid { x, y, z -> blend(blend(head.at(x, y, z), nozzle.at(x, y, z), 0.12f), stem.at(x, y, z), 0.12f) }
        }

        private fun Solid.around(x: Float, y: Float, z: Float, hx: Float, hy: Float, hz: Float, cell: Float) =
            mesh(Bounds(x - hx, y - hy, z - hz, x + hx, y + hy, z + hz), cell)
    }
}
