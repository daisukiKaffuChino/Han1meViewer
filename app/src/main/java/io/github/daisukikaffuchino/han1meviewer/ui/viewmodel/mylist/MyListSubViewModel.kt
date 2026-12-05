package io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.mylist

import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeInfo
import io.github.daisukikaffuchino.han1meviewer.logic.model.MyListItems
import io.github.daisukikaffuchino.han1meviewer.logic.model.MyListType
import io.github.daisukikaffuchino.han1meviewer.logic.repository.MyListRepository
import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.PagedListLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

abstract class MyListSubViewModel(
    private val scope: CoroutineScope,
) {
    private var pendingReplace = true
    private var currentOnSuccess: (MyListItems<HanimeInfo>) -> Unit = {}

    private val loader = PagedListLoader<MyListItems<HanimeInfo>, HanimeInfo>(
        scope = scope,
        key = HanimeInfo::videoCode,
        extractItems = MyListItems<HanimeInfo>::hanimeInfo,
        extractTotalPages = MyListItems<HanimeInfo>::maxPage,
        emptyIncomingAsNoMore = true,
        onPageLoaded = { _, payload, _ -> currentOnSuccess(payload) },
    )

    protected val itemsStateFlow: StateFlow<PagedUiState<MyListItems<HanimeInfo>>> = loader.uiState
    protected val itemsFlow: StateFlow<List<HanimeInfo>> = loader.items
    val loadedPageCount: StateFlow<Int> = loader.loadedPage
    val totalPages: StateFlow<Int> = loader.totalPages
    val isLoadingMore: StateFlow<Boolean> = loader.isLoadingMore

    protected fun loadItems(
        listType: MyListType,
        userId: String,
        page: Int,
        onSuccess: (MyListItems<HanimeInfo>) -> Unit = {},
    ) {
        val replace = pendingReplace
        pendingReplace = false
        currentOnSuccess = onSuccess
        loader.loadPage(
            page = page,
            replace = replace,
            clearBeforeLoad = false,
            ignoreIfBusy = false,
            emitLoadingOnReplace = true,
            emitLoadingOnAppend = true,
            fetch = { MyListRepository.getMyListItems(userId, listType, page) },
        )
    }

    protected fun <T, R> deleteItem(
        deleteCall: suspend () -> Flow<UiState<T>>,
        emitTo: MutableSharedFlow<UiState<R>>,
        position: Int,
        mapState: (UiState<T>) -> UiState<R>,
        isSuccess: (UiState<T>) -> Boolean = { it is UiState.Success },
    ) {
        scope.launch {
            deleteCall().collect { deleteState ->
                emitTo.emit(mapState(deleteState))
                if (isSuccess(deleteState)) {
                    loader.removeAt(position)
                }
            }
        }
    }

    open fun clearMyListItems() {
        pendingReplace = true
        loader.clear()
    }
}
