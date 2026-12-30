package io.github.daisukikaffuchino.han1meviewer.ui.viewmodel

import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.han1meviewer.logic.state.dataOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 分页列表统一快照：集中持有页面状态、去重累积后的条目、已加载页码、总页数与加载中/更多标记。
 */
data class PagedListState<out P : Any, out I>(
    val uiState: PagedUiState<P> = PagedUiState.Loading,
    val items: List<I> = emptyList(),
    val loadedPage: Int = 0,
    val totalPages: Int = 1,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = true,
) {
    val canLoadMore: Boolean
        get() = hasMore &&
            !isLoadingMore &&
            uiState !is PagedUiState.Loading &&
            uiState !is PagedUiState.NoMoreData &&
            uiState !is PagedUiState.Empty
}

/**
 * 通用按键去重合并：保持既有顺序，[key] 返回 null 的条目始终保留。
 *
 * @return `Pair(合并后的完整列表, 本次实际新增的条目数)`
 */
internal fun <I> mergeDistinctByKey(
    existing: List<I>,
    incoming: List<I>,
    key: (I) -> Any?,
): Pair<List<I>, Int> {
    if (incoming.isEmpty()) return existing to 0
    val seen = HashSet<Any>(existing.size + incoming.size)
    existing.forEach { item -> key(item)?.let(seen::add) }
    val added = ArrayList<I>(incoming.size)
    incoming.forEach { item ->
        val itemKey = key(item)
        if (itemKey == null || seen.add(itemKey)) {
            added.add(item)
        }
    }
    if (added.isEmpty()) return existing to 0
    return (existing + added) to added.size
}

/**
 * 将非分页 [UiState] 流适配为 [PagedUiState] 流，供统一交由 [PagedListLoader] 管理。
 */
fun <T> Flow<UiState<T>>.asPagedUiState(): Flow<PagedUiState<T>> = map { state ->
    when (state) {
        is UiState.Loading -> PagedUiState.Loading
        is UiState.Empty -> PagedUiState.Empty
        is UiState.Error -> PagedUiState.Error(state.throwable)
        is UiState.Success -> PagedUiState.Success(state.data)
    }
}

/**
 * 将 [PagedUiState] 映射回 [UiState]，便于只消费 [UiState] 的页面平滑复用 [PagedListLoader]。
 */
fun <T> PagedUiState<T>.toUiState(): UiState<T> = when (this) {
    is PagedUiState.Loading -> UiState.Loading
    is PagedUiState.Empty -> UiState.Empty
    is PagedUiState.NoMoreData -> UiState.Empty
    is PagedUiState.Error -> UiState.Error(throwable)
    is PagedUiState.Success -> UiState.Success(data)
}

/**
 * 零额外协程的派生 [StateFlow]：`.value` 同步计算保证读写一致，收集端自带 `distinctUntilChanged()`。
 */
fun <T, R> StateFlow<T>.mapState(transform: (T) -> R): StateFlow<R> =
    DerivedStateFlow(this, transform)

@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
private class DerivedStateFlow<T, R>(
    private val source: StateFlow<T>,
    private val transform: (T) -> R,
) : StateFlow<R> {
    override val value: R
        get() = transform(source.value)

    override val replayCache: List<R>
        get() = listOf(value)

    override suspend fun collect(collector: FlowCollector<R>): Nothing {
        source
            .map(transform)
            .distinctUntilChanged()
            .collect(collector)
        awaitCancellation()
    }
}

/**
 * 轻量无依赖的泛型分页状态机：统一收敛并发取消、分页累积、按键去重、末页判定与就地更新。
 *
 * - 同一实例同一时间至多存在一个活跃请求，新请求自动取消旧请求，消除快切筛选或连点刷新造成的竞态；
 * - 累积列表按 [key] 去重，杜绝 `LazyColumn` / `LazyVerticalGrid` 重复 key 崩溃；
 * - 零 Android / DI 依赖，支持在纯 JVM 单元测试中直接验证状态流转。
 */
