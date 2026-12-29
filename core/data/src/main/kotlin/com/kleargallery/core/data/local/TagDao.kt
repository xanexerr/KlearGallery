package com.kleargallery.core.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class TagWithCountRow(
    @ColumnInfo(name = "tag_id") val tagId: Long,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "item_count") val itemCount: Int,
)

@Dao
interface TagDao {

    @Query(
        """
        SELECT t.tag_id, t.name, COUNT(c.media_id) AS item_count
        FROM tags t
        LEFT JOIN media_tag_cross_ref c ON t.tag_id = c.tag_id
        GROUP BY t.tag_id
        ORDER BY t.name COLLATE NOCASE ASC
        """,
    )
    fun observeAllTagsWithCounts(): Flow<List<TagWithCountRow>>

    @Query(
        """
        SELECT t.* FROM tags t
        INNER JOIN media_tag_cross_ref c ON t.tag_id = c.tag_id
        WHERE c.media_id = :mediaId
        ORDER BY t.name COLLATE NOCASE ASC
        """,
    )
    fun observeTagsForMedia(mediaId: Long): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun findByName(name: String): TagEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTag(tag: TagEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCrossRefs(refs: List<MediaTagCrossRef>)

    @Query("DELETE FROM media_tag_cross_ref WHERE media_id = :mediaId AND tag_id = :tagId")
    suspend fun removeTagFromMedia(mediaId: Long, tagId: Long)

    @Query("DELETE FROM media_tag_cross_ref WHERE media_id IN (:mediaIds) AND tag_id = :tagId")
    suspend fun removeTagFromMediaBulk(mediaIds: List<Long>, tagId: Long)

    @Query("DELETE FROM media_tag_cross_ref WHERE tag_id = :tagId")
    suspend fun deleteCrossRefsForTag(tagId: Long)

    @Query("DELETE FROM tags WHERE tag_id = :tagId")
    suspend fun deleteTag(tagId: Long)
}
