package io.github.daisukikaffuchino.han1meviewer.logic.platform

import androidx.work.WorkManager
import androidx.work.await
import io.github.daisukikaffuchino.han1meviewer.worker.HanimeDownloadManager
import io.github.daisukikaffuchino.han1meviewer.worker.HanimeDownloadWorker
import io.github.daisukikaffuchino.utils.application
import kotlinx.coroutines.flow.Flow

object AndroidDownloadWorkController : DownloadWorkController {
    override suspend fun prune() {
        WorkManager.getInstance(application).pruneWork().await()
    }

    override suspend fun initialize() {
        HanimeDownloadManager.init()
    }

    override fun runningCount(): Flow<Int> =
        HanimeDownloadWorker.getRunningWorkInfoCount(application)
}
