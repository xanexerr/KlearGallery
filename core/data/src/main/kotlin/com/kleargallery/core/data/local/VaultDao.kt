package com.kleargallery.core.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.kleargallery.core.model.MediaType
import com.kleargallery.core.model.VaultItem
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "vault_items")
data class VaultItemEntity(
    @PrimaryKey
    @ColumnInfo(name = "vault_id")
    val vaultId: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "media_type")
    val mediaType: Int,
    @ColumnInfo(name = "mime_type")
    val mimeType: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "width")
    val width: Int,
    @ColumnInfo(name = "height")
    val height: Int,
    @ColumnInfo(name = "date_taken_ms")
    val dateTakenMs: Long,
    @ColumnInfo(name = "hidden_at_ms")
    val hiddenAtMs: Long,
)

fun VaultItemEntity.toDomain(): VaultItem = VaultItem(
    vaultId = vaultId,
    displayName = displayName,
    mediaType = MediaType.fromCode(mediaType),
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    width = width,
    height = height,
    dateTakenMs = dateTakenMs,
    hiddenAtMs = hiddenAtMs,
)

@Dao
interface VaultDao {
    @Query("SELECT * FROM vault_items ORDER BY hidden_at_ms DESC")
    fun observeAllVaultItems(): Flow<List<VaultItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<VaultItemEntity>)

    @Query("DELETE FROM vault_items WHERE vault_id IN (:vaultIds)")
    suspend fun deleteByIds(vaultIds: List<String>)
}
