package io.github.daisukikaffuchino.han1meviewer.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.exception.NotLoggedInException
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeInfo
import io.github.daisukikaffuchino.han1meviewer.logic.model.MyListItems
import io.github.daisukikaffuchino.han1meviewer.logic.model.OnlineWatchHistorySort
import io.github.daisukikaffuchino.han1meviewer.logic.repository.MyListRepository
import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.AppViewModel.csrfToken
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class OnlineWatchHistoryViewModel : ViewModel() {

    private var isManualRefreshing = false

    private val loader = PagedListLoader<MyListItems<HanimeInfo>, HanimeInfo>(
        scope = viewModelScope,
        key = HanimeInfo::videoCode,
        extractItems = MyListItems<HanimeInfo>::hanimeInfo,
        extractTotalPages = MyListItems<HanimeInfo>::maxPage,
        emptyIncomingAsNoMore = true,
        onRequestFinished = { isManualRefreshing = false },
    )

    val state: StateFlow<PagedUiState<MyListItems<HanimeInfo>>> = loader.uiState
    val items: StateFlow<List<HanimeInfo>> = loader.items
    val loadedPageCount: StateFlow<Int> = loader.loadedPage
    val totalPages: StateFlow<Int> = loader.totalPages
    val isLoadingMore: StateFlow<Boolean> = loader.isLoadingMore

    private val _selectedSort = MutableStateFlow(OnlineWatchHistorySort.Latest)
    val selectedSort = _selectedSort.asStateFlow()

    private val _deleteFlow = MutableSharedFlow<UiState<Boolean>>()
    val deleteFlow = _deleteFlow.asSharedFlow()

    init {
        viewModelScope.launch {
            SettingsRepository.loginStateFlow.drop(1).collect { isLoggedIn ->
                if (!isLoggedIn) {
                    clearLoggedOutState()
                }
            }
        }
    }

    fun refresh(sort: OnlineWatchHistorySort = _selectedSort.value) {
        val sortChanged = _selectedSort.value != sort
        _selectedSort.value = sort
        val userId = requireLoggedInUserId() ?: return
        isManualRefreshing = true
        loader.refresh(clearBeforeLoad = sortChanged) {
            MyListRepository.getOnlineWatchHistories(userId, _selectedSort.value, page = 1)
        }
    }

    fun loadNextPage() {
        val currentState = state.value
        if (currentState is PagedUiState.Loading ||
            currentState is PagedUiState.NoMoreData ||
            loader.isLoading
        ) {
            return
        }
        val userId = requireLoggedInUserId() ?: return
        loader.loadNext(emitLoading = true) { nextPage ->
            MyListRepository.getOnlineWatchHistories(userId, _selectedSort.value, nextPage)
        }
    }

    fun retry() {
        if (loader.isLoading) return
        if (requireLoggedInUserId() == null) return
        if (!loader.retry()) {
            loadNextPage()
        }
    }

    fun goToPage(page: Int) {
        if (loader.isLoading) return
        val userId = requireLoggedInUserId() ?: return
        isManualRefreshing = true
        loader.goToPage(page, clearBeforeLoad = true) { targetPage ->
            MyListRepository.getOnlineWatchHistories(userId, _selectedSort.value, targetPage)
        }
    }

    fun isRefreshing(): Boolean = isManualRefreshing

    private fun requireLoggedInUserId(): String? {
        val userId = SettingsRepository.savedUserId
        if (!SettingsRepository.isAlreadyLogin || userId.isBlank()) {
            clearLoggedOutState()
            return null
        }
        return userId
    }

    private fun clearLoggedOutState() {
        isManualRefreshing = false
        loader.setError(NotLoggedInException(), clearItems = true)
    }

    fun deleteItem(item: HanimeInfo) {
        if (requireLoggedInUserId() == null) return
        val position = items.value.indexOfFirst { it.videoCode == item.videoCode }
        if (position < 0) return
        viewModelScope.launch {
            MyListRepository.deleteOnlineWatchHistory(
                videoCode = item.videoCode,
                position = position,
                csrfToken = csrfToken,
            ).collect { deleteState ->
                when (deleteState) {
                    is UiState.Success -> {
                        loader.updateItems { list ->
                            list.filterNot { it.videoCode == item.videoCode }
                        }
                        _deleteFlow.emit(UiState.Success(true))
                    }

                    is UiState.Error -> _deleteFlow.emit(UiState.Error(deleteState.throwable))
                    UiState.Loading -> _deleteFlow.emit(UiState.Loading)
                    UiState.Empty -> _deleteFlow.emit(UiState.Empty)
                }
            }
        }
    }
}