class PagedListLoader<P : Any, I>(
    private val scope: CoroutineScope,
    private val key: (I) -> Any?,
    private val extractItems: (P) -> List<I>,
    private val extractTotalPages: (P) -> Int = { 1 },
    private val transformIncomingItems: suspend (List<I>) -> List<I> = { it },
    private val mergePayload: (previous: P?, incoming: P, mergedItems: List<I>, replace: Boolean) -> P =
        { _, incoming, _, _ -> incoming },
    private val emptyIncomingAsNoMore: Boolean = false,
    private val onPageLoaded: suspend (page: Int, payload: P, replace: Boolean) -> Unit = { _, _, _ -> },
    private val onRequestFinished: suspend (success: Boolean) -> Unit = {},
) {
    private val _state = MutableStateFlow(PagedListState<P, I>())
    val state: StateFlow<PagedListState<P, I>> = _state.asStateFlow()

    val uiState: StateFlow<PagedUiState<P>> = _state.mapState(PagedListState<P, I>::uiState)
    val items: StateFlow<List<I>> = _state.mapState(PagedListState<P, I>::items)
    val loadedPage: StateFlow<Int> = _state.mapState(PagedListState<P, I>::loadedPage)
    val totalPages: StateFlow<Int> = _state.mapState(PagedListState<P, I>::totalPages)
    val isLoadingMore: StateFlow<Boolean> = _state.mapState(PagedListState<P, I>::isLoadingMore)
    val hasMore: StateFlow<Boolean> = _state.mapState(PagedListState<P, I>::hasMore)

    private data class SavedLoadRequest<P : Any>(
        val page: Int,
        val replace: Boolean,
        val clearBeforeLoad: Boolean,
        val emitLoadingOnReplace: Boolean,
        val emitLoadingOnAppend: Boolean,
        val fetch: suspend () -> Flow<PagedUiState<P>>,
    )

    private var activeJob: Job? = null
    private var requestToken = 0L
    private var inFlight = false
    private var lastSuccessPayload: P? = null
    private var lastRequest: SavedLoadRequest<P>? = null

    val isLoading: Boolean
        get() = inFlight

    /**
     * 拉取指定页 [page]。
     *
     * @param page 目标页码（从 1 开始）
     * @param replace `true` 替换既有列表（首刷/跳页/单页分页模式）；`false` 按 [key] 去重追加
     * @param clearBeforeLoad `true` 请求前立即清空旧列表并进入 `Loading`
     * @param ignoreIfBusy `true` 若已有请求在飞则忽略（用于加载更多防抖）
     * @param emitLoadingOnReplace `replace` 请求开始或仓库发射 `Loading` 时是否切换 `uiState` 为 `Loading`
     * @param fetch 实际拉取逻辑，返回 [PagedUiState] 流
     */
    fun loadPage(
        page: Int,
        replace: Boolean,
        clearBeforeLoad: Boolean = false,
        ignoreIfBusy: Boolean = false,
        emitLoadingOnReplace: Boolean = true,
        emitLoadingOnAppend: Boolean = false,
        fetch: suspend () -> Flow<PagedUiState<P>>,
    ) {
        if (ignoreIfBusy && inFlight) return

        lastRequest = SavedLoadRequest(
            page = page,
            replace = replace,
            clearBeforeLoad = clearBeforeLoad,
            emitLoadingOnReplace = emitLoadingOnReplace,
            emitLoadingOnAppend = emitLoadingOnAppend,
            fetch = fetch,
        )

        activeJob?.cancel()
        val token = ++requestToken
        inFlight = true

        val shouldEmitLoading = clearBeforeLoad ||
            (replace && emitLoadingOnReplace) ||
            (!replace && emitLoadingOnAppend)

        if (clearBeforeLoad) {
            lastSuccessPayload = null
        }

        _state.update { current ->
            val nextItems = if (clearBeforeLoad) emptyList() else current.items
            val isAppendLoad = !replace && nextItems.isNotEmpty()
            current.copy(
                uiState = if (shouldEmitLoading) PagedUiState.Loading else current.uiState,
                items = nextItems,
                loadedPage = if (clearBeforeLoad) 0 else current.loadedPage,
                totalPages = if (clearBeforeLoad) 1 else current.totalPages,
                isLoadingMore = isAppendLoad,
                hasMore = if (replace) true else current.hasMore,
            )
        }

        val job = scope.launch {
            try {
                fetch().collect { incomingState ->
                    if (requestToken != token) return@collect
                    when (incomingState) {
                        is PagedUiState.Loading -> {
                            if (shouldEmitLoading) {
                                _state.update { it.copy(uiState = PagedUiState.Loading) }
                            }
                        }

                        is PagedUiState.Success -> {
                            val rawItems = extractItems(incomingState.data)
                            val preparedItems = transformIncomingItems(rawItems)
                            if (requestToken != token) return@collect

                            var publishedPayload: P = incomingState.data
                            _state.update { current ->
                                val baseItems = if (replace) emptyList() else current.items
                                val (mergedItems, addedCount) = mergeDistinctByKey(
                                    existing = baseItems,
                                    incoming = preparedItems,
                                    key = key,
                                )
                                val nextTotalPages = extractTotalPages(incomingState.data).coerceAtLeast(1)
                                val hasMoreNext = if (replace) {
                                    preparedItems.isNotEmpty()
                                } else {
                                    preparedItems.isNotEmpty() && addedCount > 0
                                }
                                publishedPayload = mergePayload(
                                    if (replace) null else (current.uiState.dataOrNull ?: lastSuccessPayload),
                                    incomingState.data,
                                    mergedItems,
                                    replace,
                                )
                                val nextUiState = when {
                                    preparedItems.isEmpty() && emptyIncomingAsNoMore -> PagedUiState.NoMoreData
                                    !replace && addedCount == 0 && emptyIncomingAsNoMore -> PagedUiState.NoMoreData
                                    else -> PagedUiState.Success(publishedPayload)
                                }
                                lastSuccessPayload = when {
                                    nextUiState is PagedUiState.Success -> publishedPayload
                                    replace && preparedItems.isEmpty() -> null
                                    else -> lastSuccessPayload
                                }
                                current.copy(
                                    uiState = nextUiState,
                                    items = mergedItems,
                                    loadedPage = when {
                                        preparedItems.isNotEmpty() -> page
                                        replace -> 0
                                        else -> current.loadedPage
                                    },
                                    totalPages = nextTotalPages,
                                    isLoadingMore = false,
                                    hasMore = hasMoreNext,
                                )
                            }
                            onPageLoaded(page, publishedPayload, replace)
                            onRequestFinished(true)
                        }

                        is PagedUiState.NoMoreData -> {
                            _state.update { current ->
                                current.copy(
                                    uiState = PagedUiState.NoMoreData,
                                    isLoadingMore = false,
                                    hasMore = false,
                                )
                            }
                            onRequestFinished(true)
                        }

                        is PagedUiState.Empty -> {
                            _state.update { current ->
                                current.copy(
                                    uiState = if (!replace && current.items.isNotEmpty()) {
                                        PagedUiState.NoMoreData
                                    } else {
                                        PagedUiState.Empty
                                    },
                                    items = if (replace) emptyList() else current.items,
                                    isLoadingMore = false,
                                    hasMore = false,
                                )
                            }
                            onRequestFinished(true)
                        }

                        is PagedUiState.Error -> {
                            _state.update { current ->
                                current.copy(
                                    uiState = PagedUiState.Error(
                                        throwable = incomingState.throwable,
                                        cached = incomingState.cached
                                            ?: current.uiState.dataOrNull
                                            ?: lastSuccessPayload,
                                    ),
                                    isLoadingMore = false,
                                )
                            }
                            onRequestFinished(false)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (requestToken == token) {
                    _state.update { current ->
                        current.copy(
                            uiState = PagedUiState.Error(
                                throwable = e,
                                cached = current.uiState.dataOrNull ?: lastSuccessPayload,
                            ),
                            isLoadingMore = false,
                        )
                    }
                    onRequestFinished(false)
                }
            } finally {
                if (requestToken == token) {
                    inFlight = false
                    activeJob = null
                }
            }
        }
        if (requestToken == token && job.isActive) {
            activeJob = job
        }
    }

    /** 刷新第 1 页。 */
    fun refresh(
        clearBeforeLoad: Boolean = false,
        emitLoadingOnReplace: Boolean = true,
        fetch: suspend () -> Flow<PagedUiState<P>>,
    ) {
        loadPage(
            page = 1,
            replace = true,
            clearBeforeLoad = clearBeforeLoad,
            ignoreIfBusy = false,
            emitLoadingOnReplace = emitLoadingOnReplace,
            fetch = fetch,
        )
    }

    /** 加载下一页；正在加载或已无更多时自动跳过。 */
    fun loadNext(
        emitLoading: Boolean = false,
        fetch: suspend (nextPage: Int) -> Flow<PagedUiState<P>>,
    ) {
        val snapshot = _state.value
        if (inFlight || !snapshot.hasMore || snapshot.uiState is PagedUiState.NoMoreData) return
        val nextPage = snapshot.loadedPage + 1
        loadPage(
            page = nextPage,
            replace = false,
            clearBeforeLoad = false,
            ignoreIfBusy = true,
            emitLoadingOnReplace = false,
            emitLoadingOnAppend = emitLoading,
            fetch = { fetch(nextPage) },
        )
    }

    /** 重试最近一次分页请求（刷新、加载更多或跳页均按原参数重发）。 */
    fun retry(): Boolean {
        if (inFlight) return false
        val request = lastRequest ?: return false
        loadPage(
            page = request.page,
            replace = request.replace,
            clearBeforeLoad = request.clearBeforeLoad,
            ignoreIfBusy = true,
            emitLoadingOnReplace = request.emitLoadingOnReplace,
            emitLoadingOnAppend = request.emitLoadingOnAppend,
            fetch = request.fetch,
        )
        return true
    }

    /** 跳页并替换当前内容。 */
    fun goToPage(
        page: Int,
        clearBeforeLoad: Boolean = true,
        fetch: suspend (page: Int) -> Flow<PagedUiState<P>>,
    ) {
        loadPage(
            page = page,
            replace = true,
            clearBeforeLoad = clearBeforeLoad,
            ignoreIfBusy = false,
            emitLoadingOnReplace = true,
            fetch = { fetch(page) },
        )
    }

    /** 就地修改条目列表，保留分页元数据。 */
    fun updateItems(transform: (List<I>) -> List<I>) {
        _state.update { current ->
            current.copy(items = transform(current.items))
        }
    }

    /** 安全按索引移除条目，越界时忽略。 */
    fun removeAt(index: Int) {
        updateItems { list ->
            if (index in list.indices) {
                list.toMutableList().apply { removeAt(index) }
            } else {
                list
            }
        }
    }

    /** 仅清空条目列表（保留外部页面状态，兼容旧有 clearCurrentList 语义）。 */
    fun clearItems() {
        _state.update { it.copy(items = emptyList()) }
    }

    /** 取消在飞请求并重置全部状态。 */
    fun clear(uiState: PagedUiState<P> = PagedUiState.Loading) {
        requestToken++
        activeJob?.cancel()
        activeJob = null
        inFlight = false
        lastSuccessPayload = null
        lastRequest = null
        _state.value = PagedListState(uiState = uiState)
    }

    /** 取消在飞请求并进入错误状态（如未登录拦截）。 */
    fun setError(throwable: Throwable, clearItems: Boolean = true) {
        requestToken++
        activeJob?.cancel()
        activeJob = null
        inFlight = false
        if (clearItems) {
            lastSuccessPayload = null
        }
        _state.update { current ->
            PagedListState(
                uiState = PagedUiState.Error(
                    throwable = throwable,
                    cached = if (clearItems) null else (current.uiState.dataOrNull ?: lastSuccessPayload),
                ),
                items = if (clearItems) emptyList() else current.items,
                loadedPage = if (clearItems) 0 else current.loadedPage,
                totalPages = if (clearItems) 1 else current.totalPages,
                isLoadingMore = false,
                hasMore = false,
            )
        }
    }
}
