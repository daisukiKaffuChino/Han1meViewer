package io.github.daisukikaffuchino.han1meviewer.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.daisukikaffuchino.han1meviewer.EMPTY_STRING
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeInfo
import io.github.daisukikaffuchino.han1meviewer.logic.model.ModifiedPlaylistArgs
import io.github.daisukikaffuchino.han1meviewer.logic.model.MyListItems
import io.github.daisukikaffuchino.han1meviewer.logic.model.Playlists
import io.github.daisukikaffuchino.han1meviewer.logic.repository.MyListRepository
import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.myplaylist.PlaylistUiState
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.AppViewModel.csrfToken
import io.github.daisukikaffuchino.utils.LogUtil
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlaylistSheetScrollState(
    val firstVisibleItemIndex: Int = 0,
    val firstVisibleItemScrollOffset: Int = 0,
)

class MyPlayListViewModel : ViewModel(), PlaylistController {

    private val _refreshCompleted = MutableSharedFlow<Unit>()
    override val refreshCompleted: SharedFlow<Unit> = _refreshCompleted

    private val _playlistDesc = MutableStateFlow<String?>(null)
    override val playlistDesc = _playlistDesc.asStateFlow()

    private val playlistsLoader = PagedListLoader<Playlists, Playlists.Playlist>(
        scope = viewModelScope,
        key = Playlists.Playlist::listCode,
        extractItems = Playlists::playlists,
        extractTotalPages = Playlists::maxPage,
        emptyIncomingAsNoMore = false,
        onPageLoaded = { page, _, _ -> playlistPage = page },
        onRequestFinished = { success ->
            if (success) _refreshCompleted.emit(Unit)
        },
    )

    private val playlistItemsLoader = PagedListLoader<MyListItems<HanimeInfo>, HanimeInfo>(
        scope = viewModelScope,
        key = HanimeInfo::videoCode,
        extractItems = MyListItems<HanimeInfo>::hanimeInfo,
        extractTotalPages = MyListItems<HanimeInfo>::maxPage,
        emptyIncomingAsNoMore = true,
        onPageLoaded = { _, payload, _ -> _playlistDesc.value = payload.desc },
    )

    override val myPlaylistsFlow: StateFlow<UiState<Playlists>> =
        playlistsLoader.uiState.mapState(PagedUiState<Playlists>::toUiState)

    override val playlistStateFlow: StateFlow<PagedUiState<MyListItems<HanimeInfo>>> =
        playlistItemsLoader.uiState
    override val playlistFlow: StateFlow<List<HanimeInfo>> = playlistItemsLoader.items
    override val playlistTotalPages: StateFlow<Int> = playlistItemsLoader.totalPages

    private val _currentListInfo = MutableStateFlow<Pair<String, String>?>(null)
    override val currentListInfo = _currentListInfo.asStateFlow()
    private val _playlistSheetScrollStates =
        MutableStateFlow<Map<String, PlaylistSheetScrollState>>(emptyMap())

    private val _showSheet = MutableStateFlow(false)
    private val _currentPageFlow = MutableStateFlow(1)
    val currentPageFlow = _currentPageFlow.asStateFlow()
    override var currentPage: Int
        get() = _currentPageFlow.value
        set(value) {
            _currentPageFlow.value = value
        }

    override val isLoadingMore: Boolean
        get() = playlistItemsLoader.isLoading

    override var playlistPage = 1

