package io.github.daisukikaffuchino.han1meviewer.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.NotificationCenter
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotification
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationFilter
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationPage
import io.github.daisukikaffuchino.han1meviewer.logic.repository.NotificationRepository
import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.utils.SonnerToast
import io.github.daisukikaffuchino.utils.applicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

class NotificationViewModel : ViewModel() {

    private val _filter = MutableStateFlow(HanimeNotificationFilter.ALL)
    val filter: StateFlow<HanimeNotificationFilter> = _filter.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _isMarkingAllRead = MutableStateFlow(false)
    val isMarkingAllRead: StateFlow<Boolean> = _isMarkingAllRead.asStateFlow()

    private val _hasMoreOnServer = MutableStateFlow(false)
    val hasMoreOnServer: StateFlow<Boolean> = _hasMoreOnServer.asStateFlow()

    val unreadCount: StateFlow<Int> = NotificationCenter.unreadCount

    private var currentFilter = HanimeNotificationFilter.ALL
    private var pendingUserRefreshToast = false

    private val loader = PagedListLoader<HanimeNotificationPage, HanimeNotification>(
        scope = viewModelScope,
        key = HanimeNotification::stableKey,
        extractItems = HanimeNotificationPage::items,
        extractTotalPages = HanimeNotificationPage::totalPages,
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

    val pagedState: StateFlow<PagedListState<HanimeNotificationPage, HanimeNotification>> =
        loader.state

    init {
        NotificationCenter.refreshUnreadCount()
        refresh(isUserRefresh = false)
    }

    fun setFilter(filter: HanimeNotificationFilter) {
        if (filter == currentFilter) return
        currentFilter = filter
        _filter.value = filter
        _hasMoreOnServer.value = false
        pendingUserRefreshToast = false
        _isRefreshing.value = false
        loader.refresh(clearBeforeLoad = true, emitLoadingOnReplace = true) {
            fetchPage(filter, 1)
        }
        NotificationCenter.refreshUnreadCount()
    }

    fun refresh(isUserRefresh: Boolean = true) {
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
        NotificationCenter.refreshUnreadCount()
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

    /**
     * 点击未读通知时先乐观更新本地条目，再请求网站标记已读；
     * 失败时 NotificationCenter 会重新拉取未读数恢复。
     */
    fun markRead(notification: HanimeNotification) {
        if (!notification.isUnread) return
        val filterSnapshot = currentFilter
        val originalIndex = loader.items.value.indexOfFirst { it.id == notification.id }
        loader.updateItems { items ->
            items.mapNotNull { item ->
                when {
                    item.id != notification.id -> item
                    // 「未读」筛选下点开即视为已处理，与重新进入该筛选的结果一致。
                    filterSnapshot == HanimeNotificationFilter.UNREAD -> null
                    else -> item.copy(isUnread = false)
                }
            }
        }
        viewModelScope.launch {
            if (!NotificationCenter.markRead(notification.id, notification.kind)) {
                SonnerToast.warning(R.string.notification_read_failed)
                if (currentFilter == filterSnapshot) {
                    loader.updateItems { items ->
                        if (filterSnapshot == HanimeNotificationFilter.UNREAD) {
                            if (items.any { it.id == notification.id }) {
                                items
                            } else {
                                val insertAt = originalIndex.coerceIn(0, items.size)
                                items.toMutableList().apply { add(insertAt, notification) }
                            }
                        } else {
                            items.map { item ->
                                if (item.id == notification.id) item.copy(isUnread = true) else item
                            }
                        }
                    }
                }
            }
        }
    }

    fun markAllRead() {
        if (_isMarkingAllRead.value) return
        _isMarkingAllRead.value = true
        viewModelScope.launch {
            try {
                val unread = loadAllUnreadNotifications()
                if (unread == null) {
                    SonnerToast.error(R.string.mark_all_read_failed)
                    return@launch
                }
                val success = NotificationCenter.markAllRead(unread)
                if (success) {
                    loader.updateItems { items ->
                        if (currentFilter == HanimeNotificationFilter.UNREAD) {
                            emptyList()
                        } else {
                            items.map { it.copy(isUnread = false) }
                        }
                    }
                    SonnerToast.success(R.string.all_notifications_read)
                } else {
                    SonnerToast.error(R.string.mark_all_read_failed)
                }
                val targetFilter = currentFilter
                val clearOld = targetFilter == HanimeNotificationFilter.UNREAD
                loader.refresh(clearBeforeLoad = clearOld, emitLoadingOnReplace = clearOld) {
                    fetchPage(targetFilter, 1)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                SonnerToast.error(R.string.mark_all_read_failed)
            } finally {
                _isMarkingAllRead.value = false
            }
        }
    }

    private fun fetchPage(
        filter: HanimeNotificationFilter,
        page: Int,
    ) = if (!SettingsRepository.isAlreadyLogin) {
        flowOf(
            PagedUiState.Error(
                IllegalStateException(applicationContext.getString(R.string.not_logged_in_currently))
            )
        )
    } else {
        NotificationRepository.getNotifications(filter, page).asPagedUiState()
    }

    /**
     * 服务端只有单条已读接口。先把所有未读分页抓齐，再统一提交，避免边标记边翻页造成漏项。
     */
    private suspend fun loadAllUnreadNotifications(): List<HanimeNotification>? {
        val unique = LinkedHashMap<String, HanimeNotification>()
        var page = 1
        while (page <= MAX_MARK_ALL_PAGES) {
            when (val state = NotificationRepository.getNotifications(HanimeNotificationFilter.UNREAD, page).first()) {
                is UiState.Success -> {
                    val payload = state.data
                    payload.items.filter { it.isUnread }.forEach { unique.putIfAbsent(it.id, it) }
                    if (!payload.hasMore) return unique.values.toList()
                    page += 1
                }

                is UiState.Empty -> return unique.values.toList()
                else -> return null
            }
        }
        return null
    }

    private companion object {
        const val MAX_MARK_ALL_PAGES = 100
    }
}
