package com.kleargallery.app

import android.content.Context
import android.util.Log
import com.kleargallery.core.data.DataGraph
import com.kleargallery.core.data.repository.MediaRepository
import com.kleargallery.core.rustbridge.MediaAnalysisEngine
import com.kleargallery.core.rustbridge.MediaAnalysisEngineFactory

class AppContainer(context: Context) {
    val analysisEngine: MediaAnalysisEngine = MediaAnalysisEngineFactory.create().also {
        Log.i("KlearGallery", "Active analysis engine: ${it.engineName} (nativeRust=${it.isNativeRust})")
    }
    private val dataGraph: DataGraph = DataGraph.create(context, analysisEngine)
    val mediaRepository: MediaRepository = dataGraph.mediaRepository
}
