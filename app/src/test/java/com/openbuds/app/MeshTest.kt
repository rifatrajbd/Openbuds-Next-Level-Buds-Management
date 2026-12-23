package com.openbuds.app

import com.openbuds.app.three.CaseStyle
import com.openbuds.app.three.Mesh
import com.openbuds.app.three.Shapes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshTest {
    /** Watertight means every edge is walked once in each direction. */
    @Test fun shapesAreClosedAndFaceOutwards() = runBlocking {
        for (style in CaseStyle.entries) for ((part, mesh) in Shapes.of(style).all.withIndex()) {
            val name = "$style part $part"
            assertTrue(name, mesh.indices.isNotEmpty())
            val edges = HashMap<Pair<Int, Int>, Int>()
            var agree = 0
            val v = mesh.vertices
            for (t in mesh.indices.indices step 3) {
                val (a, b, c) = List(3) { mesh.indices[t + it].toInt() and 0xFFFF }
                for (edge in listOf(a to b, b to c, c to a)) edges.merge(edge, 1, Int::plus)
                fun p(i: Int, axis: Int) = v[i * Mesh.STRIDE + axis]
                val u = FloatArray(3) { p(b, it) - p(a, it) }
                val w = FloatArray(3) { p(c, it) - p(a, it) }
                val dot = (u[1] * w[2] - u[2] * w[1]) * p(a, 3) + (u[2] * w[0] - u[0] * w[2]) * p(a, 4) +
                    (u[0] * w[1] - u[1] * w[0]) * p(a, 5)
                if (dot >= 0) agree++
            }
            assertEquals(name, 0, edges.count { (edge, n) -> edges[edge.second to edge.first] != n })
            assertTrue("$name: $agree", agree > mesh.indices.size / 3 * 0.97)
        }
    }
}
