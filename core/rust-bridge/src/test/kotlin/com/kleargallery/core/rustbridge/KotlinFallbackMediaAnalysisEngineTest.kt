package com.kleargallery.core.rustbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KotlinFallbackMediaAnalysisEngineTest {

    @Test
    fun `sharp checkerboard scores much higher than flat image`() {
        val dim = 64
        val flat = IntArray(dim * dim) { 128 }
        val sharp = IntArray(dim * dim) { idx ->
            val x = idx % dim
            val y = idx / dim
            if (((x / 4) + (y / 4)) % 2 == 0) 255 else 0
        }

        val flatBlur = KotlinFallbackMediaAnalysisEngine.computeBlurScoreFromLuma(flat, dim, dim)
        val sharpBlur = KotlinFallbackMediaAnalysisEngine.computeBlurScoreFromLuma(sharp, dim, dim)

        assertTrue("Flat blur should be near 0", flatBlur < 1f)
        assertTrue("Sharp checkerboard should have high Laplacian variance", sharpBlur > 1000f)
    }

    @Test
    fun `duplicate clustering groups close hashes and selects sharpest photo`() {
        val items = listOf(
            HashedMediaInput(1L, 0b1010_1010L, 45f, 4000, 3000, 2_000_000, 1000L),
            HashedMediaInput(2L, 0b1010_1011L, 320f, 4000, 3000, 2_100_000, 2000L),
            HashedMediaInput(3L, 0b1010_1000L, 110f, 4000, 3000, 1_900_000, 3000L),
            HashedMediaInput(4L, -1L, 400f, 4000, 3000, 2_500_000, 4000L),
        )

        val clusters = KotlinFallbackMediaAnalysisEngine.clusterDuplicatesPure(
            items = items,
            maxHammingDistance = 4,
            maxTimeWindowSec = null,
        )

        assertEquals(1, clusters.size)
        assertEquals(2L, clusters.first().bestMediaId)
        assertEquals(3, clusters.first().memberIds.size)
        assertEquals(2L, clusters.first().memberIds.first())
    }
}
