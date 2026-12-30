package io.github.daisukikaffuchino.han1meviewer.ui.viewmodel

import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PagedListLoaderTest {

    private data class FakeItem(val id: String?, val label: String)
    private data class FakePage(
        val items: List<FakeItem>,
        val maxPage: Int = 3,
        val header: String = "",
    )

    @Test
    fun `mergeDistinctByKey preserves order deduplicates keys and keeps null keys`() {
        val existing = listOf(FakeItem("1", "a"), FakeItem(null, "anon-1"), FakeItem("2", "b"))
        val incoming = listOf(
            FakeItem("2", "b-dup"),
            FakeItem("3", "c"),
            FakeItem(null, "anon-2"),
            FakeItem("3", "c-dup"),
        )

        val (merged, addedCount) = mergeDistinctByKey(existing, incoming, FakeItem::id)

        assertEquals(2, addedCount)
        assertEquals(listOf("a", "anon-1", "b", "c", "anon-2"), merged.map(FakeItem::label))
    }

    @Test
    fun `refresh and loadNext accumulate unique items and stop on empty or duplicate page`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val loader = PagedListLoader<FakePage, FakeItem>(
            scope = scope,
            key = FakeItem::id,
            extractItems = FakePage::items,
            extractTotalPages = FakePage::maxPage,
            emptyIncomingAsNoMore = true,
        )

        loader.refresh {
            flowOf(
                PagedUiState.Loading,
                PagedUiState.Success(
                    FakePage(listOf(FakeItem("1", "one"), FakeItem("2", "two")), maxPage = 3)
                ),
            )
        }
        assertEquals(listOf("1", "2"), loader.items.value.map(FakeItem::id))
        assertEquals(1, loader.loadedPage.value)
        assertEquals(3, loader.totalPages.value)
        assertTrue(loader.hasMore.value)
        assertFalse(loader.isLoading)

        loader.loadNext { page ->
            assertEquals(2, page)
            flowOf(
                PagedUiState.Success(
                    FakePage(listOf(FakeItem("2", "dup"), FakeItem("3", "three")), maxPage = 3)
                )
            )
        }
        assertEquals(listOf("1", "2", "3"), loader.items.value.map(FakeItem::id))
        assertEquals(2, loader.loadedPage.value)
        assertTrue(loader.hasMore.value)

        // 全重复页应判定为 NoMoreData 且关闭 hasMore
        loader.loadNext { page ->
            assertEquals(3, page)
            flowOf(PagedUiState.Success(FakePage(listOf(FakeItem("1", "dup")), maxPage = 3)))
        }
        assertIs<PagedUiState.NoMoreData>(loader.uiState.value)
        assertFalse(loader.hasMore.value)
        assertEquals(listOf("1", "2", "3"), loader.items.value.map(FakeItem::id))

        scope.cancel()
    }

    @Test
    fun `new refresh cancels stale in-flight request so outdated response never overwrites state`() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val gate = CompletableDeferred<Unit>()
            val loader = PagedListLoader<FakePage, FakeItem>(
                scope = scope,
                key = FakeItem::id,
                extractItems = FakePage::items,
            )

            loader.refresh {
                flow {
                    emit(PagedUiState.Loading)
                    gate.await()
                    emit(PagedUiState.Success(FakePage(listOf(FakeItem("old", "stale")))))
                }
            }
            assertTrue(loader.isLoading)

            loader.refresh {
                flowOf(PagedUiState.Success(FakePage(listOf(FakeItem("new", "fresh")))))
            }
            gate.complete(Unit)

            assertEquals(listOf("new"), loader.items.value.map(FakeItem::id))
            assertFalse(loader.isLoading)
            scope.cancel()
        }

    @Test
    fun `goToPage replaces items and reset errors or local mutations preserve safety`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val loader = PagedListLoader<FakePage, FakeItem>(
            scope = scope,
            key = FakeItem::id,
            extractItems = FakePage::items,
            extractTotalPages = FakePage::maxPage,
        )

        loader.goToPage(4) { page ->
            assertEquals(4, page)
            flowOf(
                PagedUiState.Success(
                    FakePage(listOf(FakeItem("4a", "a"), FakeItem("4b", "b")), maxPage = 5)
                )
            )
        }
        assertEquals(4, loader.loadedPage.value)
        assertEquals(5, loader.totalPages.value)
        assertEquals(listOf("4a", "4b"), loader.items.value.map(FakeItem::id))

        // 越界删除不崩溃，合法删除生效
        loader.removeAt(99)
        loader.removeAt(-1)
        loader.removeAt(0)
        assertEquals(listOf("4b"), loader.items.value.map(FakeItem::id))

        // 加载失败时保留已有缓存与条目
        val failure = IllegalStateException("boom")
        loader.loadNext { flowOf(PagedUiState.Error(failure)) }
        val errorState = assertIs<PagedUiState.Error<FakePage>>(loader.uiState.value)
        assertEquals(failure, errorState.throwable)
        assertEquals(listOf("4b"), loader.items.value.map(FakeItem::id))

        // setError(clearItems = true) 清空列表与页码
        loader.setError(failure, clearItems = true)
        assertTrue(loader.items.value.isEmpty())
        assertEquals(0, loader.loadedPage.value)
        assertFalse(loader.hasMore.value)

        scope.cancel()
    }

    @Test
    fun `mergePayload and UiState adapter preserve header across subsequent pages`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val finishedResults = mutableListOf<Boolean>()
        val loader = PagedListLoader<FakePage, FakeItem>(
            scope = scope,
            key = FakeItem::id,
            extractItems = FakePage::items,
            extractTotalPages = FakePage::maxPage,
            mergePayload = { previous, incoming, mergedItems, replace ->
                FakePage(
                    items = mergedItems,
                    maxPage = incoming.maxPage,
                    header = if (replace) incoming.header else previous?.header.orEmpty(),
                )
            },
            onRequestFinished = { finishedResults.add(it) },
        )

        loader.refresh {
            flowOf<UiState<FakePage>>(
                UiState.Loading,
                UiState.Success(FakePage(listOf(FakeItem("1", "one")), maxPage = 2, header = "artists")),
            ).asPagedUiState()
        }
        loader.loadNext {
            flowOf<UiState<FakePage>>(
                UiState.Success(FakePage(listOf(FakeItem("2", "two")), maxPage = 2, header = "")),
            ).asPagedUiState()
        }

        val success = assertIs<PagedUiState.Success<FakePage>>(loader.uiState.value)
        assertEquals("artists", success.data.header)
        assertEquals(listOf("1", "2"), success.data.items.map(FakeItem::id))
        assertEquals(listOf(true, true), finishedResults)

        scope.cancel()
    }

    @Test
    fun `emitLoadingOnAppend preserves cached payload on append error and previous payload on merge`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val loader = PagedListLoader<FakePage, FakeItem>(
            scope = scope,
            key = FakeItem::id,
            extractItems = FakePage::items,
            extractTotalPages = FakePage::maxPage,
            mergePayload = { previous, incoming, mergedItems, replace ->
                FakePage(
                    items = mergedItems,
                    maxPage = incoming.maxPage,
                    header = if (replace) incoming.header else previous?.header.orEmpty(),
                )
            },
        )

        loader.loadPage(
            page = 1,
            replace = true,
            clearBeforeLoad = true,
            emitLoadingOnReplace = true,
            emitLoadingOnAppend = true,
            fetch = {
                flowOf(
                    PagedUiState.Loading,
                    PagedUiState.Success(
                        FakePage(listOf(FakeItem("1", "one")), maxPage = 3, header = "keep-me")
                    ),
                )
            },
        )

        // 追加页失败时即使 emitLoadingOnAppend = true，Error.cached 仍应保留已成功页，不能降级成首屏错
        val boom = IllegalStateException("page2 failed")
        loader.loadPage(
            page = 2,
            replace = false,
            clearBeforeLoad = false,
            emitLoadingOnAppend = true,
            fetch = { flowOf(PagedUiState.Loading, PagedUiState.Error(boom)) },
        )
        val errorState = assertIs<PagedUiState.Error<FakePage>>(loader.uiState.value)
        assertEquals(boom, errorState.throwable)
        assertEquals("keep-me", errorState.cached?.header)
        assertEquals(listOf("1"), loader.items.value.map(FakeItem::id))

        // 重试第 2 页成功时 mergePayload 仍应拿到第 1 页的 previous header
        loader.loadPage(
            page = 2,
            replace = false,
            clearBeforeLoad = false,
            emitLoadingOnAppend = true,
            fetch = {
                flowOf(
                    PagedUiState.Loading,
                    PagedUiState.Success(FakePage(listOf(FakeItem("2", "two")), maxPage = 3, header = "")),
                )
            },
        )
        val merged = assertIs<PagedUiState.Success<FakePage>>(loader.uiState.value)
        assertEquals("keep-me", merged.data.header)
        assertEquals(listOf("1", "2"), merged.data.items.map(FakeItem::id))

        scope.cancel()
    }

    @Test
    fun `retry replays failed loadNext cached refresh and goToPage without skipping pages`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val loader = PagedListLoader<FakePage, FakeItem>(
            scope = scope,
            key = FakeItem::id,
            extractItems = FakePage::items,
            extractTotalPages = FakePage::maxPage,
        )

        var page2Attempts = 0
        loader.refresh {
            flowOf(PagedUiState.Success(FakePage(listOf(FakeItem("1", "one")), maxPage = 3)))
        }
        loader.loadNext { page ->
            assertEquals(2, page)
            page2Attempts++
            if (page2Attempts == 1) {
                flowOf(PagedUiState.Error(IllegalStateException("network")))
            } else {
                flowOf(PagedUiState.Success(FakePage(listOf(FakeItem("2", "two")), maxPage = 3)))
            }
        }
        assertIs<PagedUiState.Error<FakePage>>(loader.uiState.value)
        assertEquals(1, loader.loadedPage.value)

        // 重试失败的下一页（应重发第 2 页而不是跳到第 3 页）
        assertTrue(loader.retry())
        assertEquals(2, page2Attempts)
        assertEquals(2, loader.loadedPage.value)
        assertEquals(listOf("1", "2"), loader.items.value.map(FakeItem::id))

        // 缓存刷新（replace=true）失败后重试，应重刷第 1 页替换而非追加
        var refreshAttempts = 0
        loader.refresh(clearBeforeLoad = false) {
            refreshAttempts++
            if (refreshAttempts == 1) {
                flowOf(PagedUiState.Error(IllegalStateException("refresh failed")))
            } else {
                flowOf(PagedUiState.Success(FakePage(listOf(FakeItem("1-new", "fresh")), maxPage = 3)))
            }
        }
        assertIs<PagedUiState.Error<FakePage>>(loader.uiState.value)
        assertTrue(loader.retry())
        assertEquals(2, refreshAttempts)
        assertEquals(1, loader.loadedPage.value)
        assertEquals(listOf("1-new"), loader.items.value.map(FakeItem::id))

        // clear 后不应残留上次请求
        loader.clear()
        assertFalse(loader.retry())

        scope.cancel()
    }
}
