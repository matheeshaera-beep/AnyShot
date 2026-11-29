package com.anyshot.app

import com.anyshot.app.data.PerceptualHash
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerceptualHashTest {

    @Test
    fun identicalAndNearIdenticalGridsClusterAsDuplicates() {
        val baseGrid = IntArray(72) { idx ->
            val x = idx % 9
            val y = idx / 9
            ((x * 24) + (y * 6)).coerceAtMost(255)
        }
        val slightlyNoisy = baseGrid.clone().apply {
            // Flip just 1 horizontal transition in row 0
            this[0] = 240
            this[1] = 10
        }
        val invertedGrid = IntArray(72) { idx -> 255 - baseGrid[idx] }

        val h1 = PerceptualHash.computeFromLuminanceGrid(baseGrid)
        val h2 = PerceptualHash.computeFromLuminanceGrid(slightlyNoisy)
        val h3 = PerceptualHash.computeFromLuminanceGrid(invertedGrid)

        assertEquals(0, PerceptualHash.hammingDistance(h1, h1))
        assertTrue(PerceptualHash.areNearDuplicates(h1, h2))
        assertFalse(PerceptualHash.areNearDuplicates(h1, h3))

        val clusters = PerceptualHash.findDuplicateClusters(
            listOf(101L to h1, 102L to h2, 103L to h3)
        )
        assertEquals(1, clusters.size)
        assertEquals(listOf(101L, 102L), clusters.first())
    }
}
