package com.kleargallery.core.data.album

import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AlbumOperationResult(
    val copiedCount: Int,
    val deleteOriginalIntentSender: IntentSender?,
    val copiedOriginalIds: List<Long>,
)

/**
 * Scoped-storage compliant Album Copy & Move operations via MediaStore.
 * - Copy: inserts a new MediaStore row under Pictures/<Album> (or Movies/<Album>) and copies stream.
 * - Move: performs Copy first, then builds a batch MediaStore.createDeleteRequest() IntentSender
 *   so Android confirms deleting originals safely in a single prompt.
 */
object AlbumOperations {

    suspend fun copyOrMoveToAlbum(
        context: Context,
        items: List<MediaItem>,
        targetAlbumName: String,
        move: Boolean,
    ): AlbumOperationResult = withContext(Dispatchers.IO) {
        val cleanAlbum = targetAlbumName.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        if (cleanAlbum.isEmpty() || items.isEmpty()) {
            return@withContext AlbumOperationResult(0, null, emptyList())
        }

        val resolver = context.contentResolver
        val succeededOriginals = mutableListOf<MediaItem>()

        for (item in items) {
            val isVideo = item.mediaType == MediaType.VIDEO
            val baseDir = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
            val targetCollection = if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$baseDir/$cleanAlbum")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                if (item.dateTakenMs > 0L) {
                    put(MediaStore.MediaColumns.DATE_TAKEN, item.dateTakenMs)
                }
            }

            val insertedUri = runCatching { resolver.insert(targetCollection, values) }.getOrNull()
                ?: continue

            val copiedOk = runCatching {
                resolver.openInputStream(Uri.parse(item.contentUri))?.use { input ->
                    resolver.openOutputStream(insertedUri)?.use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } != null
            }.getOrDefault(false)

            if (copiedOk) {
                val finishValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(insertedUri, finishValues, null, null)
                succeededOriginals.add(item)
            } else {
                runCatching { resolver.delete(insertedUri, null, null) }
            }
        }

        if (succeededOriginals.isEmpty()) {
            return@withContext AlbumOperationResult(0, null, emptyList())
        }

        val deleteSender = if (move) {
            val uris = succeededOriginals.map { Uri.parse(it.contentUri) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                MediaStore.createDeleteRequest(resolver, uris).intentSender
            } else {
                for (uri in uris) {
                    runCatching { resolver.delete(uri, null, null) }
                }
                null
            }
        } else {
            null
        }

        AlbumOperationResult(
            copiedCount = succeededOriginals.size,
            deleteOriginalIntentSender = deleteSender,
            copiedOriginalIds = succeededOriginals.map { it.mediaId },
        )
    }
}
