package com.anyshot.app.data

import android.graphics.Bitmap

/**
 * 64-bit Difference Hash (dHash) for fast, offline near-duplicate burst detection.
 * Compares horizontally adjacent grayscale pixels across a 9x8 downsampled grid.
 */
object PerceptualHash {

    const val DEFAULT_MAX_HAMMING_DISTANCE = 8

    fun computeFromBitmap(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        val luma = IntArray(9 * 8)
        for (y in 0 until 8) {
            for (x in 0 until 9) {
                val pixel = scaled.getPixel(x, y)
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                luma[y * 9 + x] = (r * 299 + g * 587 + b * 114) / 1000
            }
        }
        if (scaled !== bitmap && !scaled.isRecycled) {
            scaled.recycle()
        }
        return computeFromLuminanceGrid(luma)
    }

    /**
     * Pure JVM-testable 64-bit dHash computation from a 9x8 row-major luminance array.
     */
    fun computeFromLuminanceGrid(grid9x8: IntArray): Long {
        require(grid9x8.size == 72) { "Expected 9x8 (72) luminance grid, got ${grid9x8.size}" }
        var hash = 0L
        var bitIndex = 0
        for (y in 0 until 8) {
            val rowOffset = y * 9
            for (x in 0 until 8) {
                if (grid9x8[rowOffset + x] > grid9x8[rowOffset + x + 1]) {
                    hash = hash or (1L shl bitIndex)
                }
                bitIndex++
            }
        }
        return hash
    }

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    fun areNearDuplicates(
        a: Long,
        b: Long,
        maxDistance: Int = DEFAULT_MAX_HAMMING_DISTANCE
    ): Boolean = hammingDistance(a, b) <= maxDistance

    /**
     * Groups item IDs whose dHash values are within [maxDistance] bits of each other.
     * Returns only clusters with 2 or more screenshots.
     */
    fun findDuplicateClusters(
        hashedItems: List<Pair<Long, Long>>,
        maxDistance: Int = DEFAULT_MAX_HAMMING_DISTANCE
    ): List<List<Long>> {
        if (hashedItems.size < 2) return emptyList()
        val visited = BooleanArray(hashedItems.size)
        val clusters = mutableListOf<List<Long>>()

        for (i in hashedItems.indices) {
            if (visited[i]) continue
            val group = mutableListOf(hashedItems[i].first)
            visited[i] = true
            val anchorHash = hashedItems[i].second

            for (j in i + 1 until hashedItems.size) {
                if (!visited[j] && areNearDuplicates(anchorHash, hashedItems[j].second, maxDistance)) {
                    visited[j] = true
                    group.add(hashedItems[j].first)
                }
            }
            if (group.size >= 2) {
                clusters.add(group)
            }
        }
        return clusters
    }
}
