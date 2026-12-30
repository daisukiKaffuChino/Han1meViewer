package io.github.daisukikaffuchino.han1meviewer.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserCommentHistoryFilter
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserCommentHistoryItem
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserCommentHistoryPage
import io.github.daisukikaffuchino.han1meviewer.logic.repository.CommentRepository
import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.utils.SonnerToast
import io.github.daisukikaffuchino.utils.applicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf

class UserCommentHistoryViewModel : ViewModel() {

    private val _filter = MutableStateFlow(UserCommentHistoryFilter.ALL)
    val filter: StateFlow<UserCommentHistoryFilter> = _filter.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _hasMoreOnServer = MutableStateFlow(false)
    val hasMoreOnServer: StateFlow<Boolean> = _hasMoreOnServer.asStateFlow()

    private var currentFilter = UserCommentHistoryFilter.ALL
    private var pendingUserRefreshToast = false
    private var hasRequestedInitialLoad = false

    private val loader = PagedListLoader<UserCommentHistoryPage, UserCommentHistoryItem>(
        scope = viewModelScope,
        key = UserCommentHistoryItem::stableKey,
        extractItems = UserCommentHistoryPage::items,
        extractTotalPages = UserCommentHistoryPage::totalPages,
        emptyIncomingAsNoMore = true,
        onPageLoaded = { _, payload, _ ->
            _hasMoreOnServer.value = payload.hasMore
        },
        onRequestFinished = { success ->
            _isRefreshing.value = false
            if (pendingUserRefreshToast) {
                pendingUserRefreshToast = false
                if (!success) {
                    SonnerToast.error(R.string.refresh_failed)
                }
            }
        },
    )

    val pagedState: StateFlow<PagedListState<UserCommentHistoryPage, UserCommentHistoryItem>> =
        loader.state

    fun loadIfNeeded() {
        if (hasRequestedInitialLoad) return
        hasRequestedInitialLoad = true
        refresh(isUserRefresh = false)
    }

    fun setFilter(filter: UserCommentHistoryFilter) {
        if (filter == currentFilter) return
        hasRequestedInitialLoad = true
        currentFilter = filter
        _filter.value = filter
        _hasMoreOnServer.value = false
        pendingUserRefreshToast = false
        _isRefreshing.value = false
        loader.refresh(clearBeforeLoad = true, emitLoadingOnReplace = true) {
            fetchPage(filter, 1)
        }
    }

    fun refresh(isUserRefresh: Boolean = true) {
        hasRequestedInitialLoad = true
        val targetFilter = currentFilter
        val hasItems = loader.items.value.isNotEmpty()
        pendingUserRefreshToast = isUserRefresh && hasItems
        _isRefreshing.value = isUserRefresh && hasItems
        loader.refresh(
            clearBeforeLoad = !hasItems,
            emitLoadingOnReplace = !hasItems,
        ) {
            fetchPage(targetFilter, 1)
        }
    }

    fun loadMore() {
        if (!_hasMoreOnServer.value) return
        val targetFilter = currentFilter
        loader.loadNext(emitLoading = false) { nextPage ->
            fetchPage(targetFilter, nextPage)
        }
    }

    fun retry() {
        if (!loader.retry()) {
            refresh(isUserRefresh = false)
        }
    }

    private fun fetchPage(
        filter: UserCommentHistoryFilter,
        page: Int,
    ) = if (!SettingsRepository.isAlreadyLogin) {
        flowOf(
            PagedUiState.Error(
                IllegalStateException(applicationContext.getString(R.string.not_logged_in_currently))
            )
        )
    } else {
        val userId = SettingsRepository.savedUserId
        if (userId.isBlank()) {
            flowOf(
                PagedUiState.Error(
                    IllegalStateException(applicationContext.getString(R.string.user_id_missing))
                )
            )
        } else {
            CommentRepository.getUserCommentHistory(userId, filter, page).asPagedUiState()
        }
    }
}
