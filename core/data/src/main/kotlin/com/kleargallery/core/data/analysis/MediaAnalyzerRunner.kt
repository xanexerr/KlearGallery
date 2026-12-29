package com.kleargallery.core.data.analysis

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import com.kleargallery.core.data.local.MediaDao
import com.kleargallery.core.data.local.MediaItemEntity
import com.kleargallery.core.rustbridge.EncodedAnalysisInput
import com.kleargallery.core.rustbridge.FdAnalysisInput
import com.kleargallery.core.rustbridge.HashedMediaInput
import com.kleargallery.core.rustbridge.MediaAnalysisEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

data class AnalysisProgress(
    val isRunning: Boolean = false,
    val processedCount: Int = 0,
    val clustersFound: Int = 0,
    val engineName: String = "",
    val isNativeRust: Boolean = false,
)

/**
 * Feeds unanalyzed photos from Room into [MediaAnalysisEngine] (Native Rust or Kotlin fallback)
 * in batches of 64, then updates duplicate clusters.
 */
class MediaAnalyzerRunner(
    private val context: Context,
    private val mediaDao: MediaDao,
    private val engine: MediaAnalysisEngine,
) {
    private val mutex = Mutex()
    private val _progress = MutableStateFlow(
        AnalysisProgress(
            engineName = engine.engineName,
            isNativeRust = engine.isNativeRust,
        ),
    )
    val progress: StateFlow<AnalysisProgress> = _progress.asStateFlow()

    suspend fun analyzePendingAndCluster(
        maxBatches: Int = 100,
        maxHammingDistance: Int = DEFAULT_MAX_HAMMING,
    ) = mutex.withLock {
        withContext(Dispatchers.IO) {
            var totalProcessed = 0
            _progress.value = AnalysisProgress(
                isRunning = true,
                processedCount = 0,
                clustersFound = _progress.value.clustersFound,
                engineName = engine.engineName,
                isNativeRust = engine.isNativeRust,
            )

            try {
                repeat(maxBatches) {
                    val batch = mediaDao.getUnanalyzedImages(
                        targetVersion = CURRENT_ANALYSIS_VERSION,
                        limit = BATCH_SIZE,
                    )
                    if (batch.isEmpty()) return@repeat

                    processBatch(batch)
                    totalProcessed += batch.size
                    _progress.value = _progress.value.copy(processedCount = totalProcessed)
                }

                val clustersCount = reclusterInternal(maxHammingDistance)

                _progress.value = _progress.value.copy(
                    isRunning = false,
                    processedCount = totalProcessed,
                    clustersFound = clustersCount,
                )
            } finally {
                if (_progress.value.isRunning) {
                    _progress.value = _progress.value.copy(isRunning = false)
                }
            }
        }
    }

    suspend fun reclusterOnly(maxHammingDistance: Int) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val clustersCount = reclusterInternal(maxHammingDistance)
            _progress.value = _progress.value.copy(clustersFound = clustersCount)
        }
    }

    private suspend fun reclusterInternal(maxHammingDistance: Int): Int {
        val hashed = mediaDao.getAllHashedActiveImages().mapNotNull { entity ->
            val hash = entity.dhash ?: return@mapNotNull null
            HashedMediaInput(
                mediaId = entity.mediaId,
                dhash = hash,
                blurScore = entity.blurScore ?: 0f,
                width = entity.width,
                height = entity.height,
                sizeBytes = entity.sizeBytes,
                dateTakenMs = entity.dateTakenMs,
            )
        }

        val clusters = engine.findDuplicateClusters(
            items = hashed,
            maxHammingDistance = maxHammingDistance,
            maxTimeWindowSec = null,
        )

        mediaDao.replaceDuplicateGroups(
            groups = clusters.map { it.bestMediaId to it.memberIds },
            timestampMs = System.currentTimeMillis(),
        )
        return clusters.size
    }

    private suspend fun processBatch(batch: List<MediaItemEntity>) {
        val fdInputs = mutableListOf<FdAnalysisInput>()
        val encodedInputs = mutableListOf<EncodedAnalysisInput>()
        val failedIds = mutableListOf<Long>()

        for (item in batch) {
            val uri = Uri.parse(item.contentUri)
            val isDirectRustFormat = item.mimeType.equals("image/jpeg", ignoreCase = true) ||
                item.mimeType.equals("image/png", ignoreCase = true) ||
                item.mimeType.equals("image/webp", ignoreCase = true)

            if (isDirectRustFormat) {
                val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
                if (pfd != null) {
                    fdInputs += FdAnalysisInput(mediaId = item.mediaId, fd = pfd.detachFd())
                } else {
                    failedIds += item.mediaId
                }
            } else {
                // HEIC / AVIF / RAW: let Android's hardware decoder produce a compact 256x256 JPEG thumbnail.
                val bytes = runCatching {
                    val bmp = context.contentResolver.loadThumbnail(uri, Size(256, 256), null)
                    try {
                        ByteArrayOutputStream().use { baos ->
                            bmp.compress(Bitmap.CompressFormat.JPEG, 85, baos)
                            baos.toByteArray()
                        }
                    } finally {
                        bmp.recycle()
                    }
                }.getOrNull()

                if (bytes != null) {
                    encodedInputs += EncodedAnalysisInput(mediaId = item.mediaId, bytes = bytes)
                } else {
                    failedIds += item.mediaId
                }
            }
        }

        val results = buildList {
            if (fdInputs.isNotEmpty()) addAll(engine.analyzeFdBatch(fdInputs))
            if (encodedInputs.isNotEmpty()) addAll(engine.analyzeEncodedBatch(encodedInputs))
        }

        for (res in results) {
            mediaDao.updateAnalysisResult(
                mediaId = res.mediaId,
                dhash = res.dhash,
                blurScore = res.blurScore,
                analysisVersion = CURRENT_ANALYSIS_VERSION,
            )
        }
        for (id in failedIds) {
            mediaDao.updateAnalysisResult(
                mediaId = id,
                dhash = null,
                blurScore = null,
                analysisVersion = CURRENT_ANALYSIS_VERSION,
            )
        }
    }

    companion object {
        const val CURRENT_ANALYSIS_VERSION = 1
        private const val BATCH_SIZE = 64
        private const val DEFAULT_MAX_HAMMING = 7
    }
}
