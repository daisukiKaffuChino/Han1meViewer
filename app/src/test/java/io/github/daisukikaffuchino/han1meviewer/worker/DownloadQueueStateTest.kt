package io.github.daisukikaffuchino.han1meviewer.worker

import io.github.daisukikaffuchino.han1meviewer.logic.state.DownloadState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DownloadQueueStateTest {

    @Test
    fun `respects concurrency limit and promotes waiting tasks on completion`() {
        val queue = DownloadQueueState<String>(initialLimit = 2) { it }

        val first = assertIs<DownloadQueueState.AddOutcome.Start<String>>(queue.onAdd("v1"))
        val second = assertIs<DownloadQueueState.AddOutcome.Start<String>>(queue.onAdd("v2"))
        assertIs<DownloadQueueState.AddOutcome.EnqueueWaiting<String>>(queue.onAdd("v3"))
        assertEquals(2, queue.activeCount)
        assertEquals(1, queue.waitingCount)

        // Duplicate add is ignored
        assertIs<DownloadQueueState.AddOutcome.Duplicate>(queue.onAdd("v1"))
        assertIs<DownloadQueueState.AddOutcome.Duplicate>(queue.onAdd("v3"))

        val promoted = queue.onWorkFinished("v1", first.command.token)
        assertEquals(listOf("v3"), promoted.map { it.task })
        assertEquals(2, queue.activeCount)
        assertEquals(0, queue.waitingCount)

        assertEquals(emptyList(), queue.onWorkFinished("v2", second.command.token))
        assertEquals(1, queue.activeCount)
    }

    @Test
    fun `stale work finish token after stop and resume does not remove active task`() {
        val queue = DownloadQueueState<String>(initialLimit = 1) { it }

        val initial = assertIs<DownloadQueueState.AddOutcome.Start<String>>(queue.onAdd("v1"))
        queue.onStop("v1")
        val resumed = queue.onResume("v1")
        assertNotNull(resumed.started)
        assertEquals(1, queue.activeCount)

        // Old watcher finishing late must not evict the resumed task
        queue.onWorkFinished("v1", initial.command.token)
        assertEquals(1, queue.activeCount)

        // Matching token clears the slot
        queue.onWorkFinished("v1", resumed.started.token)
        assertEquals(0, queue.activeCount)
    }

    @Test
    fun `waitingOnly add does not occupy an active concurrency slot`() {
        val queue = DownloadQueueState<String>(initialLimit = 2) { it }

        assertIs<DownloadQueueState.AddOutcome.EnqueueWaiting<String>>(
            queue.onAdd("v1", waitingOnly = true)
        )
        assertEquals(0, queue.activeCount)
        assertEquals(1, queue.waitingCount)
    }

    @Test
    fun `resume when full evicts oldest active task back to waiting queue`() {
        val queue = DownloadQueueState<String>(initialLimit = 2) { it }

        queue.onAdd("v1")
        queue.onAdd("v2")
        queue.onAdd("v3")

        val resume = queue.onResume("v3")
        assertEquals(listOf("v1"), resume.evicted.map { it.task })
        assertEquals("v3", resume.started?.task)
        assertEquals(2, queue.activeCount)
        assertEquals(1, queue.waitingCount)
        // Resuming an already-active task is a no-op
        assertNull(queue.onResume("v3").started)
    }

    @Test
    fun `updating concurrency limit promotes waiting tasks when raised and accepts zero as unlimited`() {
        val queue = DownloadQueueState<String>(initialLimit = 1) { it }

        queue.onAdd("v1")
        queue.onAdd("v2")
        queue.onAdd("v3")
        assertEquals(1, queue.activeCount)
        assertEquals(2, queue.waitingCount)

        val promoted = queue.onUpdateLimit(0) // unlimited
        assertEquals(Int.MAX_VALUE, queue.maxConcurrent)
        assertEquals(listOf("v2", "v3"), promoted.map { it.task })
        assertEquals(3, queue.activeCount)
        assertEquals(0, queue.waitingCount)

        // Lowering limit lets running tasks finish without evicting them, and blocks new starts
        assertEquals(emptyList(), queue.onUpdateLimit(1))
        assertIs<DownloadQueueState.AddOutcome.EnqueueWaiting<String>>(queue.onAdd("v4"))
        assertEquals(3, queue.activeCount)
        assertEquals(1, queue.waitingCount)
    }

    @Test
    fun `delete removes active task and promotes waiting task`() {
        val queue = DownloadQueueState<String>(initialLimit = 1) { it }

        queue.onAdd("v1")
        queue.onAdd("v2")
        val deleted = queue.onDelete("v1")
        assertEquals("v1", deleted.removedActive?.task)
        assertEquals(listOf("v2"), deleted.promoted.map { it.task })
        assertEquals(1, queue.activeCount)
        assertEquals(0, queue.waitingCount)
    }

    @Test
    fun `add with Downloading state takes priority at front of waiting queue`() {
        val queue = DownloadQueueState<String>(initialLimit = 1) { it }

        val first = assertIs<DownloadQueueState.AddOutcome.Start<String>>(queue.onAdd("v1"))
        queue.onAdd("v2", state = DownloadState.Queued)
        queue.onAdd("v3", state = DownloadState.Downloading)

        val promoted = queue.onWorkFinished("v1", first.command.token)
        assertEquals(listOf("v3"), promoted.map { it.task })
    }
}
