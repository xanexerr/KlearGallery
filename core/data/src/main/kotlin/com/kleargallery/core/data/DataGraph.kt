package com.kleargallery.core.data

import android.content.Context
import com.kleargallery.core.data.analysis.MediaAnalyzerRunner
import com.kleargallery.core.data.local.GalleryDatabase
import com.kleargallery.core.data.repository.MediaRepository
import com.kleargallery.core.data.sync.MediaStoreSyncEngine
import com.kleargallery.core.data.sync.SyncPreferences
import com.kleargallery.core.data.vault.VaultManager
import com.kleargallery.core.rustbridge.MediaAnalysisEngine

class DataGraph private constructor(
    val mediaRepository: MediaRepository,
    val vaultManager: VaultManager,
) {
    companion object {
        fun create(
            context: Context,
            analysisEngine: MediaAnalysisEngine,
        ): DataGraph {
            val appContext = context.applicationContext
            val database = GalleryDatabase.create(appContext)
            val syncPreferences = SyncPreferences(appContext)
            val syncEngine = MediaStoreSyncEngine(
                context = appContext,
                mediaDao = database.mediaDao(),
                syncPreferences = syncPreferences,
            )
            val analyzerRunner = MediaAnalyzerRunner(
                context = appContext,
                mediaDao = database.mediaDao(),
                engine = analysisEngine,
            )
            val vaultManager = VaultManager(
                context = appContext,
                vaultDao = database.vaultDao(),
            )
            val repository = MediaRepository(
                context = appContext,
                mediaDao = database.mediaDao(),
                tagDao = database.tagDao(),
                syncPreferences = syncPreferences,
                syncEngine = syncEngine,
                analyzerRunner = analyzerRunner,
                vaultManager = vaultManager,
            )
            return DataGraph(
                mediaRepository = repository,
                vaultManager = vaultManager,
            )
        }
    }
}
