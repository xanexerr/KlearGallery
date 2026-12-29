package com.kleargallery.core.rustbridge

data class FdAnalysisInput(
    val mediaId: Long,
    val fd: Int,
)

data class EncodedAnalysisInput(
    val mediaId: Long,
    val bytes: ByteArray,
)

data class AnalysisResult(
    val mediaId: Long,
    val dhash: Long?,
    val blurScore: Float?,
    val error: String?,
)

data class HashedMediaInput(
    val mediaId: Long,
    val dhash: Long,
    val blurScore: Float,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val dateTakenMs: Long,
)

data class DuplicateClusterResult(
    val bestMediaId: Long,
    val memberIds: List<Long>,
)

interface MediaAnalysisEngine {
    val engineName: String
    val isNativeRust: Boolean

    suspend fun analyzeFdBatch(inputs: List<FdAnalysisInput>): List<AnalysisResult>

    suspend fun analyzeEncodedBatch(inputs: List<EncodedAnalysisInput>): List<AnalysisResult>

    suspend fun findDuplicateClusters(
        items: List<HashedMediaInput>,
        maxHammingDistance: Int = 7,
        maxTimeWindowSec: Long? = null,
    ): List<DuplicateClusterResult>
}
