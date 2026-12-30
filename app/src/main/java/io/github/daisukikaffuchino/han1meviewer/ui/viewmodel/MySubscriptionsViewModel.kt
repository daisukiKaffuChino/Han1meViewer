package io.github.daisukikaffuchino.han1meviewer.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.daisukikaffuchino.han1meviewer.logic.model.MySubscriptions
import io.github.daisukikaffuchino.han1meviewer.logic.model.SubscriptionVideosItem
import io.github.daisukikaffuchino.han1meviewer.logic.repository.SubscriptionRepository
import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.utils.LogUtil
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

class MySubscriptionsViewModel : ViewModel() {

    private val _refreshCompleted = MutableSharedFlow<Unit>()
    val refreshCompleted: SharedFlow<Unit> = _refreshCompleted

    private val loader = PagedListLoader<MySubscriptions, SubscriptionVideosItem>(
        scope = viewModelScope,
        key = SubscriptionVideosItem::videoCode,
        extractItems = MySubscriptions::subscriptionsVideos,
        extractTotalPages = MySubscriptions::maxPage,
        mergePayload = { previous, incoming, mergedItems, replace ->
            val artists = if (replace || previous == null) {
                incoming.subscriptions
            } else {
                previous.subscriptions
            }
            MySubscriptions(
                subscriptions = artists,
                subscriptionsVideos = mergedItems,
                maxPage = incoming.maxPage,
            )
        },
        emptyIncomingAsNoMore = false,
        onPageLoaded = { page, _, _ ->
            LogUtil.i("getMySubscriptions", "loadedPage:$page")
        },
        onRequestFinished = {
            _refreshCompleted.emit(Unit)
        },
    )

    val subscriptionsState: StateFlow<UiState<MySubscriptions>> =
        loader.uiState.mapState(PagedUiState<MySubscriptions>::toUiState)

    val loadedPage: StateFlow<Int> = loader.loadedPage.mapState { it.coerceAtLeast(1) }
    val isLoadingMore: StateFlow<Boolean> = loader.isLoadingMore
    val hasMore: StateFlow<Boolean> = loader.hasMore

    fun reset() {
        loader.clear()
    }

    fun loadMySubscriptions(forceReload: Boolean = false) {
        if (forceReload) {
            loader.refresh(clearBeforeLoad = true) {
                SubscriptionRepository.getMySubscriptions(page = 1).asPagedUiState()
            }
            return
        }
        if (loader.isLoading) return
        if (loader.loadedPage.value == 0) {
            loader.refresh(clearBeforeLoad = false) {
                SubscriptionRepository.getMySubscriptions(page = 1).asPagedUiState()
            }
        } else {
            loader.loadNext(emitLoading = false) { nextPage ->
                SubscriptionRepository.getMySubscriptions(page = nextPage).asPagedUiState()
            }
        }
    }

    fun canLoadMore(): Boolean = loader.state.value.hasMore && !loader.isLoading

    fun retry() {
        if (loader.isLoading) return
        if (!loader.retry()) {
            loadMySubscriptions()
        }
    }

    fun goToPage(page: Int) {
        if (loader.isLoading) return
        loader.goToPage(page, clearBeforeLoad = true) { targetPage ->
            SubscriptionRepository.getMySubscriptions(page = targetPage).asPagedUiState()
        }
    }
}
