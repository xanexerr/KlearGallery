package com.kleargallery.core.model

enum class MediaType(val code: Int) {
    IMAGE(1),
    VIDEO(3),
    ;

    companion object {
        fun fromCode(code: Int): MediaType = entries.firstOrNull { it.code == code } ?: IMAGE
    }
}

enum class ReviewState(val code: Int) {
    UNREVIEWED(0),
    KEPT(1),
    PENDING_TRASH(2),
    ;

    companion object {
        fun fromCode(code: Int): ReviewState = entries.firstOrNull { it.code == code } ?: UNREVIEWED
    }
}

data class MediaItem(
    val mediaId: Long,
    val contentUri: String,
    val mediaType: MediaType,
    val displayName: String,
    val bucketId: Long,
    val bucketName: String,
    val relativePath: String?,
    val mimeType: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val dateTakenMs: Long,
    val isScreenshot: Boolean,
    val dhash: Long?,
    val blurScore: Float?,
    val reviewState: ReviewState,
    val isFavorite: Boolean,
)

data class AlbumSummary(
    val bucketId: Long,
    val bucketName: String,
    val itemCount: Int,
    val totalSizeBytes: Long,
    val coverUri: String,
    val latestDateMs: Long,
)

data class DuplicateGroup(
    val groupId: Long,
    val bestMediaId: Long,
    val items: List<MediaItem>,
) {
    val reclaimableBytes: Long
        get() = items.filter { it.mediaId != bestMediaId }.sumOf { it.sizeBytes }
}

data class CleanStats(
    val totalItems: Int,
    val analyzedItems: Int,
    val unreviewedCount: Int,
    val pendingTrashCount: Int,
    val pendingTrashBytes: Long,
    val screenshotCount: Int,
    val screenshotBytes: Long,
    val blurryCount: Int,
    val largeVideoCount: Int,
    val largeVideoBytes: Long,
    val duplicateGroupCount: Int,
)

data class MediaTag(
    val tagId: Long,
    val name: String,
    val itemCount: Int = 0,
)

data class VaultItem(
    val vaultId: String,
    val displayName: String,
    val mediaType: MediaType,
    val mimeType: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val dateTakenMs: Long,
    val hiddenAtMs: Long,
)
