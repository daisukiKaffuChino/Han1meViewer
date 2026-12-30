package io.github.daisukikaffuchino.han1meviewer.ui.navigation.main

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.WatchHistoryTabScreen
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.OnlineWatchHistoryViewModel
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.WatchHistoryViewModel

@Composable
fun WatchHistoryRouteScreen(
    onBack: () -> Unit,
    onNavigateToVideo: (String) -> Unit,
) {
    val localViewModel: WatchHistoryViewModel = viewModel()
    val onlineViewModel: OnlineWatchHistoryViewModel = viewModel()
    WatchHistoryTabScreen(
        localHistoriesFlow = localViewModel.watchHistoriesFlow,
        onlineItems = onlineViewModel.items,
        onlineState = onlineViewModel.state,
        onlineSort = onlineViewModel.selectedSort,
        onlineLoadedPageCount = onlineViewModel.loadedPageCount,
        onlineTotalPages = onlineViewModel.totalPages,
        onlineIsLoadingMore = onlineViewModel.isLoadingMore,
        onlineRefreshing = onlineViewModel::isRefreshing,
        onlineDeleteStateFlow = onlineViewModel.deleteFlow,
        onBack = onBack,
        onOpenLocalVideo = { onNavigateToVideo(it.videoCode) },
        onDeleteLocalHistory = localViewModel::deleteWatchHistory,
        onDeleteAllLocalHistories = localViewModel::deleteAllWatchHistories,
        onOpenOnlineVideo = { onNavigateToVideo(it.videoCode) },
        onDeleteOnlineVideo = onlineViewModel::deleteItem,
        onRefreshOnline = onlineViewModel::refresh,
        onLoadMoreOnline = onlineViewModel::loadNextPage,
        onRetryOnline = onlineViewModel::retry,
        onGoToPageOnline = onlineViewModel::goToPage,
    )
}
