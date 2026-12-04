package io.github.daisukikaffuchino.han1meviewer.worker

import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import io.github.daisukikaffuchino.han1meviewer.logic.DatabaseRepo
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.dao.DownloadDatabase
import io.github.daisukikaffuchino.han1meviewer.logic.entity.download.HanimeDownloadEntity
import io.github.daisukikaffuchino.han1meviewer.logic.state.DownloadState
import io.github.daisukikaffuchino.han1meviewer.util.runSuspendCatching
import io.github.daisukikaffuchino.utils.LogUtil
import io.github.daisukikaffuchino.utils.applicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * 下载调度管理器：通过单一串行 Channel 维护活跃下载槽位与等待队列，
 * 并通过 WorkManager Flow 监听任务结束以推进队列。
 */
object HanimeDownloadManager {

    private const val TAG = "HanimeDownloadManager"

    const val MAX_CONCURRENT_DOWNLOAD_DEF = 2

    private val workManager = WorkManager.getInstance(applicationContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private sealed class DownloadMsg {
        data class Add(
            val args: HanimeDownloadWorker.Args,
            val redownload: Boolean = false,
            val waiting: Boolean = false,
            val state: DownloadState = DownloadState.Unknown,
        ) : DownloadMsg()

        data class Resume(val args: HanimeDownloadWorker.Args) : DownloadMsg()
        data class Stop(val args: HanimeDownloadWorker.Args) : DownloadMsg()
        data class Delete(val args: HanimeDownloadWorker.Args) : DownloadMsg()
        data class WorkFinished(val videoCode: String, val token: Long) : DownloadMsg()
        data class UpdateLimit(val limit: Int) : DownloadMsg()
    }

    private val downloadChannel = Channel<DownloadMsg>(capacity = Channel.UNLIMITED)
    private val queueState = DownloadQueueState<HanimeDownloadWorker.Args>(
        initialLimit = SettingsRepository.downloadCountLimit,
        keyOf = HanimeDownloadWorker.Args::videoCode,
    )
    private val activeWatchers = hashMapOf<Long, Job>()

    @Volatile
    private var currentLimit: Int = DownloadQueueState.normalizeLimit(SettingsRepository.downloadCountLimit)

    var maxConcurrentDownloadCount: Int
        get() = currentLimit
        set(value) {
            val normalized = DownloadQueueState.normalizeLimit(value)
            currentLimit = normalized
            downloadChannel.trySend(DownloadMsg.UpdateLimit(normalized))
        }

    init {
        scope.launch {
            for (msg in downloadChannel) {
                when (msg) {
                    is DownloadMsg.Add -> handleAdd(msg)
                    is DownloadMsg.Resume -> handleResume(msg)
                    is DownloadMsg.Stop -> handleStop(msg)
                    is DownloadMsg.Delete -> handleDelete(msg)
                    is DownloadMsg.WorkFinished -> handleWorkFinished(msg)
                    is DownloadMsg.UpdateLimit -> handleUpdateLimit(msg)
                }
            }
        }
    }

    /**
     * 初始化，加载所有未完成的下载任务
     */
    suspend fun init() {
        LogUtil.d(TAG, "init")
        val allDownloading =
            DownloadDatabase.instance.hanimeDownloadDao.loadAllDownloadingHanimeOnce()
        allDownloading.forEach { entity ->
            val args = HanimeDownloadWorker.Args.fromEntity(entity)
            downloadChannel.send(DownloadMsg.Add(args, state = entity.state))
        }
    }

    fun addTask(
        args: HanimeDownloadWorker.Args,
        redownload: Boolean = false,
        waiting: Boolean = false,
    ) {
        downloadChannel.trySend(DownloadMsg.Add(args, redownload, waiting))
    }

    fun resumeTask(entity: HanimeDownloadEntity) {
        val args = HanimeDownloadWorker.Args.fromEntity(entity)
        downloadChannel.trySend(DownloadMsg.Resume(args))
    }

    fun stopTask(entity: HanimeDownloadEntity) {
        val args = HanimeDownloadWorker.Args.fromEntity(entity)
        downloadChannel.trySend(DownloadMsg.Stop(args))
    }

    fun deleteTask(entity: HanimeDownloadEntity) {
        val args = HanimeDownloadWorker.Args.fromEntity(entity)
        downloadChannel.trySend(DownloadMsg.Delete(args))
    }

    private suspend fun handleAdd(msg: DownloadMsg.Add) {
        when (
            val outcome = queueState.onAdd(
                task = msg.args,
                redownload = msg.redownload,
                waitingOnly = msg.waiting,
                state = msg.state,
            )
        ) {
            DownloadQueueState.AddOutcome.Duplicate -> {
                LogUtil.d(TAG, "任务已存在或在等待队列：${msg.args.videoCode}")
            }

            DownloadQueueState.AddOutcome.Ignored -> Unit

            is DownloadQueueState.AddOutcome.Start -> {
                LogUtil.d(TAG, "添加并启动任务：${msg.args.videoCode}")
                launchWatcher(outcome.command)
            }

            is DownloadQueueState.AddOutcome.EnqueueWaiting -> {
                LogUtil.d(TAG, "任务加入等待队列：${msg.args.videoCode}")
                enqueueWaitingWork(outcome.task, outcome.redownload)
            }
        }
    }

    private suspend fun handleResume(msg: DownloadMsg.Resume) {
        val outcome = queueState.onResume(msg.args)
        if (outcome.started == null) {
            LogUtil.d(TAG, "任务已在下载中，无需恢复：${msg.args.videoCode}")
            return
        }
        LogUtil.d(TAG, "恢复任务：${msg.args.videoCode}")
        outcome.evicted.forEach { evicted ->
            activeWatchers.remove(evicted.token)?.cancel()
            stopWork(evicted.task, markAsPaused = false)
            markQueued(evicted.task)
            LogUtil.d(TAG, "任务已满，让出槽位回到等待队列：${evicted.task.videoCode}")
        }
        launchWatcher(outcome.started)
    }

    private suspend fun handleStop(msg: DownloadMsg.Stop) {
        val outcome = queueState.onStop(msg.args.videoCode)
        if (outcome.stoppedActive != null) {
            LogUtil.d(TAG, "停止任务：${msg.args.videoCode}")
            activeWatchers.remove(outcome.stoppedActive.token)?.cancel()
            stopWork(outcome.stoppedActive.task, markAsPaused = true)
            outcome.promoted.forEach(::launchWatcher)
        } else {
            LogUtil.d(TAG, "停止等待队列任务：${msg.args.videoCode}")
            markPaused(msg.args)
        }
    }

    private suspend fun handleDelete(msg: DownloadMsg.Delete) {
        val outcome = queueState.onDelete(msg.args.videoCode)
        if (outcome.removedActive != null) {
            LogUtil.d(TAG, "从正在下载列表中删除任务：${msg.args.videoCode}")
            activeWatchers.remove(outcome.removedActive.token)?.cancel()
        } else {
            LogUtil.d(TAG, "从等待队列中删除任务：${msg.args.videoCode}")
        }
        deleteWork(msg.args)
        outcome.promoted.forEach(::launchWatcher)
    }

    private fun handleWorkFinished(msg: DownloadMsg.WorkFinished) {
        activeWatchers.remove(msg.token)
        val promoted = queueState.onWorkFinished(msg.videoCode, msg.token)
        promoted.forEach(::launchWatcher)
    }

    private fun handleUpdateLimit(msg: DownloadMsg.UpdateLimit) {
        val promoted = queueState.onUpdateLimit(msg.limit)
        promoted.forEach(::launchWatcher)
    }

    private fun launchWatcher(command: DownloadQueueState.StartCommand<HanimeDownloadWorker.Args>) {
        val job = scope.launch {
            try {
                LogUtil.d(TAG, "launchDownload (start): ${command.task.videoCode}")
                val workId = startWork(command.task, redownload = command.redownload)
                awaitWorkCompletion(command.task.videoCode, workId)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                LogUtil.e(TAG, "监控下载任务异常：${command.task.videoCode}", e)
            } finally {
                LogUtil.d(TAG, "launchDownload (end): ${command.task.videoCode}")
                withContext(NonCancellable) {
                    downloadChannel.send(DownloadMsg.WorkFinished(command.task.videoCode, command.token))
                }
            }
        }
        activeWatchers[command.token] = job
    }

    private suspend fun startWork(
        args: HanimeDownloadWorker.Args,
        redownload: Boolean = false,
        waiting: Boolean = false,
        delete: Boolean = false,
    ): UUID = HanimeDownloadWorker.build(constraintsRequired = !delete) {
        setInputData(
            workDataOf(
                HanimeDownloadWorker.QUALITY to args.quality,
                HanimeDownloadWorker.DOWNLOAD_URL to args.downloadUrl,
                HanimeDownloadWorker.VIDEO_TYPE to args.videoType,
                HanimeDownloadWorker.HANIME_NAME to args.hanimeName,
                HanimeDownloadWorker.VIDEO_CODE to args.videoCode,
                HanimeDownloadWorker.COVER_URL to args.coverUrl,
                HanimeDownloadWorker.GROUP_ID to args.groupId,
                HanimeDownloadWorker.REDOWNLOAD to redownload,
                HanimeDownloadWorker.IN_WAITING_QUEUE to waiting,
                HanimeDownloadWorker.DELETE to delete,
            )
        )
    }.apply {
        workManager.beginUniqueWork(
            args.videoCode,
            ExistingWorkPolicy.REPLACE,
            this,
        ).enqueue().await()
    }.id

    private suspend fun stopWork(args: HanimeDownloadWorker.Args, markAsPaused: Boolean) {
        runSuspendCatching {
            workManager.cancelUniqueWork(args.videoCode).await()
            LogUtil.d(TAG, "stopWork (cancelUniqueWork): ${args.videoCode}")
        }.onFailure { t ->
            LogUtil.e(TAG, "停止下载任务失败：${args.videoCode}", t)
        }
        if (markAsPaused) {
            markPaused(args)
        }
    }

    private suspend fun markQueued(args: HanimeDownloadWorker.Args) {
        DatabaseRepo.HanimeDownload.updateUnfinishedState(
            videoCode = args.videoCode,
            quality = args.quality.orEmpty(),
            state = DownloadState.Queued,
        )
    }

    private suspend fun enqueueWaitingWork(
        args: HanimeDownloadWorker.Args,
        redownload: Boolean = false,
    ) {
        val entity = DatabaseRepo.HanimeDownload.find(args.videoCode, args.quality.orEmpty())
        if (entity == null) {
            startWork(args, redownload = redownload, waiting = true)
        } else {
            markQueued(args)
        }
    }

    private suspend fun markPaused(args: HanimeDownloadWorker.Args) {
        DatabaseRepo.HanimeDownload.updateUnfinishedState(
            videoCode = args.videoCode,
            quality = args.quality.orEmpty(),
            state = DownloadState.Paused,
        )
    }

    private suspend fun deleteWork(args: HanimeDownloadWorker.Args) =
        startWork(args, delete = true)

    /**
     * 通过 WorkManager Flow 等待指定 workId 结束，避免 LiveData.observeForever 的主线程限制与泄漏。
     */
    private suspend fun awaitWorkCompletion(videoCode: String, workId: UUID) {
        var seen = false
        workManager.getWorkInfosForUniqueWorkFlow(videoCode)
            .first { workInfos ->
                val info = workInfos.firstOrNull { it.id == workId }
                if (info != null) {
                    seen = true
                    info.state.isFinished
                } else {
                    seen || workInfos.isNotEmpty()
                }
            }
    }
}
