package io.github.daisukikaffuchino.han1meviewer.ui.screen.search

import android.util.SparseArray
import androidx.core.util.size
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.entity.SearchHistoryEntity
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeInfo
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeInfo.Companion.NORMAL
import io.github.daisukikaffuchino.han1meviewer.logic.model.SearchOption
import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.han1meviewer.ui.component.FilledIconButton
import io.github.daisukikaffuchino.han1meviewer.ui.component.IconButton
import io.github.daisukikaffuchino.han1meviewer.ui.component.LoadMoreFooter
import io.github.daisukikaffuchino.han1meviewer.ui.component.PaginationPager
import io.github.daisukikaffuchino.han1meviewer.ui.component.VideoCardItem
import io.github.daisukikaffuchino.han1meviewer.ui.component.content.EmptyContent
import io.github.daisukikaffuchino.han1meviewer.ui.component.toUiMessage
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import io.github.daisukikaffuchino.han1meviewer.ui.preview.fakeHomePageVideos
import io.github.daisukikaffuchino.han1meviewer.ui.screen.rememberRandomLoadingHint
import io.github.daisukikaffuchino.han1meviewer.ui.theme.SpacingNormal
import io.github.daisukikaffuchino.han1meviewer.ui.theme.VideoNormalCardMinWidth
import io.github.daisukikaffuchino.han1meviewer.ui.theme.VideoSimplifiedCardMinWidth
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.SearchViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

