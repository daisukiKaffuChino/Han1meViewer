package io.github.daisukikaffuchino.han1meviewer.ui.screen.home.myplaylist

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import io.github.daisukikaffuchino.han1meviewer.ui.component.FilledIconButton
import io.github.daisukikaffuchino.han1meviewer.ui.component.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import io.github.daisukikaffuchino.han1meviewer.ui.component.HanimeModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults.topAppBarColors
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeInfo
import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.han1meviewer.ui.component.ConfirmDialog
import io.github.daisukikaffuchino.han1meviewer.ui.component.PaginationPager
import io.github.daisukikaffuchino.han1meviewer.ui.component.VideoCardItem
import io.github.daisukikaffuchino.han1meviewer.ui.component.appbar.HanimeTopAppBar
import io.github.daisukikaffuchino.han1meviewer.ui.component.content.EmptyContent
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import io.github.daisukikaffuchino.han1meviewer.ui.screen.RetryableImage
import io.github.daisukikaffuchino.han1meviewer.ui.theme.HanimeDefaults
import io.github.daisukikaffuchino.han1meviewer.ui.theme.SpacingNormal
import io.github.daisukikaffuchino.han1meviewer.ui.theme.VideoNormalCardMinWidth
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.PlaylistController
import io.github.daisukikaffuchino.utils.SonnerToast
import kotlinx.coroutines.launch

