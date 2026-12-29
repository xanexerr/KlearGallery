package com.kleargallery.core.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class AlbumRow(
    @ColumnInfo(name = "bucket_id") val bucketId: Long,
    @ColumnInfo(name = "bucket_name") val bucketName: String,
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "total_size_bytes") val totalSizeBytes: Long,
    @ColumnInfo(name = "cover_uri") val coverUri: String,
    @ColumnInfo(name = "latest_date_ms") val latestDateMs: Long,
)

data class CleanStatsRow(
    @ColumnInfo(name = "total_items") val totalItems: Int,
    @ColumnInfo(name = "analyzed_items") val analyzedItems: Int,
    @ColumnInfo(name = "unreviewed_count") val unreviewedCount: Int,
    @ColumnInfo(name = "pending_trash_count") val pendingTrashCount: Int,
    @ColumnInfo(name = "pending_trash_bytes") val pendingTrashBytes: Long,
    @ColumnInfo(name = "screenshot_count") val screenshotCount: Int,
    @ColumnInfo(name = "screenshot_bytes") val screenshotBytes: Long,
    @ColumnInfo(name = "blurry_count") val blurryCount: Int,
    @ColumnInfo(name = "large_video_count") val largeVideoCount: Int,
    @ColumnInfo(name = "large_video_bytes") val largeVideoBytes: Long,
    @ColumnInfo(name = "duplicate_group_count") val duplicateGroupCount: Int,
)

data class DuplicateMemberFlatRow(
    @ColumnInfo(name = "group_id") val groupId: Long,
    @ColumnInfo(name = "best_media_id") val bestMediaId: Long,
    @ColumnInfo(name = "media_id") val mediaId: Long,
)

@Dao
interface MediaDao {

    @Query("SELECT * FROM media_items WHERE review_state != 2 ORDER BY date_taken_ms DESC")
    fun observeActiveMedia(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE bucket_id = :bucketId AND review_state != 2 ORDER BY date_taken_ms DESC")
    fun observeByBucket(bucketId: Long): Flow<List<MediaItemEntity>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE review_state != 2
          AND (
              display_name LIKE '%' || :query || '%'
              OR bucket_name LIKE '%' || :query || '%'
              OR EXISTS (
                  SELECT 1 FROM media_tag_cross_ref c
                  INNER JOIN tags t ON c.tag_id = t.tag_id
                  WHERE c.media_id = media_items.media_id
                    AND t.name LIKE '%' || :tagQuery || '%'
              )
          )
        ORDER BY date_taken_ms DESC
        """,
    )
    fun searchActiveMedia(query: String, tagQuery: String): Flow<List<MediaItemEntity>>

    @Query(
        """
        SELECT m.* FROM media_items m
        INNER JOIN media_tag_cross_ref c ON m.media_id = c.media_id
        WHERE c.tag_id = :tagId AND m.review_state != 2
        ORDER BY m.date_taken_ms DESC
        """,
    )
    fun observeByTag(tagId: Long): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE media_id = :mediaId")
    fun observeMediaById(mediaId: Long): Flow<MediaItemEntity?>

    @Query("SELECT * FROM media_items WHERE media_id IN (:ids)")
    suspend fun getMediaByIds(ids: List<Long>): List<MediaItemEntity>

    @Query(
        """
        SELECT
            bucket_id,
            bucket_name,
            COUNT(*) AS item_count,
            COALESCE(SUM(size_bytes), 0) AS total_size_bytes,
            (SELECT m2.content_uri FROM media_items m2
             WHERE m2.bucket_id = media_items.bucket_id AND m2.review_state != 2
             ORDER BY m2.date_taken_ms DESC LIMIT 1) AS cover_uri,
            MAX(date_taken_ms) AS latest_date_ms
        FROM media_items
        WHERE review_state != 2
        GROUP BY bucket_id
        ORDER BY latest_date_ms DESC
        """,
    )
    fun observeAlbums(): Flow<List<AlbumRow>>

    @Query("SELECT * FROM media_items WHERE review_state = 0 ORDER BY date_taken_ms DESC")
    fun observeUnreviewedMedia(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE review_state = 2 ORDER BY date_taken_ms DESC")
    fun observePendingTrash(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE is_screenshot = 1 AND review_state != 2 ORDER BY date_taken_ms DESC")
    fun observeScreenshots(): Flow<List<MediaItemEntity>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE media_type = 1
          AND review_state != 2
          AND blur_score IS NOT NULL
          AND blur_score < :blurThreshold
        ORDER BY blur_score ASC
        """,
    )
    fun observeBlurryPhotos(blurThreshold: Float = 60f): Flow<List<MediaItemEntity>>

    @Query(
        """
        SELECT * FROM media_items
        WHERE media_type = 3
          AND review_state != 2
          AND size_bytes >= :minBytes
        ORDER BY size_bytes DESC
        """,
    )
    fun observeLargeVideos(minBytes: Long = 20L * 1024L * 1024L): Flow<List<MediaItemEntity>>