    /** 对外暴露的唯一主页面 UI 状态流。 */
    override val mainUiState: StateFlow<PlaylistUiState> = combine(
        playlistsLoader.state,
        _showSheet,
        _currentListInfo,
    ) { paged, showSheet, listInfo ->
        PlaylistUiState(
            playlists = paged.items,
            showSheet = showSheet,
            selectedListCode = listInfo?.first ?: "",
            selectedListTitle = listInfo?.second ?: "",
            isLoadingMore = paged.isLoadingMore,
            noMorePlaylists = !paged.hasMore,
            playlistPage = paged.loadedPage.coerceAtLeast(1),
            totalPages = paged.totalPages,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PlaylistUiState())

    override fun setShowSheet(value: Boolean) {
        _showSheet.value = value
    }

    override fun setListInfo(code: String, title: String) {
        _currentListInfo.value = code to title
    }

    override fun updatePlaylistSheetScrollState(
        listCode: String,
        firstVisibleItemIndex: Int,
        firstVisibleItemScrollOffset: Int,
    ) {
        if (listCode.isBlank()) return
        _playlistSheetScrollStates.update { prev ->
            prev + (
                listCode to PlaylistSheetScrollState(
                    firstVisibleItemIndex = firstVisibleItemIndex,
                    firstVisibleItemScrollOffset = firstVisibleItemScrollOffset,
                )
            )
        }
    }

    override fun getPlaylistSheetScrollState(listCode: String): PlaylistSheetScrollState {
        return _playlistSheetScrollStates.value[listCode] ?: PlaylistSheetScrollState()
    }

    // 加载所有 playlist
    override fun loadMyPlayList(page: Int, forceReload: Boolean) {
        LogUtil.i("current_page", page.toString())
        val isReplace = page == 1 || forceReload
        if (!isReplace && (playlistsLoader.isLoading || !playlistsLoader.hasMore.value)) return
        if (page == 1) {
            playlistPage = 1
        }
        val userId = SettingsRepository.savedUserId
        playlistsLoader.loadPage(
            page = page,
            replace = isReplace,
            clearBeforeLoad = false,
            ignoreIfBusy = !isReplace,
            emitLoadingOnReplace = isReplace,
            emitLoadingOnAppend = false,
            fetch = { MyListRepository.getPlaylists(page, userId).asPagedUiState() },
        )
    }

    override fun retryPlaylists() {
        if (!playlistsLoader.retry()) {
            loadMyPlayList(playlistPage + 1)
        }
    }

    override fun goToPlaylistListPage(page: Int) {
        playlistPage = page
        loadMyPlayList(page, forceReload = true)
    }

    // 获取单个 playlist 内容
    override fun getPlaylistItems(page: Int, listCode: String, refresh: Boolean) {
        LogUtil.i("getPlaylistItems", "isLoadingMore:$isLoadingMore,listCode:$listCode")
        val isReplace = page == 1 || refresh
        if (listCode.isBlank() || (!isReplace && playlistItemsLoader.isLoading)) return
        currentPage = page
        if (isReplace) {
            _playlistDesc.value = null
        }
        playlistItemsLoader.loadPage(
            page = page,
            replace = isReplace,
            clearBeforeLoad = isReplace,
            ignoreIfBusy = !isReplace,
            emitLoadingOnReplace = true,
            emitLoadingOnAppend = true,
            fetch = { MyListRepository.getMyPlayListItems(page, listCode) },
        )
    }

    override fun retryPlaylistItems(listCode: String) {
        if (!playlistItemsLoader.retry()) {
            getPlaylistItems(currentPage, listCode)
        }
    }

    override fun goToPlaylistPage(page: Int, listCode: String) {
        currentPage = page
        getPlaylistItems(page, listCode, refresh = true)
    }

    private val _deleteFromPlaylistFlow = MutableSharedFlow<UiState<Int>>()
    override val deleteFromPlaylistFlow = _deleteFromPlaylistFlow.asSharedFlow()

    // 从详情页删除某视频
    override fun deleteFromPlaylist(listCode: String, videoCode: String, position: Int) {
        viewModelScope.launch {
            MyListRepository.deleteMyListItems(listCode, videoCode, position, csrfToken).collect {
                _deleteFromPlaylistFlow.emit(it)
                if (it is UiState.Success && _currentListInfo.value?.first == listCode) {
                    playlistItemsLoader.updateItems { items ->
                        items.filterNot { item -> item.videoCode == videoCode }
                    }
                }
            }
        }
    }

    private val _modifyPlaylistFlow = MutableSharedFlow<UiState<ModifiedPlaylistArgs>>()
    override val modifyPlaylistFlow = _modifyPlaylistFlow.asSharedFlow()

    // 编辑 Playlist
    override fun modifyPlaylist(listCode: String, title: String, desc: String, delete: Boolean) {
        LogUtil.i("modify_playlist", "${listCode},${title},${desc}")
        viewModelScope.launch {
            MyListRepository.modifyPlaylist(listCode, title, desc, delete, csrfToken).collect {
                _modifyPlaylistFlow.emit(it)
                if (delete && it is UiState.Success) {
                    clearMyListItems()
                }
            }
        }
    }

    fun clearMyListItems() {
        _playlistDesc.value = null
        playlistItemsLoader.clear()
    }

    override fun clearCurrentList() {
        _playlistDesc.value = null
        playlistItemsLoader.clear()
    }

    private val _createPlaylistFlow = MutableSharedFlow<UiState<Unit>>()
    override val createPlaylistFlow = _createPlaylistFlow.asSharedFlow()

    // 创建 Playlist
    override fun createPlaylist(title: String, description: String) {
        viewModelScope.launch {
            MyListRepository.createPlaylist(EMPTY_STRING, title, description, csrfToken).collect {
                _createPlaylistFlow.emit(it)
            }
        }
    }
}
