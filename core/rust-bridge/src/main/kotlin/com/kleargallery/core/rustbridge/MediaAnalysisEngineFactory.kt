package com.kleargallery.core.rustbridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.gallery_core.HashedMedia
import uniffi.gallery_core.ImageEncodedInput
import uniffi.gallery_core.ImageFdInput
import uniffi.gallery_core.analyzeEncodedBatch as rustAnalyzeEncodedBatch
import uniffi.gallery_core.analyzeFdBatch as rustAnalyzeFdBatch
import uniffi.gallery_core.engineVersion as rustEngineVersion
import uniffi.gallery_core.findDuplicateClusters as rustFindDuplicateClusters

/**
 * Loads the compiled native Rust `libgallery_core.so` engine via direct UniFFI calls.
 * Falls back cleanly to [KotlinFallbackMediaAnalysisEngine] in JVM unit tests or unsupported ABIs.
 */
object MediaAnalysisEngineFactory {

    fun create(): MediaAnalysisEngine {
        return runCatching {
            val version = rustEngineVersion()
            UniFfiNativeRustEngine(version)
        }.getOrElse {
            KotlinFallbackMediaAnalysisEngine()
        }
    }
}

private class UniFfiNativeRustEngine(
    override val engineName: String,
) : MediaAnalysisEngine {
    override val isNativeRust: Boolean = true

    override suspend fun analyzeFdBatch(inputs: List<FdAnalysisInput>): List<AnalysisResult> =
        withContext(Dispatchers.Default) {
            val rustInputs = inputs.map { ImageFdInput(mediaId = it.mediaId, fd = it.fd) }
            rustAnalyzeFdBatch(rustInputs).map { res ->
                AnalysisResult(
                    mediaId = res.mediaId,
                    dhash = res.dhash,
                    blurScore = res.blurScore,
                    error = res.error,
                )
            }
        }

    override suspend fun analyzeEncodedBatch(inputs: List<EncodedAnalysisInput>): List<AnalysisResult> =
        withContext(Dispatchers.Default) {
            val rustInputs = inputs.map { ImageEncodedInput(mediaId = it.mediaId, bytes = it.bytes) }
            rustAnalyzeEncodedBatch(rustInputs).map { res ->
                AnalysisResult(
                    mediaId = res.mediaId,
                    dhash = res.dhash,
                    blurScore = res.blurScore,
                    error = res.error,
                )
            }
        }

    override suspend fun findDuplicateClusters(
        items: List<HashedMediaInput>,
        maxHammingDistance: Int,
        maxTimeWindowSec: Long?,
    ): List<DuplicateClusterResult> = withContext(Dispatchers.Default) {
        val rustItems = items.map {
            HashedMedia(
                mediaId = it.mediaId,
                dhash = it.dhash,
                blurScore = it.blurScore,
                width = it.width,
                height = it.height,
                sizeBytes = it.sizeBytes,
                dateTakenMs = it.dateTakenMs,
            )
        }
        rustFindDuplicateClusters(rustItems, maxHammingDistance, maxTimeWindowSec).map { cluster ->
            DuplicateClusterResult(
                bestMediaId = cluster.bestMediaId,
                memberIds = cluster.memberIds,
            )
        }
    }
}