// ─────────────────────────────────────────────
// 搜索主屏幕
// ─────────────────────────────────────────────

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    FlowPreview::class
)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onBack: () -> Unit,
    onOpenVideo: (String) -> Unit,
    onOpenAdvancedSearch: () -> Unit,
    initialQuery: String? = null,
) {
    val searchState by viewModel.searchStateFlow.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchFlow.collectAsStateWithLifecycle()
    val totalPages by viewModel.totalPagesFlow.collectAsStateWithLifecycle()
    val currentPage by viewModel.pageFlow.collectAsStateWithLifecycle()

    var searchQuery by rememberSaveable(initialQuery) { mutableStateOf(initialQuery ?: "") }
    var histories by remember { mutableStateOf<List<SearchHistoryEntity>>(emptyList()) }
    var hasSearched by rememberSaveable(initialQuery) { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isSearchFocused by remember { mutableStateOf(false) }
    val criteriaCollapsedFraction = rememberSaveable { mutableFloatStateOf(0f) }
    var criteriaHeightPx by remember { mutableIntStateOf(0) }
    var isLeavingScreen by remember { mutableStateOf(false) }

    val refreshState = rememberPullToRefreshState()
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = viewModel.gridFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = viewModel.gridFirstVisibleItemScrollOffset,
    )
    val focusReq = remember { FocusRequester() }
    val focusMgr = LocalFocusManager.current
    val kb = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val showPlayedIndicator = SettingsRepository.showPlayedIndicator
    val searchPagination = SettingsRepository.searchPagination

    // 搜索执行
    fun executeSearch() {
        viewModel.getHanimeSearchResult(
            viewModel.page,
            viewModel.query,
            viewModel.genre,
            viewModel.sort,
            viewModel.broad,
            viewModel.getSearchDate(),
            viewModel.duration,
            tagFlatten(viewModel.tagMap),
            brandFlatten(viewModel.brandMap)
        )
    }

    fun doSearch(resetScroll: Boolean = false) {
        viewModel.page = 1
        viewModel.clearHanimeSearchResult()
        if (resetScroll) {
            viewModel.gridFirstVisibleItemIndex = 0
            viewModel.gridFirstVisibleItemScrollOffset = 0
            criteriaCollapsedFraction.floatValue = 0f
            scope.launch {
                gridState.scrollToItem(0)
            }
        }
        executeSearch()
    }

    fun hasAdvancedFilters(): Boolean {
        return viewModel.genre != null ||
                viewModel.sort != null ||
                viewModel.duration != null ||
                viewModel.getSearchDate() != null ||
                viewModel.tagMap.size > 0 ||
                viewModel.brandMap.size > 0 ||
                viewModel.broad
    }

    val hasSearchResults = searchResults.isNotEmpty() ||
            ((searchState as? PagedUiState.Success)?.data?.list?.isNotEmpty() == true)
    val filter = remember(
        viewModel.genre,
        viewModel.sort,
        viewModel.duration,
        viewModel.getSearchDate(),
        viewModel.broad,
        viewModel.tagMap.size,
        viewModel.brandMap.size,
    ) {
        SearchFilter(
            genre = viewModel.genre,
            sort = viewModel.sort,
            duration = viewModel.duration,
            releaseDate = viewModel.getSearchDate(),
            tagCount = tagFlatten(viewModel.tagMap).size,
            brandCount = brandFlatten(viewModel.brandMap).size,
            broad = viewModel.broad,
        )
    }

    // 初始 query 自动搜索
    LaunchedEffect(initialQuery) {
        val query = initialQuery?.trim().orEmpty()
        if (query.isNotBlank() && !hasSearched) {
            hasSearched = true
            searchQuery = query
            viewModel.query = query
            focusMgr.clearFocus()
            kb?.hide()
            viewModel.insertSearchHistory(SearchHistoryEntity(query = query))
            doSearch()
        }
    }
    // 高级搜索参数（genre/sort 等）自动搜索
    LaunchedEffect(Unit) {
        if (!hasSearched && hasAdvancedFilters()) {
            hasSearched = true
            focusMgr.clearFocus()
            kb?.hide()
            doSearch()
        }
    }
    // refreshTriggerFlow
    LaunchedEffect(Unit) {
        viewModel.refreshTriggerFlow.collect {
            hasSearched = true
            searchQuery = viewModel.query.orEmpty()
            doSearch(resetScroll = true)
        }
    }

    LaunchedEffect(gridState) {
        snapshotFlow {
            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        }.distinctUntilChanged().collect { (index, offset) ->
            viewModel.gridFirstVisibleItemIndex = index
            viewModel.gridFirstVisibleItemScrollOffset = offset
        }
    }

    // 历史建议防抖
    @OptIn(FlowPreview::class)
    LaunchedEffect(searchQuery) {
        if (searchQuery.isNotBlank()) {
            delay(300.milliseconds)
            viewModel.loadAllSearchHistories(searchQuery).collect { histories = it }
        } else {
            viewModel.loadAllSearchHistories().collect { histories = it.take(10) }
        }
    }

    LaunchedEffect(initialQuery, hasSearchResults, isRefreshing) {
        if (!isRefreshing && initialQuery.isNullOrBlank() && !hasAdvancedFilters() && !hasSearchResults) {
            focusReq.requestFocus()
        } else {
            focusMgr.clearFocus()
            kb?.hide()
        }
    }
    LaunchedEffect(searchState) {
        if (searchState !is PagedUiState.Loading) isRefreshing = false
    }
    LaunchedEffect(filter.isNotEmpty(), hasSearchResults) {
        if (!filter.isNotEmpty() || !hasSearchResults) criteriaCollapsedFraction.floatValue = 0f
    }

    val criteriaScrollEnabled = filter.isNotEmpty() && hasSearchResults && criteriaHeightPx > 0
    val criteriaNestedScrollConnection = remember(criteriaScrollEnabled, criteriaHeightPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!criteriaScrollEnabled || available.y == 0f) return Offset.Zero

                val oldCollapsedPx = criteriaCollapsedFraction.floatValue * criteriaHeightPx
                val newCollapsedPx = (oldCollapsedPx - available.y)
                    .coerceIn(0f, criteriaHeightPx.toFloat())
                if (newCollapsedPx == oldCollapsedPx) return Offset.Zero

                criteriaCollapsedFraction.floatValue = newCollapsedPx / criteriaHeightPx
                return Offset(x = 0f, y = oldCollapsedPx - newCollapsedPx)
            }
        }
    }

    fun clearSearchCriteria(
        clearGenre: Boolean = false,
        clearSort: Boolean = false,
        clearDuration: Boolean = false,
        clearTags: Boolean = false,
        clearBrands: Boolean = false,
        clearBroad: Boolean = false,
    ) {
        if (clearGenre) viewModel.genre = null
        if (clearSort) viewModel.sort = null
        if (clearDuration) {
            viewModel.duration = null
            viewModel.year = null
            viewModel.month = null
            viewModel.approxTime = null
        }
        if (clearTags) viewModel.tagMap.clear()
        if (clearBrands) viewModel.brandMap.clear()
        if (clearBroad) viewModel.broad = false
        doSearch(resetScroll = true)
    }

    fun handleBack() {
        if (isLeavingScreen) return
        isLeavingScreen = true
        onBack()
    }

    // 返回键：有焦点时先关键盘
    BackHandler(enabled = isSearchFocused) { focusMgr.clearFocus(); kb?.hide() }

    Column(modifier = Modifier
        .fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
    ) {
        SearchAppBar(searchQuery, { searchQuery = it }, onSearch = {
            val q = searchQuery.trim()
            val shouldSearch = q.isNotBlank() || hasAdvancedFilters()
            if (shouldSearch) {
                hasSearched = true; viewModel.query = q.ifBlank { null }
                focusMgr.clearFocus(); kb?.hide()
                if (q.isNotBlank()) {
                    viewModel.insertSearchHistory(
                        SearchHistoryEntity(query = q)
                    )
                }
                doSearch(resetScroll = true)
            }
        }, ::handleBack, onOpenAdvancedSearch, { isSearchFocused = it }, focusReq)

        if (filter.isNotEmpty()) {
            CollapsibleSearchCriteria(
                collapsedFraction = criteriaCollapsedFraction,
                onHeightChanged = { criteriaHeightPx = it },
            ) { criteriaModifier ->
                ActiveSearchCriteria(
                    filter = filter,
                    viewModel = viewModel,
                    onClearAll = {
                        clearSearchCriteria(
                            clearGenre = true,
                            clearSort = true,
                            clearDuration = true,
                            clearTags = true,
                            clearBrands = true,
                            clearBroad = true,
                        )
                    },
                    onClearGenre = { clearSearchCriteria(clearGenre = true) },
                    onClearSort = { clearSearchCriteria(clearSort = true) },
                    onClearDuration = { clearSearchCriteria(clearDuration = true) },
                    onClearTagCount = { clearSearchCriteria(clearTags = true) },
                    onClearBrandCount = { clearSearchCriteria(clearBrands = true) },
                    onClearBroad = { clearSearchCriteria(clearBroad = true) },
                    modifier = criteriaModifier,
                )
            }
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                doSearch()
            },
            state = refreshState,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(criteriaNestedScrollConnection),
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = refreshState,
                    isRefreshing = isRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                )
            },
        ) {
            if (hasSearched) {
                // 已触发搜索，显示结果
                val showResults = searchResults.ifEmpty {
                    (searchState as? PagedUiState.Success)?.data?.list ?: emptyList()
                }
                Box(Modifier.fillMaxSize()) {
                    if (!isRefreshing) SearchStateIndicator(searchState, showResults.size)
                    if (showResults.isNotEmpty()) {
                        SearchResultsGrid(
                            showResults,
                            searchState,
                            showPlayedIndicator,
                            onOpenVideo,
                            { viewModel.page++; executeSearch() },
                            !searchPagination &&
                                searchState !is PagedUiState.NoMoreData &&
                                searchState !is PagedUiState.Error,
                            gridState,
                            onRetryLoadMore = { viewModel.retrySearch() },
                            pagination = if (searchPagination) {
                                SearchPagination(
                                    currentPage = currentPage,
                                    totalPages = totalPages,
                                    onPageSelected = { newPage ->
                                        viewModel.page = newPage
                                        executeSearch()
                                        scope.launch { gridState.scrollToItem(0) }
                                    },
                                )
                            } else {
                                null
                            },
                        )
                    }
                }
            } else if (searchQuery.isBlank() && histories.isNotEmpty()) {
                // 未搜索 + 搜索框为空 → 显示历史
                Column(Modifier.fillMaxSize()) {
                    Text(
                        stringResource(R.string.recent_searches),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    SearchHistoryList(
                        histories,
                        { query ->
                            searchQuery = query; hasSearched = true; viewModel.query =
                            query; focusMgr.clearFocus(); kb?.hide(); viewModel.insertSearchHistory(
                            SearchHistoryEntity(query = query)
                        ); doSearch(resetScroll = true)
                        },
                        { h ->
                            viewModel.deleteSearchHistory(h); histories =
                            histories.filter { it.id != h.id }
                        })
                }
            }
        }
    }
}


