package io.github.daisukikaffuchino.han1meviewer.worker

import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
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
            /** 已存在于 WorkManager 的活跃任务 ID */
            val existingWorkId: UUID? = null,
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
            // 接管 WorkManager 已恢复的任务，避免 REPLACE 打断正在停止的前台服务
            val schedulable = entity.state != DownloadState.Paused &&
                entity.state != DownloadState.Failed
            val workInfos = if (schedulable) {
                runSuspendCatching {
                    workManager.getWorkInfosForUniqueWorkFlow(entity.videoCode).first()
                }.onFailure {
                    LogUtil.w(TAG, "查询已有任务失败：${entity.videoCode} (${it.message})")
                }.getOrNull()
            } else {
                null
            }
            val activeWork = workInfos?.lastOrNull { !it.state.isFinished }
            val activeStoppedByFgsTimeout =
                activeWork?.stopReason == WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT
            val historyStoppedByFgsTimeout = workInfos?.any {
                it.state.isFinished &&
                    it.stopReason == WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT
            } == true
            if (activeStoppedByFgsTimeout ||
                (activeWork == null && historyStoppedByFgsTimeout)
            ) {
                // 上次因 FGS 超时被停止：暂停并阻止自动恢复，等待用户手动恢复
                DatabaseRepo.HanimeDownload.updateUnfinishedState(
                    videoCode = entity.videoCode,
                    quality = entity.quality,
                    state = DownloadState.Paused,
                )
                LogUtil.w(
                    TAG,
                    "上次任务因前台服务超时被停止，不再自动恢复：videoCode=${entity.videoCode}",
                )
                cancelWorkForFgsTimeout(entity.videoCode)
                return@forEach
            }
            if (activeWork != null) {
                LogUtil.i(
                    TAG,
                    "发现已有任务：videoCode=${entity.videoCode}, workId=${activeWork.id}, state=${activeWork.state}",
                )
                downloadChannel.send(
                    DownloadMsg.Add(
                        args = args,
                        state = entity.state,
                        existingWorkId = activeWork.id,
                    )
                )
            } else {
                downloadChannel.send(DownloadMsg.Add(args, state = entity.state))
            }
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
                existingWorkId = msg.existingWorkId,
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
            var fgsTimedOut = false
            try {
                val finishedInfo = if (command.existingWorkId != null) {
                    LogUtil.d(
                        TAG,
                        "launchDownload (adopt): ${command.task.videoCode}, workId=${command.existingWorkId}",
                    )
                    awaitWorkCompletion(command.task.videoCode, command.existingWorkId)
                } else {
                    LogUtil.d(TAG, "launchDownload (start): ${command.task.videoCode}")
                    val workId = startWork(command.task, redownload = command.redownload)
                    awaitWorkCompletion(command.task.videoCode, workId)
                }
                fgsTimedOut =
                    finishedInfo?.stopReason == WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT
                if (fgsTimedOut) {
                    LogUtil.w(
                        TAG,
                        "前台服务超时被系统停止：videoCode=${command.task.videoCode}, " +
                            "workId=${finishedInfo?.id}, stopReason=${finishedInfo?.stopReason}",
                    )
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                LogUtil.e(TAG, "监控下载任务异常：${command.task.videoCode}", e)
            } finally {
                LogUtil.d(TAG, "launchDownload (end): ${command.task.videoCode}")
                withContext(NonCancellable) {
                    if (fgsTimedOut) {
                        // FGS 配额耗尽/超时后暂停任务并取消重试，避免立即再次启动前台服务
                        markPaused(command.task)
                        cancelWorkForFgsTimeout(command.task.videoCode)
                    }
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
    ): UUID {
        val request = HanimeDownloadWorker.build(constraintsRequired = !delete) {
            if (waiting && !delete) {
                addTag(HanimeDownloadWorker.TAG_WAITING_PLACEHOLDER)
            }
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
        }
        // 删除需替换同名任务；若已有任务仅是等待队列占位任务（不含前台服务）且现在提拔为正式下载，
        // 也允许替换，避免断网期间残留的占位任务被 KEEP 卡住正式下载；普通运行中任务保持 KEEP。
        val existingBeforeEnqueue = if (!delete && !waiting) {
            runSuspendCatching { findActiveWork(args.videoCode) }.getOrNull()
        } else {
            null
        }
        val replaceWaitingPlaceholder =
            existingBeforeEnqueue?.tags?.contains(HanimeDownloadWorker.TAG_WAITING_PLACEHOLDER) == true
        val policy = if (delete || replaceWaitingPlaceholder) {
            ExistingWorkPolicy.REPLACE
        } else {
            ExistingWorkPolicy.KEEP
        }
        workManager.beginUniqueWork(args.videoCode, policy, request).enqueue().await()
        if (!delete) {
            val active = runSuspendCatching {
                findActiveWork(args.videoCode)
            }.onFailure {
                LogUtil.w(TAG, "入队后查询任务失败：${args.videoCode} (${it.message})")
            }.getOrNull()
            if (active != null && active.id != request.id) {
                LogUtil.i(
                    TAG,
                    "已有同名任务，接管而不是替换：videoCode=${args.videoCode}, workId=${active.id}, state=${active.state}",
                )
                return active.id
            }
        }
        return request.id
    }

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
     * 通过 WorkManager Flow 等待指定 workId 结束或因 FGS 超时中断，避免 LiveData.observeForever 的主线程限制与泄漏。
     */
    private suspend fun awaitWorkCompletion(videoCode: String, workId: UUID): WorkInfo? {
        var seen = false
        var terminalInfo: WorkInfo? = null
        workManager.getWorkInfosForUniqueWorkFlow(videoCode)
            .first { workInfos ->
                val info = workInfos.firstOrNull { it.id == workId }
                if (info != null) {
                    seen = true
                    if (info.stopReason == WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT ||
                        info.state.isFinished
                    ) {
                        terminalInfo = info
                        true
                    } else {
                        false
                    }
                } else {
                    seen || workInfos.isNotEmpty()
                }
            }
        return terminalInfo
    }

    /** 当前仍在队列/执行中的任务 */
    private suspend fun findActiveWork(videoCode: String): WorkInfo? =
        workManager.getWorkInfosForUniqueWorkFlow(videoCode).first()
            .lastOrNull { !it.state.isFinished }

    /** 取消 FGS 超时任务的自动重试 */
    private suspend fun cancelWorkForFgsTimeout(videoCode: String) {
        runSuspendCatching {
            workManager.cancelUniqueWork(videoCode).await()
        }.onFailure {
            LogUtil.w(TAG, "取消失败任务的重试失败：$videoCode (${it.message})")
        }.onSuccess {
            LogUtil.i(TAG, "已取消前台服务超时任务的重试：$videoCode")
        }
    }
}
