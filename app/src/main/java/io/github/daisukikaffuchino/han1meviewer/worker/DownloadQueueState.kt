package io.github.daisukikaffuchino.han1meviewer.worker

import io.github.daisukikaffuchino.han1meviewer.logic.state.DownloadState
import java.util.UUID

/**
 * 下载队列与并发槽位状态机（仅由单线程/单 actor 协程串行驱动）。
 *
 * 每个活跃任务分配唯一递增 [token]，用于防止旧任务协程结束时误删新任务的活跃记录。
 */
internal class DownloadQueueState<T>(
    initialLimit: Int,
    private val keyOf: (T) -> String,
) {
    data class ActiveTask<T>(
        val token: Long,
        val task: T,
    )

    data class StartCommand<T>(
        val token: Long,
        val task: T,
        val redownload: Boolean = false,
        /** 已存在于 WorkManager 的活跃任务 ID（非空时直接接管监听，不再重新入队）。 */
        val existingWorkId: UUID? = null,
    )

    sealed interface AddOutcome<out T> {
        data object Duplicate : AddOutcome<Nothing>
        data object Ignored : AddOutcome<Nothing>
        data class Start<T>(val command: StartCommand<T>) : AddOutcome<T>
        data class EnqueueWaiting<T>(val task: T, val redownload: Boolean) : AddOutcome<T>
    }

    data class ResumeOutcome<T>(
        val evicted: List<ActiveTask<T>>,
        val started: StartCommand<T>?,
    )

    data class StopOutcome<T>(
        val stoppedActive: ActiveTask<T>?,
        val promoted: List<StartCommand<T>>,
    )

    data class DeleteOutcome<T>(
        val removedActive: ActiveTask<T>?,
        val promoted: List<StartCommand<T>>,
    )

    var maxConcurrent: Int = normalizeLimit(initialLimit)
        private set

    private var nextToken: Long = 0L
    private val active = linkedMapOf<String, ActiveTask<T>>()
    private val waiting = ArrayDeque<T>()

    val activeCount: Int get() = active.size
    val waitingCount: Int get() = waiting.size

    fun onAdd(
        task: T,
        redownload: Boolean = false,
        waitingOnly: Boolean = false,
        state: DownloadState = DownloadState.Unknown,
        existingWorkId: UUID? = null,
    ): AddOutcome<T> {
        val key = keyOf(task)
        if (key in active || waiting.any { keyOf(it) == key }) {
            return AddOutcome.Duplicate
        }
        if (existingWorkId != null) {
            val command = activate(key, task, redownload = false, existingWorkId = existingWorkId)
            return AddOutcome.Start(command)
        }
        if (waitingOnly) {
            waiting.addLast(task)
            return AddOutcome.EnqueueWaiting(task, redownload)
        }
        return if (
            active.size < maxConcurrent &&
            (state == DownloadState.Downloading || state == DownloadState.Unknown)
        ) {
            val command = activate(key, task, redownload)
            AddOutcome.Start(command)
        } else {
            when (state) {
                DownloadState.Downloading -> {
                    waiting.addFirst(task)
                    AddOutcome.EnqueueWaiting(task, redownload)
                }

                DownloadState.Queued, DownloadState.Unknown -> {
                    waiting.addLast(task)
                    AddOutcome.EnqueueWaiting(task, redownload)
                }

                else -> AddOutcome.Ignored
            }
        }
    }

    fun onResume(task: T): ResumeOutcome<T> {
        val key = keyOf(task)
        if (key in active) {
            return ResumeOutcome(evicted = emptyList(), started = null)
        }
        waiting.removeAll { keyOf(it) == key }
        val evicted = mutableListOf<ActiveTask<T>>()
        while (active.size >= maxConcurrent && active.isNotEmpty()) {
            val (oldestKey, oldestEntry) = active.entries.first()
            active.remove(oldestKey)
            waiting.addLast(oldestEntry.task)
            evicted += oldestEntry
        }
        val started = activate(key, task, redownload = false)
        return ResumeOutcome(evicted = evicted, started = started)
    }

    fun onStop(key: String): StopOutcome<T> {
        val removed = active.remove(key)
        return if (removed != null) {
            StopOutcome(stoppedActive = removed, promoted = promoteWaiting())
        } else {
            waiting.removeAll { keyOf(it) == key }
            StopOutcome(stoppedActive = null, promoted = emptyList())
        }
    }

    fun onDelete(key: String): DeleteOutcome<T> {
        val removed = active.remove(key)
        if (removed == null) {
            waiting.removeAll { keyOf(it) == key }
        }
        return DeleteOutcome(removedActive = removed, promoted = promoteWaiting())
    }

    fun onWorkFinished(key: String, token: Long): List<StartCommand<T>> {
        val current = active[key] ?: return emptyList()
        if (current.token != token) return emptyList()
        active.remove(key)
        return promoteWaiting()
    }

    fun onUpdateLimit(rawLimit: Int): List<StartCommand<T>> {
        maxConcurrent = normalizeLimit(rawLimit)
        return promoteWaiting()
    }

    private fun promoteWaiting(): List<StartCommand<T>> {
        val promoted = mutableListOf<StartCommand<T>>()
        while (active.size < maxConcurrent && waiting.isNotEmpty()) {
            val next = waiting.removeFirst()
            promoted += activate(keyOf(next), next, redownload = false)
        }
        return promoted
    }

    private fun activate(
        key: String,
        task: T,
        redownload: Boolean,
        existingWorkId: UUID? = null,
    ): StartCommand<T> {
        val token = ++nextToken
        active[key] = ActiveTask(token, task)
        return StartCommand(
            token = token,
            task = task,
            redownload = redownload,
            existingWorkId = existingWorkId,
        )
    }

    companion object {
        fun normalizeLimit(value: Int): Int = if (value > 0) value else Int.MAX_VALUE
    }
}
