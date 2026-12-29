package com.kleargallery.core.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.model.MediaType
import com.kleargallery.core.model.ReviewState

@Entity(
    tableName = "media_items",
    indices = [
        Index(value = ["date_taken_ms"]),
        Index(value = ["bucket_id", "date_taken_ms"]),
        Index(value = ["review_state", "date_taken_ms"]),
        Index(value = ["analysis_version"]),
        Index(value = ["is_screenshot", "size_bytes"]),
    ],
)
data class MediaItemEntity(
    @PrimaryKey
    @ColumnInfo(name = "media_id")
    val mediaId: Long,
    @ColumnInfo(name = "content_uri")
    val contentUri: String,
    @ColumnInfo(name = "media_type")
    val mediaType: Int,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "bucket_id")
    val bucketId: Long,
    @ColumnInfo(name = "bucket_name")
    val bucketName: String,
    @ColumnInfo(name = "relative_path")
    val relativePath: String?,
    @ColumnInfo(name = "mime_type")
    val mimeType: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "width")
    val width: Int,
    @ColumnInfo(name = "height")
    val height: Int,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long,
    @ColumnInfo(name = "date_taken_ms")
    val dateTakenMs: Long,
    @ColumnInfo(name = "generation_modified")
    val generationModified: Long,
    @ColumnInfo(name = "is_screenshot")
    val isScreenshot: Boolean,
    @ColumnInfo(name = "analysis_version")
    val analysisVersion: Int = 0,
    @ColumnInfo(name = "dhash")
    val dhash: Long? = null,
    @ColumnInfo(name = "blur_score")
    val blurScore: Float? = null,
    @ColumnInfo(name = "review_state")
    val reviewState: Int = ReviewState.UNREVIEWED.code,
    @ColumnInfo(name = "is_favorite")
    val isFavorite: Boolean = false,
)

fun MediaItemEntity.toDomain(): MediaItem = MediaItem(
    mediaId = mediaId,
    contentUri = contentUri,
    mediaType = MediaType.fromCode(mediaType),
    displayName = displayName,
    bucketId = bucketId,
    bucketName = bucketName,
    relativePath = relativePath,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    width = width,
    height = height,
    durationMs = durationMs,
    dateTakenMs = dateTakenMs,
    isScreenshot = isScreenshot,
    dhash = dhash,
    blurScore = blurScore,
    reviewState = ReviewState.fromCode(reviewState),
    isFavorite = isFavorite,
)

@Entity(tableName = "duplicate_groups")
data class DuplicateGroupEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "group_id")
    val groupId: Long = 0,
    @ColumnInfo(name = "best_media_id")
    val bestMediaId: Long,
    @ColumnInfo(name = "updated_at_ms")
    val updatedAtMs: Long,
)

@Entity(
    tableName = "duplicate_group_members",
    primaryKeys = ["group_id", "media_id"],
    foreignKeys = [
        ForeignKey(
            entity = DuplicateGroupEntity::class,
            parentColumns = ["group_id"],
            childColumns = ["group_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("media_id")],
)
data class DuplicateGroupMemberEntity(
    @ColumnInfo(name = "group_id")
    val groupId: Long,
    @ColumnInfo(name = "media_id")
    val mediaId: Long,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int,
)

@Entity(tableName = "tags")
data class TagEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "tag_id")
    val tagId: Long = 0,
    @ColumnInfo(name = "name")
    val name: String,
)

@Entity(
    tableName = "media_tag_cross_ref",
    primaryKeys = ["media_id", "tag_id"],
    indices = [Index("tag_id")],
)
data class MediaTagCrossRef(
    @ColumnInfo(name = "media_id")
    val mediaId: Long,
    @ColumnInfo(name = "tag_id")
    val tagId: Long,
)