/**
 * 播放列表详情底部弹窗。
 *
 * @param listCode 播放列表代码
 * @param onDismiss 关闭回调
 * @param playListTitle 播放列表标题
 * @param onClickItem 点击视频项回调
 * @param onLongClickItem 长按视频项回调
 * @param vm 播放列表 ViewModel（弹窗内需要直接观察 ViewModel StateFlow）
 * @param context Android Context
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistBottomSheet(
    listCode: String,
    onDismiss: () -> Unit,
    playListTitle: String,
    onClickItem: (String) -> Unit,
    onLongClickItem: (String, String) -> Unit,
    vm: PlaylistController,
    context: Context,
) {
    val playlistState by vm.playlistStateFlow.collectAsState()
    val playlist by vm.playlistFlow.collectAsState()
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    if (listCode.isNotEmpty()) {
        vm.setListInfo(listCode, playListTitle)
    }

    val listInfo by vm.currentListInfo.collectAsState()
    val currentCode = listInfo?.first ?: ""
    val currentTitle = listInfo?.second ?: ""
    val savedScrollState = remember(currentCode, vm) {
        vm.getPlaylistSheetScrollState(currentCode)
    }
    val gridState = remember(currentCode) {
        LazyGridState(
            firstVisibleItemIndex = savedScrollState.firstVisibleItemIndex,
            firstVisibleItemScrollOffset = savedScrollState.firstVisibleItemScrollOffset,
        )
    }

    LaunchedEffect(currentCode) {
        if (currentCode.isNotEmpty()) {
            if (playlist.isEmpty()) {
                vm.getPlaylistItems(1, currentCode, true)
            }
        } else {
            SonnerToast.error(R.string.unknown_error)
        }
    }

    LaunchedEffect(Unit) { sheetState.show() }

    LaunchedEffect(gridState, currentCode) {
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                vm.updatePlaylistSheetScrollState(currentCode, index, offset)
            }
    }

    HanimeModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = HanimeDefaults.Colors.pageSurface,
    ) {
        if (playlist.isEmpty() && playlistState is PagedUiState.Loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (playlist.isEmpty() && playlistState is PagedUiState.Error) {
            Box(Modifier
                .fillMaxSize()
                .height(200.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.load_failed_retry))
            }
        } else {
            AnimatedVisibility(visible = true, enter = fadeIn()) {
                PlaylistSheetContent(
                    gridState = gridState,
                    listCode = currentCode,
                    playlist = playlist,
                    playListTitle = currentTitle,
                    playlistDesc = vm.playlistDesc,
                    playlistState = playlistState,
                    onClickItem = onClickItem,
                    viewModel = vm,
                    context = context,
                )
                if (playlist.isEmpty()) {
                    EmptyContent(stringResource(R.string.empty_content))
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        vm.modifyPlaylistFlow.collect { result ->
            when (result) {
                is UiState.Error -> SonnerToast.error(R.string.modify_failed)
                UiState.Loading -> {}
                UiState.Empty -> {}
                is UiState.Success -> {
                    if (result.data.isDeleted) {
                        sheetState.hide()
                        onDismiss()
                        SonnerToast.success(R.string.delete_success)
                        vm.loadMyPlayList()
                        return@collect
                    }
                    SonnerToast.success(R.string.modify_success)
                    vm.getPlaylistItems(1, currentCode, true)
                    vm.loadMyPlayList()
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        vm.deleteFromPlaylistFlow.collect { result ->
            when (result) {
                is UiState.Error -> SonnerToast.error(R.string.delete_failed)
                is UiState.Loading -> {}
                UiState.Empty -> {}
                is UiState.Success -> {
                    SonnerToast.success(R.string.delete_success)
                    vm.loadMyPlayList()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistSheetContent(
    gridState: LazyGridState,
    listCode: String,
    playlist: List<HanimeInfo>,
    playListTitle: String,
    playlistDesc: kotlinx.coroutines.flow.StateFlow<String?>,
    playlistState: PagedUiState<*>,
    onClickItem: (String) -> Unit,
    viewModel: PlaylistController,
    context: Context,
) {
    var showDeletePlaylistConfirm by remember { mutableStateOf(false) }
    var showDeleteItemConfirm by remember { mutableStateOf<Triple<String, String, Int>?>(null) }
    var showEditPlaylistDialog by remember { mutableStateOf(false) }
    val desc by playlistDesc.collectAsState()
    val totalPages by viewModel.playlistTotalPages.collectAsState()
    val searchPagination = SettingsRepository.searchPagination
    val scope = rememberCoroutineScope()
    var autoPlayNext by remember { mutableStateOf(SettingsRepository.autoPlayNext) }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(Modifier
            .fillMaxWidth()
            .height(240.dp)) {
            BottomSheetDefaults.DragHandle(
                modifier = Modifier.align(Alignment.TopCenter),
            )

            if (playlist.isNotEmpty()) {
                RetryableImage(
                    model = playlist.first().coverUrl,
                    contentDescription = playlist.first().title,
                    placeholder = painterResource(R.drawable.h_chan_loading),
                    error = painterResource(R.drawable.h_chan_load_failed),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                            ),
                            startY = 0f, endY = Float.POSITIVE_INFINITY
                        )
                    )
            )
            HanimeTopAppBar(
                title = { Text(playListTitle, color = Color.White) },
                onBack = null,
                colors = topAppBarColors(containerColor = Color.Transparent)
            )

            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Color.Transparent)
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier
                        .weight(1f)
                        .padding(start = 8.dp)) {
                        Text(
                            desc ?: "",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                color = Color.White.copy(alpha = 0.8f)
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledIconButton(
                        onClick = { showDeletePlaylistConfirm = true },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_delete),
                            stringResource(R.string.delete)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalIconButton(
                        onClick = { showEditPlaylistDialog = true },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_edit_square),
                            stringResource(R.string.edit)
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.auto_play_next),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = autoPlayNext,
                onCheckedChange = { checked ->
                    autoPlayNext = checked
                    scope.launch {
                        SettingsRepository.update { it.copy(autoPlayNext = checked) }
                    }
                },
            )
        }

        if (showEditPlaylistDialog) {
            PlaylistEditDialog(
                title = stringResource(R.string.modify_title_or_desc),
                initialTitle = playListTitle,
                initialDescription = desc.orEmpty(),
                onConfirm = { title, description ->
                    viewModel.modifyPlaylist(listCode, title, description, false)
                },
                onDismiss = { showEditPlaylistDialog = false },
            )
        }

        Spacer(Modifier.height(8.dp))

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val columns = maxOf(2, (maxWidth / VideoNormalCardMinWidth).toInt())

            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = VideoNormalCardMinWidth),
                contentPadding = PaddingValues(SpacingNormal),
                horizontalArrangement = Arrangement.spacedBy(SpacingNormal),
                verticalArrangement = Arrangement.spacedBy(SpacingNormal)
            ) {
                itemsIndexed(playlist) { index, item ->
                    VideoCardItem(
                        videoItem = item,
                        isHorizontalCard = true,
                        showDeleteAction = true,
                        onClickVideosItem = onClickItem
                    ) { videoCode, _ ->
                        showDeleteItemConfirm = Triple(listCode, videoCode, index)
                    }
                }

                item(span = { GridItemSpan(columns) }) {
                    if (playlistState is PagedUiState.Loading &&
                        viewModel.currentPage > 1 &&
                        !searchPagination
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }

                if (playlist.isNotEmpty()) {
                    item(span = { GridItemSpan(columns) }) {
                        if (searchPagination) {
                            PaginationPager(
                                currentPage = viewModel.currentPage.coerceAtLeast(1),
                                totalPages = totalPages,
                                onPageSelected = { page ->
                                    viewModel.goToPlaylistPage(page, listCode)
                                    scope.launch { gridState.scrollToItem(0) }
                                },
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        } else if (playlistState is PagedUiState.NoMoreData) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    stringResource(
                                        R.string.load_complete_with_pages,
                                        viewModel.currentPage - 1
                                    ),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    }
                }
            }

            LaunchedEffect(gridState, playlistState, searchPagination) {
                snapshotFlow { gridState.layoutInfo }.collect { layoutInfo ->
                    val totalItems = layoutInfo.totalItemsCount
                    val lastVisibleItem = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    if (!searchPagination &&
                        lastVisibleItem >= totalItems - 3 &&
                        playlistState !is PagedUiState.Loading &&
                        playlistState !is PagedUiState.NoMoreData &&
                        playlistState !is PagedUiState.Error &&
                        !viewModel.isLoadingMore
                    ) {
                        viewModel.currentPage++
                        viewModel.getPlaylistItems(viewModel.currentPage, listCode)
                    }
                }
            }

            showDeleteItemConfirm?.let { (code, videoCode, index) ->
                val item = playlist.find { it.videoCode == videoCode }
                ConfirmDialog(
                    visible = true,
                    title = context.getString(R.string.delete_playlist),
                    message = context.getString(R.string.sure_to_delete_s, item?.title ?: ""),
                    confirmText = context.getString(R.string.confirm),
                    dismissText = context.getString(R.string.cancel),
                    onConfirm = {
                        viewModel.deleteFromPlaylist(
                            code,
                            videoCode,
                            index
                        ); showDeleteItemConfirm = null
                    },
                    onDismiss = { showDeleteItemConfirm = null },
                )
            }

            ConfirmDialog(
                visible = showDeletePlaylistConfirm,
                title = context.getString(R.string.delete_the_playlist),
                message = context.getString(R.string.sure_to_delete),
                confirmText = context.getString(R.string.confirm),
                dismissText = context.getString(R.string.cancel),
                onConfirm = {
                    viewModel.modifyPlaylist(
                        listCode,
                        playListTitle,
                        desc.orEmpty(),
                        true
                    ); showDeletePlaylistConfirm = false
                },
                onDismiss = { showDeletePlaylistConfirm = false },
            )
        }
    }
}