    @Query(
        """
        SELECT
            COUNT(*) AS total_items,
            SUM(CASE WHEN analysis_version > 0 THEN 1 ELSE 0 END) AS analyzed_items,
            SUM(CASE WHEN review_state = 0 THEN 1 ELSE 0 END) AS unreviewed_count,
            SUM(CASE WHEN review_state = 2 THEN 1 ELSE 0 END) AS pending_trash_count,
            COALESCE(SUM(CASE WHEN review_state = 2 THEN size_bytes ELSE 0 END), 0) AS pending_trash_bytes,
            SUM(CASE WHEN is_screenshot = 1 AND review_state != 2 THEN 1 ELSE 0 END) AS screenshot_count,
            COALESCE(SUM(CASE WHEN is_screenshot = 1 AND review_state != 2 THEN size_bytes ELSE 0 END), 0) AS screenshot_bytes,
            SUM(CASE WHEN media_type = 1 AND review_state != 2 AND blur_score IS NOT NULL AND blur_score < :blurThreshold THEN 1 ELSE 0 END) AS blurry_count,
            SUM(CASE WHEN media_type = 3 AND review_state != 2 AND size_bytes >= :largeVideoMinBytes THEN 1 ELSE 0 END) AS large_video_count,
            COALESCE(SUM(CASE WHEN media_type = 3 AND review_state != 2 AND size_bytes >= :largeVideoMinBytes THEN size_bytes ELSE 0 END), 0) AS large_video_bytes,
            (SELECT COUNT(*) FROM duplicate_groups) AS duplicate_group_count
        FROM media_items
        """,
    )
    fun observeCleanStats(
        blurThreshold: Float = 60f,
        largeVideoMinBytes: Long = 20L * 1024L * 1024L,
    ): Flow<CleanStatsRow>

    @Query(
        """
        SELECT g.group_id, g.best_media_id, m.media_id
        FROM duplicate_groups g
        INNER JOIN duplicate_group_members m ON g.group_id = m.group_id
        INNER JOIN media_items mi ON mi.media_id = m.media_id
        WHERE mi.review_state != 2
        ORDER BY g.group_id ASC, m.sort_order ASC
        """,
    )
    fun observeDuplicateGroupRows(): Flow<List<DuplicateMemberFlatRow>>

    @Query("SELECT media_id FROM media_items")
    suspend fun getAllMediaIds(): List<Long>

    @Query("SELECT * FROM media_items WHERE media_id IN (:ids)")
    suspend fun getExistingByIds(ids: List<Long>): List<MediaItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MediaItemEntity>)

    @Query("DELETE FROM media_items WHERE media_id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("UPDATE media_items SET review_state = :reviewState WHERE media_id = :mediaId")
    suspend fun updateReviewState(mediaId: Long, reviewState: Int)

    @Query("UPDATE media_items SET review_state = :reviewState WHERE media_id IN (:mediaIds)")
    suspend fun updateReviewStateBulk(mediaIds: List<Long>, reviewState: Int)

    @Query("UPDATE media_items SET is_favorite = NOT is_favorite WHERE media_id = :mediaId")
    suspend fun toggleFavorite(mediaId: Long)

    @Query(
        """
        SELECT * FROM media_items
        WHERE media_type = 1 AND analysis_version < :targetVersion
        ORDER BY date_taken_ms DESC
        LIMIT :limit
        """,
    )
    suspend fun getUnanalyzedImages(targetVersion: Int, limit: Int): List<MediaItemEntity>

    @Query(
        """
        UPDATE media_items
        SET dhash = :dhash, blur_score = :blurScore, analysis_version = :analysisVersion
        WHERE media_id = :mediaId
        """,
    )
    suspend fun updateAnalysisResult(
        mediaId: Long,
        dhash: Long?,
        blurScore: Float?,
        analysisVersion: Int,
    )

    @Query(
        """
        SELECT * FROM media_items
        WHERE media_type = 1 AND review_state != 2 AND dhash IS NOT NULL
        """,
    )
    suspend fun getAllHashedActiveImages(): List<MediaItemEntity>

    @Query("DELETE FROM duplicate_groups")
    suspend fun clearDuplicateGroups()

    @Insert
    suspend fun insertDuplicateGroup(group: DuplicateGroupEntity): Long

    @Insert
    suspend fun insertDuplicateMembers(members: List<DuplicateGroupMemberEntity>)

    @Transaction
    suspend fun replaceDuplicateGroups(groups: List<Pair<Long, List<Long>>>, timestampMs: Long) {
        clearDuplicateGroups()
        for ((bestMediaId, memberIds) in groups) {
            if (memberIds.size < 2) continue
            val groupId = insertDuplicateGroup(
                DuplicateGroupEntity(bestMediaId = bestMediaId, updatedAtMs = timestampMs),
            )
            val members = memberIds.mapIndexed { idx, mediaId ->
                DuplicateGroupMemberEntity(groupId = groupId, mediaId = mediaId, sortOrder = idx)
            }
            insertDuplicateMembers(members)
        }
    }
}
