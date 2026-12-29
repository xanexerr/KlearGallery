package com.kleargallery.core.data.sync

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.kleargallery.core.data.local.MediaDao
import com.kleargallery.core.data.local.MediaItemEntity
import com.kleargallery.core.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Incremental MediaStore -> Room indexer.
 * Uses MediaStore GENERATION_MODIFIED on Android 11+ to avoid scanning unchanged media rows.
 */
class MediaStoreSyncEngine(
    private val context: Context,
    private val mediaDao: MediaDao,
    private val syncPreferences: SyncPreferences,
) {
    private val syncMutex = Mutex()

    suspend fun sync(): Int = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val currentVersion = MediaStore.getVersion(context)
            val prevState = syncPreferences.read()
            val canIncremental = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                prevState.mediaStoreVersion == currentVersion &&
                prevState.lastSyncedGeneration > 0L

            val minGen = if (canIncremental) prevState.lastSyncedGeneration else 0L

            val queried = mutableListOf<MediaItemEntity>()
            queried += queryCollection(
                collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                mediaType = MediaType.IMAGE,
                minGeneration = minGen,
            )
            queried += queryCollection(
                collectionUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                mediaType = MediaType.VIDEO,
                minGeneration = minGen,
            )

            // Preserve local analysis & review state when upserting updated rows.
            if (queried.isNotEmpty()) {
                val merged = mutableListOf<MediaItemEntity>()
                queried.chunked(500).forEach { chunk ->
                    val existingMap = mediaDao.getExistingByIds(chunk.map { it.mediaId })
                        .associateBy { it.mediaId }
                    for (fresh in chunk) {
                        val old = existingMap[fresh.mediaId]
                        if (old != null) {
                            val unchangedFile = old.sizeBytes == fresh.sizeBytes &&
                                old.generationModified == fresh.generationModified
                            merged += fresh.copy(
                                analysisVersion = if (unchangedFile) old.analysisVersion else 0,
                                dhash = if (unchangedFile) old.dhash else null,
                                blurScore = if (unchangedFile) old.blurScore else null,
                                reviewState = old.reviewState,
                                isFavorite = old.isFavorite,
                            )
                        } else {
                            merged += fresh
                        }
                    }
                }
                merged.chunked(500).forEach { mediaDao.upsertAll(it) }
            }

            // Prune items deleted externally or emptied from system trash.
            val liveIds = queryAllLiveIds()
            val localIds = mediaDao.getAllMediaIds()
            val staleIds = localIds.filter { it !in liveIds }
            staleIds.chunked(500).forEach { mediaDao.deleteByIds(it) }

            val latestGen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                MediaStore.getGeneration(context, MediaStore.VOLUME_EXTERNAL)
            } else {
                0L
            }
            syncPreferences.update(version = currentVersion, generation = latestGen)
            queried.size
        }
    }

    private fun queryCollection(
        collectionUri: Uri,
        mediaType: MediaType,
        minGeneration: Long,
    ): List<MediaItemEntity> {
        val projection = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.BUCKET_ID)
            add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            add(MediaStore.MediaColumns.RELATIVE_PATH)
            add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.WIDTH)
            add(MediaStore.MediaColumns.HEIGHT)
            add(MediaStore.MediaColumns.DATE_TAKEN)
            add(MediaStore.MediaColumns.DATE_ADDED)
            if (mediaType == MediaType.VIDEO) {
                add(MediaStore.Video.VideoColumns.DURATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.MediaColumns.GENERATION_MODIFIED)
            }
        }.toTypedArray()

        val selectionParts = mutableListOf<String>()
        val selectionArgs = mutableListOf<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            selectionParts += "${MediaStore.MediaColumns.IS_TRASHED} = 0"
            selectionParts += "${MediaStore.MediaColumns.IS_PENDING} = 0"
            if (minGeneration > 0L) {
                selectionParts += "${MediaStore.MediaColumns.GENERATION_MODIFIED} > ?"
                selectionArgs += minGeneration.toString()
            }
        }

        val selection = selectionParts.takeIf { it.isNotEmpty() }?.joinToString(" AND ")
        val args = selectionArgs.takeIf { it.isNotEmpty() }?.toTypedArray()

        val results = mutableListOf<MediaItemEntity>()
        context.contentResolver.query(
            collectionUri,
            projection,
            selection,
            args,
            "${MediaStore.MediaColumns.DATE_ADDED} DESC",
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val bucketIdIdx = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_ID)
            val bucketNameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val relPathIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            val mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val widthIdx = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
            val heightIdx = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
            val dateTakenIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
            val dateAddedIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
            val durationIdx = if (mediaType == MediaType.VIDEO) {
                cursor.getColumnIndex(MediaStore.Video.VideoColumns.DURATION)
            } else {
                -1
            }
            val genIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.MediaColumns.GENERATION_MODIFIED)
            } else {
                -1
            }

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                val contentUri = ContentUris.withAppendedId(collectionUri, id).toString()
                val displayName = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "Media_$id" else "Media_$id"
                val bucketId = if (bucketIdIdx >= 0) cursor.getLong(bucketIdIdx) else 0L
                val bucketName = if (bucketNameIdx >= 0) cursor.getString(bucketNameIdx) ?: "Other" else "Other"
                val relPath = if (relPathIdx >= 0) cursor.getString(relPathIdx) else null
                val mimeType = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "image/*" else "image/*"
                val sizeBytes = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                val width = if (widthIdx >= 0) cursor.getInt(widthIdx) else 0
                val height = if (heightIdx >= 0) cursor.getInt(heightIdx) else 0
                val rawDateTaken = if (dateTakenIdx >= 0) cursor.getLong(dateTakenIdx) else 0L
                val dateAddedSec = if (dateAddedIdx >= 0) cursor.getLong(dateAddedIdx) else 0L
                val dateTakenMs = if (rawDateTaken > 0L) rawDateTaken else dateAddedSec * 1000L
                val durationMs = if (durationIdx >= 0) cursor.getLong(durationIdx) else 0L
                val generation = if (genIdx >= 0) cursor.getLong(genIdx) else 0L

                val isScreenshot = mediaType == MediaType.IMAGE && (
                    bucketName.contains("screenshot", ignoreCase = true) ||
                        (relPath?.contains("screenshot", ignoreCase = true) == true) ||
                        displayName.startsWith("Screenshot", ignoreCase = true)
                    )

                results += MediaItemEntity(
                    mediaId = id,
                    contentUri = contentUri,
                    mediaType = mediaType.code,
                    displayName = displayName,
                    bucketId = bucketId,
                    bucketName = bucketName,
                    relativePath = relPath,
                    mimeType = mimeType,
                    sizeBytes = sizeBytes,
                    width = width,
                    height = height,
                    durationMs = durationMs,
                    dateTakenMs = dateTakenMs,
                    generationModified = generation,
                    isScreenshot = isScreenshot,
                )
            }
        }
        return results
    }

    private fun queryAllLiveIds(): HashSet<Long> {
        val ids = HashSet<Long>(2048)
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            "${MediaStore.MediaColumns.IS_TRASHED} = 0 AND ${MediaStore.MediaColumns.IS_PENDING} = 0"
        } else {
            null
        }
        listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        ).forEach { uri ->
            context.contentResolver.query(uri, projection, selection, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                while (cursor.moveToNext()) {
                    ids.add(cursor.getLong(idIdx))
                }
            }
        }
        return ids
    }
}
