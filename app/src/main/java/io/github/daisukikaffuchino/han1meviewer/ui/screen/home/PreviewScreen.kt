package io.github.daisukikaffuchino.han1meviewer.ui.screen.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.daisukikaffuchino.han1meviewer.PREVIEW_COMMENT_PREFIX
import io.github.daisukikaffuchino.han1meviewer.HANIME_BASE_URL
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimePreview
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.han1meviewer.ui.preview.ComponentPreview
import io.github.daisukikaffuchino.han1meviewer.ui.preview.fakeHomePageVideos
import io.github.daisukikaffuchino.han1meviewer.ui.preview.fakeNewHanimeInfo
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.CommentViewModel
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.PreviewCommentPrefetcher
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.PreviewViewModel
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.PreviewContent
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.PreviewEvent
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.PreviewImageViewerDialog
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.PreviewImageViewerState
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.PreviewMonthHeaderState
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.PreviewRouteUiState
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.PreviewUiState
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.currentDateCode as currentMonthCode
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.shiftMonthCode
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.toNormalDateLabel
import kotlinx.coroutines.launch

/**
 * 预览页面 Screen 层。
 *
 * 持有 [PreviewViewModel] 和 [CommentViewModel]，负责状态收集、图片预加载、
 * 评论预取器生命周期、月份翻页编排和图片查看器 UI 管理。
 * 渲染委托给 [io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.PreviewContent]。
 *
 * @param onBack 返回回调
 * @param onNavigateToGetchuPreview 打开 Getchu 新番预告页回调
 * @param onNavigateToPreviewComment 打开预览评论页回调
 * @param onNavigateToVideo 打开视频详情回调
 * @param previewViewModel 预览 ViewModel
 * @param commentViewModel 评论 ViewModel（需 Activity scope）
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PreviewScreen(
    onBack: () -> Unit,
    onNavigateToGetchuPreview: () -> Unit,
    onNavigateToPreviewComment: (String, String) -> Unit,
    onNavigateToVideo: (String) -> Unit,
    previewViewModel: PreviewViewModel,
    commentViewModel: CommentViewModel,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val imageLoader = remember(context) { SingletonImageLoader.get(context) }
    val previewState = previewViewModel.previewFlow.collectAsStateWithLifecycle().value
    val commentCount = PreviewCommentPrefetcher.here(commentViewModel)
        .commentFlow
        .collectAsStateWithLifecycle()
        .value
        .size

    fun preloadImages(preview: HanimePreview?) {
        if (preview == null) return
        buildList {
            preview.headerPicUrl?.let(::add)
            addAll(preview.latestHanime.map { it.coverUrl })
            addAll(preview.previewInfo.mapNotNull { it.coverUrl })
        }.distinct().forEach { url ->
            imageLoader.enqueue(
                ImageRequest.Builder(context)
                    .data(url)
                    .crossfade(true)
                    .build()
            )
        }
    }

    LaunchedEffect(previewState) {
        when (previewState) {
            is UiState.Success -> preloadImages(previewState.data)
            else -> Unit
        }
    }

    DisposableEffect(Unit) {
        PreviewCommentPrefetcher.here(commentViewModel)
            .tag(PreviewCommentPrefetcher.Scope.PREVIEW_ACTIVITY)
        onDispose {
            PreviewCommentPrefetcher.bye(PreviewCommentPrefetcher.Scope.PREVIEW_ACTIVITY)
        }
    }

    var routeState by rememberSaveable(stateSaver = PreviewRouteUiState.Saver) {
        mutableStateOf(PreviewRouteUiState())
    }
    var imageViewerState by remember { mutableStateOf<PreviewImageViewerState?>(null) }
    var monthAnimationDirection by remember { mutableIntStateOf(1) }
    // 月份切換暫時隱藏，數據直接使用搜索結果首頁；評論區仍使用當前自然月。
    val currentMonth = remember { currentMonthCode() }
    val currentDateCode = currentMonth
    val selectedIndex = routeState.selectedIndex

    val currentDateLabel = remember(currentDateCode) { toNormalDateLabel(currentDateCode) }
    val prevDateCode = remember(currentDateCode) { shiftMonthCode(currentDateCode, -1) }
    val nextDateCode = remember(currentDateCode) { shiftMonthCode(currentDateCode, 1) }
    val prevDateLabel = remember(prevDateCode) { toNormalDateLabel(prevDateCode) }
    val nextDateLabel = remember(nextDateCode) { toNormalDateLabel(nextDateCode) }

    val displayState = remember(currentDateCode, previewState) {
        val cached = previewViewModel.getCachedPreview(currentDateCode)
        if (previewState is UiState.Loading && cached is UiState.Success) {
            cached
        } else {
            previewState
        }
    }

    val success = displayState as? UiState.Success
    val previewInfoList = success?.data?.previewInfo.orEmpty()
    val previewPagerState = rememberPagerState(
        initialPage = selectedIndex,
        pageCount = { previewInfoList.size.coerceAtLeast(1) })
    val scope = rememberCoroutineScope()

    val canPrev = when (displayState) {
        is UiState.Loading -> false
        is UiState.Success -> displayState.data.hasPrevious
        is UiState.Error -> true
        is UiState.Empty -> false
    }
    // 某個月加載失敗或結果為空時，仍然要允許回到後面的月份。
    val canNext = when (displayState) {
        is UiState.Loading -> false
        is UiState.Success ->
            displayState.data.hasNext || currentDateCode < currentMonth

        is UiState.Error, is UiState.Empty -> currentDateCode < currentMonth
    }
    val monthHeaderState = remember(
        currentDateCode,
        success?.data?.headerPicUrl,
        prevDateLabel,
        nextDateLabel,
        canPrev,
        canNext,
    ) {
        PreviewMonthHeaderState(
            dateCode = currentDateCode,
            headerImageUrl = success?.data?.headerPicUrl,
            prevLabel = prevDateLabel,
            nextLabel = nextDateLabel,
            canPrev = canPrev,
            canNext = canNext,
        )
    }

    val uiState = PreviewUiState(
        routeState = routeState,
        currentDateLabel = currentDateLabel,
        prevDateLabel = prevDateLabel,
        nextDateLabel = nextDateLabel,
        monthAnimationDirection = monthAnimationDirection,
        displayState = displayState,
        commentCount = commentCount,
        canPrev = canPrev,
        canNext = canNext,
        monthHeaderState = monthHeaderState,
        imageViewerState = imageViewerState,
    )

    val handleEvent: (PreviewEvent) -> Unit = { event ->
        when (event) {
            PreviewEvent.OnBack -> onBack()
            is PreviewEvent.OnPrevMonth -> {
                monthAnimationDirection = -1
                routeState = routeState.copy(
                    currentDateCode = shiftMonthCode(event.fromDateCode, -1),
                )
            }
            is PreviewEvent.OnNextMonth -> {
                monthAnimationDirection = 1
                routeState = routeState.copy(
                    currentDateCode = shiftMonthCode(event.fromDateCode, 1),
                )
            }
            is PreviewEvent.OnSelectTourItem -> {
                if (event.index != previewPagerState.currentPage) {
                    scope.launch {
                        previewPagerState.animateScrollToPage(event.index)
                    }
                }
            }
            is PreviewEvent.OnOpenImage -> {
                imageViewerState = PreviewImageViewerState(
                    imageUrls = event.imageUrls,
                    initialPage = event.index,
                )
            }
            PreviewEvent.OnDismissImageViewer -> { imageViewerState = null }
            is PreviewEvent.OnOpenVideo -> event.videoCode?.let(onNavigateToVideo)
            PreviewEvent.OnOpenGetchuPreview -> onNavigateToGetchuPreview()
            PreviewEvent.OnOpenWebPreview -> uriHandler.openUri(
                "https://www.getchu.com/"
            )
            is PreviewEvent.OnOpenComment -> onNavigateToPreviewComment(event.label, event.dateCode)
            PreviewEvent.OnRetryLoad -> {
                previewViewModel.getHanimePreview(currentDateCode)
                PreviewCommentPrefetcher.here(commentViewModel)
                    .fetch(PREVIEW_COMMENT_PREFIX, currentDateCode)
            }
        }
    }

    LaunchedEffect(currentDateCode) {
        previewViewModel.getHanimePreview(currentDateCode)
        PreviewCommentPrefetcher.here(commentViewModel).fetch(PREVIEW_COMMENT_PREFIX, currentDateCode)
    }

    // 數據刷新後項目數量可能變少，避免記住的卡片索引越界。
    LaunchedEffect(previewInfoList.size) {
        if (previewInfoList.isNotEmpty() &&
            routeState.selectedIndex !in previewInfoList.indices
        ) {
            routeState = routeState.copy(selectedIndex = 0)
        }
    }

    LaunchedEffect(uiState.routeState.selectedIndex, previewInfoList.size) {
        if (previewInfoList.isEmpty()) return@LaunchedEffect
        val targetPage = uiState.routeState.selectedIndex.coerceIn(previewInfoList.indices)
        if (previewPagerState.currentPage != targetPage) {
            if (!previewPagerState.isScrollInProgress) {
                previewPagerState.scrollToPage(targetPage)
            }
        }
    }

    LaunchedEffect(previewPagerState.currentPage, previewInfoList.size) {
        if (previewInfoList.isEmpty()) return@LaunchedEffect
        val pagerPage = previewPagerState.currentPage.coerceIn(previewInfoList.indices)
        if (pagerPage != uiState.routeState.selectedIndex) {
            routeState = routeState.copy(selectedIndex = pagerPage)
        }
    }

    // 搜索結果只有封面與標題，卡片顯示時再異步補全詳情。
    LaunchedEffect(currentDateCode, previewPagerState.currentPage, previewInfoList.size) {
        previewInfoList.getOrNull(previewPagerState.currentPage)?.videoCode?.let { videoCode ->
            previewViewModel.enrichPreview(currentDateCode, videoCode)
        }
    }

    uiState.imageViewerState?.let { viewerState ->
        PreviewImageViewerDialog(
            imageUrls = viewerState.imageUrls,
            initialPage = viewerState.initialPage,
            onDismiss = { handleEvent(PreviewEvent.OnDismissImageViewer) },
        )
    }

    PreviewContent(
        uiState = uiState,
        onEvent = handleEvent,
        previewPagerState = previewPagerState,
        previewInfoList = previewInfoList,
    )
}

@Preview(showBackground = true, widthDp = 420, heightDp = 900)
@Composable
private fun PreviewScreenPreview() {
    val preview = HanimePreview(
        headerPicUrl = fakeHomePageVideos.first().coverUrl,
        hasPrevious = true,
        hasNext = true,
        latestHanime = fakeHomePageVideos.take(5),
        previewInfo = fakeNewHanimeInfo
    )
    ComponentPreview {
        PreviewContent(
            uiState = PreviewUiState(
                currentDateLabel = "2024/1",
                prevDateLabel = "2023/12",
                nextDateLabel = "2024/2",
                displayState = UiState.Success(preview),
                commentCount = 12,
                monthHeaderState = PreviewMonthHeaderState(
                    dateCode = "202401",
                    headerImageUrl = preview.headerPicUrl,
                    prevLabel = "2023/12",
                    nextLabel = "2024/2",
                    canPrev = true,
                    canNext = true,
                ),
                routeState = PreviewRouteUiState("202401", 0),
            ),
            onEvent = {},
            previewPagerState = rememberPagerState { 1 },
            previewInfoList = preview.previewInfo,
        )
    }
}
