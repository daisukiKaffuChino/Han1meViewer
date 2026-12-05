package io.github.daisukikaffuchino.han1meviewer.ui.viewmodel

import io.github.daisukikaffuchino.utils.LogUtil
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.daisukikaffuchino.han1meviewer.logic.repository.SubscriptionRepository
import io.github.daisukikaffuchino.han1meviewer.logic.model.MySubscriptions
import io.github.daisukikaffuchino.han1meviewer.logic.model.SubscriptionItem
import io.github.daisukikaffuchino.han1meviewer.logic.model.SubscriptionVideosItem
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

class MySubscriptionsViewModel : ViewModel() {

    private val _subscriptionsState = MutableStateFlow<UiState<MySubscriptions>>(UiState.Loading)
    val subscriptionsState: StateFlow<UiState<MySubscriptions>> = _subscriptionsState.asStateFlow()

    private var currentPage = 1
    private var hasMore = true
    private var isLoadingMore = false
    private val cachedVideos = mutableListOf<SubscriptionVideosItem>()
    private val cachedArtists = mutableListOf<SubscriptionItem>()

    private val _loadedPage = MutableStateFlow(1)
    val loadedPage = _loadedPage.asStateFlow()

    private val _refreshCompleted = MutableSharedFlow<Unit>()
    val refreshCompleted: SharedFlow<Unit> = _refreshCompleted

    private var hasLoaded = false
    fun reset() {
        hasLoaded = false
        _subscriptionsState.value = UiState.Loading
    }

    fun loadMySubscriptions(forceReload: Boolean = false) {
        if (isLoadingMore) return
        if (forceReload) {
            currentPage = 1
            _loadedPage.value = 1
            hasMore = true
            cachedVideos.clear()
            cachedArtists.clear()
        }
        isLoadingMore = true

        viewModelScope.launch {
            SubscriptionRepository.getMySubscriptions(page = currentPage)
                .onStart {
                    if (currentPage == 1) {
                        _subscriptionsState.value = UiState.Loading
                    }
                }
                .catch { e ->
                    _subscriptionsState.value = UiState.Error(e)
                    _refreshCompleted.emit(Unit)
                    isLoadingMore = false
                }
                .collect { state ->
                    if (state is UiState.Success) {
                        _refreshCompleted.emit(Unit)
                        val info = state.data
                        if (currentPage == 1) {
                            cachedArtists.clear()
                            cachedArtists.addAll(info.subscriptions)
                        }
                        if (info.subscriptionsVideos.isNotEmpty()) {
                            _loadedPage.value = currentPage
                            val seenVideoCodes = cachedVideos.mapTo(HashSet()) { it.videoCode }
                            val newVideos = info.subscriptionsVideos.filter { incoming ->
                                seenVideoCodes.add(incoming.videoCode)
                            }
                            cachedVideos.addAll(newVideos)
                            currentPage++
                            LogUtil.i("getMySubscriptions","currentPage:$currentPage")
                        } else {
                            hasMore = false
                        }
                        _subscriptionsState.value = UiState.Success(
                            MySubscriptions(
                                subscriptions = cachedArtists.toList(),
                                subscriptionsVideos = cachedVideos.toList(),
                                maxPage = info.maxPage
                                )
                        )
                    } else if (state is UiState.Error){
                        _subscriptionsState.value = UiState.Error(state.throwable)
                    }
                    isLoadingMore = false
                }
        }
    }

    fun canLoadMore() = hasMore && !isLoadingMore

    fun goToPage(page: Int) {
        if (isLoadingMore) return
        currentPage = page
        hasMore = true
        cachedVideos.clear()
        cachedArtists.clear()
        isLoadingMore = false
        _subscriptionsState.value = UiState.Loading
        loadMySubscriptions(forceReload = false)
    }
}
