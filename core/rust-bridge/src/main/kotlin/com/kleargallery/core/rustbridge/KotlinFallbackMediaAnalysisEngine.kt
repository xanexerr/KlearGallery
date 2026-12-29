package com.kleargallery.core.rustbridge

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ln1p
import kotlin.math.max

/**
 * Pure Kotlin fallback implementing the exact same dHash (9x8), Laplacian blur variance (128x128),
 * and Union-Find Hamming clustering algorithms as `rust-core/gallery-core`.
 *
 * Used automatically when `libgallery_core.so` has not been built yet via `scripts/build-rust.ps1`.
 */
class KotlinFallbackMediaAnalysisEngine : MediaAnalysisEngine {

    override val engineName: String = "kotlin-fallback/0.1.0"
    override val isNativeRust: Boolean = false

    override suspend fun analyzeFdBatch(inputs: List<FdAnalysisInput>): List<AnalysisResult> =
        withContext(Dispatchers.Default) {
            inputs.map { input ->
                var pfd: ParcelFileDescriptor? = null
                try {
                    pfd = ParcelFileDescriptor.adoptFd(input.fd)
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = 4
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val bitmap = BitmapFactory.decodeFileDescriptor(pfd.fileDescriptor, null, opts)
                    if (bitmap == null) {
                        AnalysisResult(input.mediaId, null, null, "Failed to decode bitmap from fd")
                    } else {
                        try {
                            analyzeBitmap(input.mediaId, bitmap)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                } catch (t: Throwable) {
                    AnalysisResult(input.mediaId, null, null, t.message ?: "Decode error")
                } finally {
                    runCatching { pfd?.close() }
                }
            }
        }

    override suspend fun analyzeEncodedBatch(inputs: List<EncodedAnalysisInput>): List<AnalysisResult> =
        withContext(Dispatchers.Default) {
            inputs.map { input ->
                try {
                    val bitmap = BitmapFactory.decodeByteArray(input.bytes, 0, input.bytes.size)
                    if (bitmap == null) {
                        AnalysisResult(input.mediaId, null, null, "Failed to decode encoded bytes")
                    } else {
                        try {
                            analyzeBitmap(input.mediaId, bitmap)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                } catch (t: Throwable) {
                    AnalysisResult(input.mediaId, null, null, t.message ?: "Decode error")
                }
            }
        }

    override suspend fun findDuplicateClusters(
        items: List<HashedMediaInput>,
        maxHammingDistance: Int,
        maxTimeWindowSec: Long?,
    ): List<DuplicateClusterResult> = withContext(Dispatchers.Default) {
        clusterDuplicatesPure(items, maxHammingDistance, maxTimeWindowSec)
    }

    private fun analyzeBitmap(mediaId: Long, bitmap: Bitmap): AnalysisResult {
        val dhashBitmap = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        val dhash = try {
            val luma9x8 = IntArray(9 * 8)
            val pixels = IntArray(9 * 8)
            dhashBitmap.getPixels(pixels, 0, 9, 0, 0, 9, 8)
            for (i in pixels.indices) {
                luma9x8[i] = rgbToLuma(pixels[i])
            }
            computeDhashFromLuma9x8(luma9x8)
        } finally {
            if (dhashBitmap !== bitmap) dhashBitmap.recycle()
        }

        val blurDim = 128
        val blurBitmap = Bitmap.createScaledBitmap(bitmap, blurDim, blurDim, true)
        val blurScore = try {
            val pixels = IntArray(blurDim * blurDim)
            blurBitmap.getPixels(pixels, 0, blurDim, 0, 0, blurDim, blurDim)
            val luma = IntArray(blurDim * blurDim) { i -> rgbToLuma(pixels[i]) }
            computeBlurScoreFromLuma(luma, blurDim, blurDim)
        } finally {
            if (blurBitmap !== bitmap) blurBitmap.recycle()
        }

        return AnalysisResult(
            mediaId = mediaId,
            dhash = dhash,
            blurScore = blurScore,
            error = null,
        )
    }

    companion object {
        private fun rgbToLuma(argb: Int): Int {
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            return (299 * r + 587 * g + 114 * b) / 1000
        }

        fun computeDhashFromLuma9x8(luma9x8: IntArray): Long {
            require(luma9x8.size == 72)
            var hash = 0L
            for (y in 0 until 8) {
                val rowOffset = y * 9
                for (x in 0 until 8) {
                    if (luma9x8[rowOffset + x] > luma9x8[rowOffset + x + 1]) {
                        hash = hash or (1L shl (y * 8 + x))
                    }
                }
            }
            return hash
        }

        fun computeBlurScoreFromLuma(luma: IntArray, width: Int, height: Int): Float {
            if (width < 3 || height < 3) return 0f
            var sum = 0.0
            var sumSq = 0.0
            val count = ((width - 2) * (height - 2)).toDouble()

            for (y in 1 until height - 1) {
                val row = y * width
                val up = (y - 1) * width
                val down = (y + 1) * width
                for (x in 1 until width - 1) {
                    val center = luma[row + x].toDouble()
                    val lap = luma[up + x] + luma[down + x] + luma[row + x - 1] + luma[row + x + 1] - 4.0 * center
                    sum += lap
                    sumSq += lap * lap
                }
            }

            val mean = sum / count
            return max(0.0, (sumSq / count) - (mean * mean)).toFloat()
        }

        fun clusterDuplicatesPure(
            items: List<HashedMediaInput>,
            maxHammingDistance: Int,
            maxTimeWindowSec: Long?,
        ): List<DuplicateClusterResult> {
            val n = items.size
            if (n < 2) return emptyList()

            val sorted = items.sortedBy { it.dateTakenMs }
            val windowMs = maxTimeWindowSec?.times(1000L)

            val parent = IntArray(n) { it }
            val rank = ByteArray(n)

            fun find(start: Int): Int {
                var x = start
                while (parent[x] != x) {
                    parent[x] = parent[parent[x]]
                    x = parent[x]
                }
                return x
            }

            fun union(a: Int, b: Int) {
                val ra = find(a)
                val rb = find(b)
                if (ra == rb) return
                when {
                    rank[ra] < rank[rb] -> parent[ra] = rb
                    rank[ra] > rank[rb] -> parent[rb] = ra
                    else -> {
                        parent[rb] = ra
                        rank[ra] = (rank[ra] + 1).toByte()
                    }
                }
            }

            for (i in 0 until n) {
                val a = sorted[i]
                for (j in i + 1 until n) {
                    val b = sorted[j]
                    if (windowMs != null && (b.dateTakenMs - a.dateTakenMs) > windowMs) {
                        break
                    }
                    if (java.lang.Long.bitCount(a.dhash xor b.dhash) <= maxHammingDistance) {
                        union(i, j)
                    }
                }
            }

            val groups = HashMap<Int, MutableList<Int>>()
            for (i in 0 until n) {
                groups.getOrPut(find(i)) { mutableListOf() }.add(i)
            }

            return groups.values
                .filter { it.size >= 2 }
                .map { memberIndices ->
                    val bestIdx = memberIndices.maxBy { idx -> qualityScore(sorted[idx]) }
                    val bestId = sorted[bestIdx].mediaId
                    val newestTs = memberIndices.maxOf { sorted[it].dateTakenMs }
                    val orderedIds = memberIndices
                        .map { sorted[it].mediaId }
                        .sortedBy { if (it == bestId) 0 else 1 }
                    newestTs to DuplicateClusterResult(bestMediaId = bestId, memberIds = orderedIds)
                }
                .sortedByDescending { it.first }
                .map { it.second }
        }

        private fun qualityScore(item: HashedMediaInput): Double {
            val blur = ln1p(max(0f, item.blurScore).toDouble()) * 2.0
            val pixels = ln1p(max(1, item.width).toDouble() * max(1, item.height).toDouble())
            val size = ln1p(max(1L, item.sizeBytes).toDouble()) * 0.25
            return blur + pixels + size
        }
    }
}
