package com.kleargallery.core.data.analysis

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.kleargallery.core.data.DataGraph
import com.kleargallery.core.rustbridge.MediaAnalysisEngineFactory
import java.util.concurrent.TimeUnit

class AutoScanWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return runCatching {
            val graph = DataGraph.create(applicationContext, MediaAnalysisEngineFactory.create())
            graph.mediaRepository.syncMediaStore()
            graph.mediaRepository.runSmartAnalysis()
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }
}

object AutoScanScheduler {
    private const val WORK_NAME = "klear_gallery_auto_scan"

    fun setEnabled(context: Context, enabled: Boolean) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        if (!enabled) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }

        val constraints = Constraints.Builder()
            .setRequiresCharging(true)
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<AutoScanWorker>(12, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }
}
