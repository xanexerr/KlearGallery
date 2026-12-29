package com.kleargallery.core.data.repository

import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.kleargallery.core.data.album.AlbumOperationResult
import com.kleargallery.core.data.album.AlbumOperations
import com.kleargallery.core.data.analysis.AnalysisProgress
import com.kleargallery.core.data.analysis.AutoScanScheduler
import com.kleargallery.core.data.analysis.MediaAnalyzerRunner
import com.kleargallery.core.data.edit.PhotoEditSpec
import com.kleargallery.core.data.edit.PhotoEditorHelper
import com.kleargallery.core.data.local.MediaDao
import com.kleargallery.core.data.local.MediaTagCrossRef
import com.kleargallery.core.data.local.TagDao
import com.kleargallery.core.data.local.TagEntity
import com.kleargallery.core.data.local.toDomain
import com.kleargallery.core.data.sync.AppThemeMode
import com.kleargallery.core.data.sync.GallerySettings
import com.kleargallery.core.data.sync.MediaStoreSyncEngine
import com.kleargallery.core.data.sync.SyncPreferences
import com.kleargallery.core.data.vault.VaultHideResult
import com.kleargallery.core.data.vault.VaultManager
import com.kleargallery.core.model.AlbumSummary
import com.kleargallery.core.model.CleanStats
import com.kleargallery.core.model.DuplicateGroup
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.model.MediaTag
import com.kleargallery.core.model.ReviewState
import com.kleargallery.core.model.VaultItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class MediaRepository(
    private val context: Context,
    private val mediaDao: MediaDao,
    private val tagDao: TagDao,
    private val syncPreferences: SyncPreferences,
    private val syncEngine: MediaStoreSyncEngine,
    private val analyzerRunner: MediaAnalyzerRunner,
    private val vaultManager: VaultManager,
) {
    val analysisProgress: StateFlow<AnalysisProgress> = analyzerRunner.progress
    val autoScanEnabled: Flow<Boolean> = syncPreferences.autoScanEnabled
    val duplicateMaxHamming: Flow<Int> = syncPreferences.duplicateMaxHamming
    val settings: Flow<GallerySettings> = syncPreferences.settings

    fun observeActiveMedia(): Flow<List<MediaItem>> =
        mediaDao.observeActiveMedia().map { list -> list.map { it.toDomain() } }

    fun observeByBucket(bucketId: Long): Flow<List<MediaItem>> =
        mediaDao.observeByBucket(bucketId).map { list -> list.map { it.toDomain() } }

    fun searchMedia(query: String): Flow<List<MediaItem>> {
        val cleanTagQuery = query.trim().removePrefix("#")
        return mediaDao.searchActiveMedia(query.trim(), cleanTagQuery)
            .map { list -> list.map { it.toDomain() } }
    }

    fun observeByTag(tagId: Long): Flow<List<MediaItem>> =
        mediaDao.observeByTag(tagId).map { list -> list.map { it.toDomain() } }

    fun observeAllTags(): Flow<List<MediaTag>> =
        tagDao.observeAllTagsWithCounts().map { rows ->
            rows.map { MediaTag(tagId = it.tagId, name = it.name, itemCount = it.itemCount) }
        }

    fun observeTagsForMedia(mediaId: Long): Flow<List<MediaTag>> =
        tagDao.observeTagsForMedia(mediaId).map { rows ->
            rows.map { MediaTag(tagId = it.tagId, name = it.name) }
        }

    suspend fun createTagAndAttach(name: String, mediaIds: List<Long>): MediaTag? {
        val clean = name.trim().removePrefix("#").trim()
        if (clean.isEmpty()) return null
        val existing = tagDao.findByName(clean)
        val tagId = existing?.tagId ?: tagDao.insertTag(TagEntity(name = clean))
        if (mediaIds.isNotEmpty()) {
            tagDao.insertCrossRefs(mediaIds.map { MediaTagCrossRef(mediaId = it, tagId = tagId) })
        }
        return MediaTag(tagId = tagId, name = existing?.name ?: clean)
    }

    suspend fun attachTag(tagId: Long, mediaIds: List<Long>) {
        if (mediaIds.isEmpty()) return
        tagDao.insertCrossRefs(mediaIds.map { MediaTagCrossRef(mediaId = it, tagId = tagId) })
    }

    suspend fun detachTag(tagId: Long, mediaIds: List<Long>) {
        if (mediaIds.isEmpty()) return
        mediaIds.chunked(500).forEach { chunk ->
            tagDao.removeTagFromMediaBulk(chunk, tagId)
        }
    }

    suspend fun deleteTag(tagId: Long) {
        tagDao.deleteCrossRefsForTag(tagId)
        tagDao.deleteTag(tagId)
    }

    suspend fun copyOrMoveToAlbum(
        items: List<MediaItem>,
        targetAlbumName: String,
        move: Boolean,
    ): AlbumOperationResult {
        val result = AlbumOperations.copyOrMoveToAlbum(context, items, targetAlbumName, move)
        if (result.copiedCount > 0 && result.deleteOriginalIntentSender == null) {
            syncEngine.sync()
        }
        return result
    }

    fun observeVaultItems(): Flow<List<VaultItem>> = vaultManager.observeVaultItems()

    suspend fun hideToVault(items: List<MediaItem>): VaultHideResult {
        val res = vaultManager.hideToVault(items)
        if (res.hiddenCount > 0 && res.deleteOriginalIntentSender == null) {
            syncEngine.sync()
        }
        return res
    }

    suspend fun restoreFromVault(items: List<VaultItem>): Int {
        val count = vaultManager.restoreFromVault(items)
        if (count > 0) {
            syncEngine.sync()
        }
        return count
    }

    suspend fun deleteFromVaultPermanently(vaultIds: List<String>) {
        vaultManager.deletePermanently(vaultIds)
    }

    suspend fun decryptVaultThumbnail(vaultId: String): ByteArray? =
        vaultManager.decryptThumbnailBytes(vaultId)

    suspend fun decryptVaultFull(vaultId: String): ByteArray? =
        vaultManager.decryptFullBytes(vaultId)

    fun observeMediaById(mediaId: Long): Flow<MediaItem?> =
        mediaDao.observeMediaById(mediaId).map { it?.toDomain() }

    fun observeAlbums(): Flow<List<AlbumSummary>> =
        mediaDao.observeAlbums().map { rows ->
            rows.map {
                AlbumSummary(
                    bucketId = it.bucketId,
                    bucketName = it.bucketName,
                    itemCount = it.itemCount,
                    totalSizeBytes = it.totalSizeBytes,
                    coverUri = it.coverUri,
                    latestDateMs = it.latestDateMs,
                )
            }
        }

    fun observeUnreviewedMedia(): Flow<List<MediaItem>> =
        mediaDao.observeUnreviewedMedia().map { list -> list.map { it.toDomain() } }

    fun observePendingTrash(): Flow<List<MediaItem>> =
        mediaDao.observePendingTrash().map { list -> list.map { it.toDomain() } }

    fun observeScreenshots(): Flow<List<MediaItem>> =
        mediaDao.observeScreenshots().map { list -> list.map { it.toDomain() } }

    fun observeBlurryPhotos(): Flow<List<MediaItem>> =
        syncPreferences.settings.flatMapLatest { s ->
            mediaDao.observeBlurryPhotos(blurThreshold = s.blurThreshold)
                .map { list -> list.map { it.toDomain() } }
        }

    fun observeLargeVideos(): Flow<List<MediaItem>> =
        mediaDao.observeLargeVideos().map { list -> list.map { it.toDomain() } }

    fun observeCleanStats(): Flow<CleanStats> =
        syncPreferences.settings.flatMapLatest { s ->
            mediaDao.observeCleanStats(blurThreshold = s.blurThreshold).map { row ->
                CleanStats(
                    totalItems = row.totalItems,
                    analyzedItems = row.analyzedItems,
                    unreviewedCount = row.unreviewedCount,
                    pendingTrashCount = row.pendingTrashCount,
                    pendingTrashBytes = row.pendingTrashBytes,
                    screenshotCount = row.screenshotCount,
                    screenshotBytes = row.screenshotBytes,
                    blurryCount = row.blurryCount,
                    largeVideoCount = row.largeVideoCount,
                    largeVideoBytes = row.largeVideoBytes,
                    duplicateGroupCount = row.duplicateGroupCount,
                )
            }
        }

    fun observeDuplicateGroups(): Flow<List<DuplicateGroup>> =
        mediaDao.observeDuplicateGroupRows().map { rows ->
            if (rows.isEmpty()) return@map emptyList()
            val allIds = rows.map { it.mediaId }.distinct()
            val mediaMap = allIds.chunked(500)
                .flatMap { mediaDao.getMediaByIds(it) }
                .associate { it.mediaId to it.toDomain() }

            rows.groupBy { it.groupId }
                .mapNotNull { (groupId, groupRows) ->
                    val items = groupRows.mapNotNull { mediaMap[it.mediaId] }
                    if (items.size < 2) {
                        null
                    } else {
                        DuplicateGroup(
                            groupId = groupId,
                            bestMediaId = groupRows.first().bestMediaId,
                            items = items,
                        )
                    }
                }
        }

    suspend fun syncMediaStore(): Int = syncEngine.sync()

    suspend fun runSmartAnalysis() {
        val maxHamming = syncPreferences.duplicateMaxHamming.first()
        analyzerRunner.analyzePendingAndCluster(maxHammingDistance = maxHamming)
    }

    suspend fun setDuplicateSensitivity(maxHamming: Int) {
        syncPreferences.setDuplicateMaxHamming(maxHamming)
        analyzerRunner.reclusterOnly(maxHamming)
    }

    suspend fun setAutoScanEnabled(enabled: Boolean) {
        syncPreferences.setAutoScanEnabled(enabled)
        AutoScanScheduler.setEnabled(context, enabled)
    }

    suspend fun setThemeMode(mode: AppThemeMode) = syncPreferences.setThemeMode(mode)
    suspend fun setDynamicColor(enabled: Boolean) = syncPreferences.setDynamicColor(enabled)
    suspend fun setDefaultColumns(columns: Int) = syncPreferences.setDefaultColumns(columns)
    suspend fun setBlurThreshold(threshold: Float) = syncPreferences.setBlurThreshold(threshold)

    suspend fun clearCaches(): Long = withContext(Dispatchers.IO) {
        var cleared = 0L
        listOf(
            File(context.cacheDir, "image_cache"),
            File(context.cacheDir, "shared_clean"),
            File(context.cacheDir, "vault_play"),
        ).forEach { dir ->
            if (dir.exists()) {
                dir.walkBottomUp().forEach { f ->
                    if (f.isFile) {
                        cleared += f.length()
                        runCatching { f.delete() }
                    }
                }
            }
        }
        cleared
    }

    suspend fun saveEditedPhotoCopy(item: MediaItem, spec: PhotoEditSpec): Boolean {
        val uri = PhotoEditorHelper.saveEditedCopy(context, item, spec) ?: return false
        syncEngine.sync()
        return uri != Uri.EMPTY
    }

    suspend fun decryptVaultToTempFile(vaultId: String, extension: String = "mp4"): File? =
        vaultManager.decryptToTempFile(vaultId, extension)

    suspend fun setReviewState(mediaId: Long, state: ReviewState) {
        mediaDao.updateReviewState(mediaId, state.code)
    }

    suspend fun setReviewStateBulk(mediaIds: List<Long>, state: ReviewState) {
        mediaIds.chunked(500).forEach { chunk ->
            mediaDao.updateReviewStateBulk(chunk, state.code)
        }
    }

    suspend fun toggleFavorite(mediaId: Long) {
        mediaDao.toggleFavorite(mediaId)
    }

    /**
     * Builds an Android 11+ system batch trash request IntentSender.
     * On Android 10 (API 29), deletes directly where permitted and returns null.
     */
    suspend fun prepareBatchTrashRequest(items: List<MediaItem>): IntentSender? =
        withContext(Dispatchers.IO) {
            if (items.isEmpty()) return@withContext null
            val uris = items.map { Uri.parse(it.contentUri) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                MediaStore.createTrashRequest(context.contentResolver, uris, true).intentSender
            } else {
                for (uri in uris) {
                    runCatching { context.contentResolver.delete(uri, null, null) }
                }
                syncEngine.sync()
                null
            }
        }

    suspend fun removeTrashedItemsLocally(mediaIds: List<Long>) {
        mediaIds.chunked(500).forEach { mediaDao.deleteByIds(it) }
    }
}