// ─────────────────────────────────────────────
// 搜索 App Bar
// ─────────────────────────────────────────────

@Composable
fun SearchAppBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit,
    onOpenAdvancedSearch: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    val kb = LocalSoftwareKeyboardController.current
    val queryState = rememberTextFieldState(initialText = query)
    val currentQuery by rememberUpdatedState(query)
    val currentOnQueryChange by rememberUpdatedState(onQueryChange)
    LaunchedEffect(query) {
        if (queryState.text.toString() != query) {
            queryState.setTextAndPlaceCursorAtEnd(query)
        }
    }
    LaunchedEffect(queryState) {
        snapshotFlow { queryState.text.toString() }.collect { text ->
            if (text != currentQuery) {
                currentOnQueryChange(text)
            }
        }
    }
    Surface(
        color =
            MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(32.dp),
        shadowElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_back),
                        contentDescription = stringResource(R.string.back),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .focusRequester(focusRequester)
                ) {
                    BasicTextField(
                        state = queryState,
                        modifier = Modifier
                            .fillMaxSize()
                            .onFocusChanged { onFocusChanged(it.isFocused) }
                            .padding(horizontal = 12.dp),
                        lineLimits = TextFieldLineLimits.SingleLine,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        onKeyboardAction = {
                            kb?.hide()
                            onSearch()
                        },
                        decorator = { inner ->
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (queryState.text.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.search_video_hint),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                inner()
                            }
                        }
                    )
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = {
                        queryState.clearText()
                        onQueryChange("")
                    }) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.clear_checkin),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                FilledIconButton(onClick = onOpenAdvancedSearch) {
                    Icon(
                        painterResource(R.drawable.ic_filter_list),
                        contentDescription = stringResource(R.string.advanced_search)
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────
// 搜索历史列表
// ─────────────────────────────────────────────

@Composable
fun SearchHistoryList(
    histories: List<SearchHistoryEntity>,
    onHistoryClick: (String) -> Unit,
    onDeleteHistory: (SearchHistoryEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = histories.isNotEmpty(),
        enter = fadeIn() + slideInVertically { -it / 2 },
        exit = fadeOut() + slideOutVertically { -it / 2 }) {
        Column(
            modifier = modifier
                .background(
                    MaterialTheme.colorScheme.background
                )
        ) {
            histories.forEach { h ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onHistoryClick(h.query) }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_search),
                        null,
                        Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        h.query,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(
                        onClick = { onDeleteHistory(h) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            stringResource(R.string.delete),
                            Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────
// 搜索结果网格
// ─────────────────────────────────────────────

data class SearchPagination(
    val currentPage: Int,
    val totalPages: Int,
    val onPageSelected: (Int) -> Unit,
)

@Composable
fun SearchResultsGrid(
    videos: List<HanimeInfo>, state: PagedUiState<*>, showPlayedIndicator: Boolean,
    onVideoClick: (String) -> Unit,
    onLoadMore: () -> Unit,
    canLoadMore: Boolean, gridState: LazyGridState, modifier: Modifier = Modifier,
    onRetryLoadMore: (() -> Unit)? = null,
    pagination: SearchPagination? = null,
) {
    var isLoadingMore by remember { mutableStateOf(false) }
    LaunchedEffect(gridState, videos.size) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }.map { it ?: 0 }
            .distinctUntilChanged().collect { last ->
                if (!isLoadingMore && last >= videos.size - 6 && canLoadMore) {
                    isLoadingMore = true
                    onLoadMore()
                }
            }
    }
    LaunchedEffect(state) { if (state !is PagedUiState.Loading) isLoadingMore = false }
    Box(modifier = modifier.fillMaxSize()) {
        val normalCardWidth = VideoNormalCardMinWidth
        val simplifiedCardWidth = VideoSimplifiedCardMinWidth
        val useNormalGrid = videos.firstOrNull()?.itemType == NORMAL
        val density = LocalDensity.current
        val screenWidthDp =
            with(density) { LocalWindowInfo.current.containerSize.width.toDp().value.toInt() }
        val columns = if (SettingsRepository.tabletMode) {
            GridCells.Fixed(SettingsRepository.searchGridColumnsConfig.columnsForWidthDp(screenWidthDp))
        } else {
            GridCells.Adaptive(
                minSize = if (useNormalGrid) normalCardWidth else simplifiedCardWidth,
            )
        }

        LazyVerticalGrid(
            columns = columns,
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(SpacingNormal),
            horizontalArrangement = Arrangement.spacedBy(SpacingNormal),
            verticalArrangement = Arrangement.spacedBy(SpacingNormal)
        ) {
            items(videos, key = { it.videoCode }) {
                VideoCardItem(
                    modifier = Modifier,
                    videoItem = it,
                    isHorizontalCard = it.itemType == NORMAL,
                    isWatched = showPlayedIndicator && it.watched == true,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    onClickVideosItem = onVideoClick,
                    onLongClickVideosItem = { _, _ -> }
                )
            }
            if (pagination != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    PaginationPager(
                        currentPage = pagination.currentPage,
                        totalPages = pagination.totalPages,
                        onPageSelected = pagination.onPageSelected,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            } else if (state is PagedUiState.Loading ||
                state is PagedUiState.Error ||
                state is PagedUiState.NoMoreData
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LoadMoreFooter(
                        state = state,
                        isLoadingMore = isLoadingMore,
                        onRetry = onRetryLoadMore,
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────
// 搜索状态 / 筛选标签
// ─────────────────────────────────────────────

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SearchStateIndicator(
    state: PagedUiState<*>,
    resultCount: Int,
    modifier: Modifier = Modifier
) {
    val loadingHint = rememberRandomLoadingHint()
    when (state) {
        is PagedUiState.Loading -> if (resultCount == 0) Box(
            modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(horizontal = 32.dp)
            ) {
                LoadingIndicator()
                Text(
                    text = loadingHint,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }
        }

        is PagedUiState.NoMoreData -> if (resultCount == 0) EmptyContent(
            hint = stringResource(R.string.search_no_results),
            picRes = R.drawable.h_chan_speechless
        )

        is PagedUiState.Empty -> if (resultCount == 0) EmptyContent(
            hint = stringResource(R.string.search_no_results),
            picRes = R.drawable.h_chan_speechless
        )

        is PagedUiState.Error -> if (resultCount == 0) EmptyContent(
            hint = stringResource(
                R.string.search_load_failed_with_reason,
                state.throwable.toUiMessage()
            ),
            picRes = R.drawable.h_chan_sad
        )

        is PagedUiState.Success -> if (resultCount == 0) EmptyContent(
            hint = stringResource(R.string.search_no_results),
            picRes = R.drawable.h_chan_speechless
        )
    }
}

data class SearchFilter(
    val genre: String? = null,
    val sort: String? = null,
    val duration: String? = null,
    val releaseDate: String? = null,
    val tagCount: Int = 0,
    val brandCount: Int = 0,
    val broad: Boolean = false,
) {
    fun isNotEmpty() =
        genre != null ||
                sort != null ||
                duration != null ||
                releaseDate != null ||
                tagCount > 0 ||
                brandCount > 0 ||
                broad
}

@Composable
private fun CollapsibleSearchCriteria(
    collapsedFraction: State<Float>,
    onHeightChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    Layout(
        content = {
            content(Modifier.onSizeChanged { onHeightChanged(it.height) })
        },
        modifier = modifier.clipToBounds(),
    ) { measurables, constraints ->
        val placeable = measurables.single().measure(
            constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        )
        val collapsedHeight = (placeable.height * collapsedFraction.value)
            .toInt()
            .coerceIn(0, placeable.height)
        val visibleHeight = placeable.height - collapsedHeight

        layout(
            width = constraints.constrainWidth(placeable.width),
            height = constraints.constrainHeight(visibleHeight),
        ) {
            placeable.placeRelative(x = 0, y = -collapsedHeight)
        }
    }
}

@Composable
private fun ActiveSearchCriteria(
    filter: SearchFilter,
    viewModel: SearchViewModel,
    onClearAll: () -> Unit,
    onClearGenre: () -> Unit,
    onClearSort: () -> Unit,
    onClearDuration: () -> Unit,
    onClearTagCount: () -> Unit,
    onClearBrandCount: () -> Unit,
    onClearBroad: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!filter.isNotEmpty()) return

    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        filter.genre?.let {
            val label = viewModel.genres.find { option -> option.searchKey == it }?.name ?: it
            AssistChip(
                onClick = onClearGenre,
                label = { Text("${stringResource(R.string.type)}: $label") },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            )
        }
        if (filter.tagCount > 0) {
            AssistChip(
                onClick = onClearTagCount,
                label = { Text("${stringResource(R.string.tag)} (${filter.tagCount})") },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            )
        }
        filter.sort?.let {
            val label = viewModel.sortOptions.find { option -> option.searchKey == it }?.name ?: it
            AssistChip(
                onClick = onClearSort,
                label = { Text("${stringResource(R.string.sort_option)}: $label") },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            )
        }
        filter.releaseDate?.let {
            AssistChip(
                onClick = onClearDuration,
                label = { Text("${stringResource(R.string.release_date)}: $it") },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            )
        }
        filter.duration?.let {
            val label = viewModel.durations.find { option -> option.searchKey == it }?.name ?: it
            AssistChip(
                onClick = onClearDuration,
                label = { Text("${stringResource(R.string.duration)}: $label") },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            )
        }
        if (filter.brandCount > 0) {
            AssistChip(
                onClick = onClearBrandCount,
                label = { Text("${stringResource(R.string.brand)} (${filter.brandCount})") },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            )
        }
        if (filter.broad) {
            AssistChip(
                onClick = onClearBroad,
                label = { Text(stringResource(R.string.pair_widely)) },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            )
        }
        AssistChip(
            onClick = onClearAll,
            label = { Text(stringResource(R.string.reset)) },
            colors = AssistChipDefaults.assistChipColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        )
    }
}

// ─────────────────────────────────────────────
// 辅助
// ─────────────────────────────────────────────

private fun tagFlatten(map: SparseArray<Set<SearchOption>>): Set<String> {
    val r = mutableSetOf<String>(); for (i in 0 until map.size) {
        map.valueAt(i).mapNotNullTo(r) { it.searchKey }
    }; return r
}

private fun brandFlatten(map: SparseArray<Set<SearchOption>>): Set<String> {
    val r = mutableSetOf<String>(); for (i in 0 until map.size) {
        map.valueAt(i).mapNotNullTo(r) { it.searchKey }
    }; return r
}

// ─────────────────────────────────────────────
// Preview
// ─────────────────────────────────────────────

@Preview(showBackground = true, name = "搜索页顶栏")
@Composable
private fun SearchAppBarPreview() {
    MaterialTheme { SearchAppBar("", {}, {}, {}, {}, {}, remember { FocusRequester() }) }
}

@Preview(showBackground = true, name = "搜索结果网格")
@Composable
private fun SearchResultsGridPreview() {
    MaterialTheme {
        SearchResultsGrid(
            fakeHomePageVideos,
            PagedUiState.Success(fakeHomePageVideos),
            true,
            {},
            {},
            true,
            rememberLazyGridState()
        )
    }
}
