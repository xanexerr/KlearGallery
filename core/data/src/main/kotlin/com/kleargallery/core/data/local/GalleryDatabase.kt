package com.kleargallery.core.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MediaItemEntity::class,
        DuplicateGroupEntity::class,
        DuplicateGroupMemberEntity::class,
        TagEntity::class,
        MediaTagCrossRef::class,
        VaultItemEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class GalleryDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao
    abstract fun tagDao(): TagDao
    abstract fun vaultDao(): VaultDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vault_items` (
                        `vault_id` TEXT NOT NULL,
                        `display_name` TEXT NOT NULL,
                        `media_type` INTEGER NOT NULL,
                        `mime_type` TEXT NOT NULL,
                        `size_bytes` INTEGER NOT NULL,
                        `width` INTEGER NOT NULL,
                        `height` INTEGER NOT NULL,
                        `date_taken_ms` INTEGER NOT NULL,
                        `hidden_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`vault_id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        fun create(context: Context): GalleryDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                GalleryDatabase::class.java,
                "klear_gallery.db",
            )
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
