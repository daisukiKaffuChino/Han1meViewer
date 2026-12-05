package io.github.daisukikaffuchino.han1meviewer.ui.screen.video

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import io.github.daisukikaffuchino.han1meviewer.ui.component.HapticButton as Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import io.github.daisukikaffuchino.han1meviewer.ui.component.HanimeModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import io.github.daisukikaffuchino.han1meviewer.ui.component.HapticTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.ResolutionLinkMap
import io.github.daisukikaffuchino.han1meviewer.logic.entity.CheckInRecordEntity
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeInfo
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeVideo
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.han1meviewer.ui.component.ExpandableRichText
import io.github.daisukikaffuchino.han1meviewer.ui.component.TagChipGroup
import io.github.daisukikaffuchino.han1meviewer.ui.component.VideoCardItem
import io.github.daisukikaffuchino.han1meviewer.ui.component.content.EmptyContent
import io.github.daisukikaffuchino.han1meviewer.ui.component.content.ErrorContent
import io.github.daisukikaffuchino.han1meviewer.ui.component.content.LoadingContent
import io.github.daisukikaffuchino.han1meviewer.ui.component.toUiMessage
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import io.github.daisukikaffuchino.han1meviewer.ui.preview.ComponentPreview
import io.github.daisukikaffuchino.han1meviewer.ui.preview.fakeVideoIntroduction
import io.github.daisukikaffuchino.han1meviewer.ui.screen.rememberCardResponsiveWidth
import io.github.daisukikaffuchino.han1meviewer.ui.screen.rememberRandomLoadingHint
import io.github.daisukikaffuchino.han1meviewer.ui.theme.SpacingNormal
import io.github.daisukikaffuchino.han1meviewer.ui.theme.HanimeDefaults
import io.github.daisukikaffuchino.han1meviewer.ui.theme.VideoNormalCardMinWidth
import io.github.daisukikaffuchino.han1meviewer.ui.theme.VideoSimplifiedCardMinWidth
import io.github.daisukikaffuchino.han1meviewer.ui.theme.shapeByInteraction
import io.github.daisukikaffuchino.han1meviewer.util.DisplayTextLocalizer
import io.github.daisukikaffuchino.utils.SonnerToast
import io.github.daisukikaffuchino.utils.VibrationUtil
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.datetime.LocalDate
import kotlinx.datetime.format

private val previewSafeDateFormat = LocalDate.Formats.ISO

data class DownloadPromptState(
    val newQuality: String,
    val oldQuality: String? = null,
    val oldGroupId: Int? = null,
)

@Composable
fun VideoIntroductionScreen(
    video: HanimeVideo?,
    state: UiState<HanimeVideo>,
    fromDownload: Boolean,
    hideRelatedInIntro: Boolean,
    playlistInitialIndex: Int?,
    introFirstVisibleItemIndex: Int,
    introFirstVisibleItemScrollOffset: Int,
    downloadPrompt: DownloadPromptState?,
    onRetry: () -> Unit,
    onOpenVideo: (HanimeInfo) -> Unit,
    onOpenArtist: (HanimeVideo.Artist) -> Unit,
    onNavigateToSearch: (String) -> Unit,
    onToggleSubscribe: (HanimeVideo.Artist) -> Unit,
    onToggleFavorite: () -> Unit,
    onRequestManageMyList: (() -> Unit) -> Unit,
    onRateVideo: (Boolean) -> Unit,
    onManageMyList: (List<String>, List<Boolean>) -> Unit,
    checkInEnabled: Boolean,
    onQuickCheckIn: (CheckInRecordEntity) -> Unit,
    onPrepareDownload: (String) -> Unit,
    onDismissDownloadPrompt: () -> Unit,
    onConfirmDownloadPrompt: (Boolean) -> Unit,
    onRequestOpenOfficialDownloadPage: () -> Unit,
    onShare: () -> Unit,
    onCopyShareText: () -> Unit,
    onOpenWebPage: () -> Unit,
    onOpenOriginalComic: (() -> Unit)?,
    onShowAllPlaylist: (() -> Unit)?,
    onPlaylistScrollChange: (Int) -> Unit,
    onIntroductionScrollChange: (Int, Int) -> Unit,
    onIntroductionLinkClick: (String) -> Unit,
) {
    val maxScreenWidth = LocalWindowInfo.current.containerSize.width.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = maxScreenWidth)
    ) {
        val currentVideo = video ?: (state as? UiState.Success)?.data
        val loadingHint = rememberRandomLoadingHint()
        when {
            currentVideo != null -> VideoIntroductionContent(
                video = currentVideo,
                fromDownload = fromDownload,
                hideRelatedInIntro = hideRelatedInIntro,
                playlistInitialIndex = playlistInitialIndex,
                introFirstVisibleItemIndex = introFirstVisibleItemIndex,
                introFirstVisibleItemScrollOffset = introFirstVisibleItemScrollOffset,
                downloadPrompt = downloadPrompt,
                onOpenVideo = onOpenVideo,
                onOpenArtist = onOpenArtist,
                onNavigateToSearch = onNavigateToSearch,
                onToggleSubscribe = onToggleSubscribe,
                onToggleFavorite = onToggleFavorite,
                onRequestManageMyList = onRequestManageMyList,
                onRateVideo = onRateVideo,
                onManageMyList = onManageMyList,
                checkInEnabled = checkInEnabled,
                onQuickCheckIn = onQuickCheckIn,
                onPrepareDownload = onPrepareDownload,
                onDismissDownloadPrompt = onDismissDownloadPrompt,
                onConfirmDownloadPrompt = onConfirmDownloadPrompt,
                onRequestOpenOfficialDownloadPage = onRequestOpenOfficialDownloadPage,
                onShare = onShare,
                onCopyShareText = onCopyShareText,
                onOpenWebPage = onOpenWebPage,
                onOpenOriginalComic = onOpenOriginalComic,
                onShowAllPlaylist = onShowAllPlaylist,
                onPlaylistScrollChange = onPlaylistScrollChange,
                onIntroductionScrollChange = onIntroductionScrollChange,
                onIntroductionLinkClick = onIntroductionLinkClick,
            )

            state is UiState.Error -> ErrorContent(
                title = stringResource(R.string.load_failed_retry),
                message = state.throwable.toUiMessage(),
                onRetry = onRetry,
                modifier = Modifier.align(Alignment.Center),
            )

            state is UiState.Empty -> EmptyContent(
                hint = stringResource(R.string.video_might_not_exist),
            )

            else -> LoadingContent(
                modifier = Modifier.align(Alignment.Center),
                message = loadingHint,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoIntroductionContent(
    video: HanimeVideo,
    fromDownload: Boolean,
    hideRelatedInIntro: Boolean,
    playlistInitialIndex: Int?,
    introFirstVisibleItemIndex: Int,
    introFirstVisibleItemScrollOffset: Int,
    downloadPrompt: DownloadPromptState?,
    onOpenVideo: (HanimeInfo) -> Unit,
    onOpenArtist: (HanimeVideo.Artist) -> Unit,
    onNavigateToSearch: (String) -> Unit,
    onToggleSubscribe: (HanimeVideo.Artist) -> Unit,
    onToggleFavorite: () -> Unit,
    onRequestManageMyList: (() -> Unit) -> Unit,
    onRateVideo: (Boolean) -> Unit,
    onManageMyList: (List<String>, List<Boolean>) -> Unit,
    checkInEnabled: Boolean,
    onQuickCheckIn: (CheckInRecordEntity) -> Unit,
    onPrepareDownload: (String) -> Unit,
    onDismissDownloadPrompt: () -> Unit,
    onConfirmDownloadPrompt: (Boolean) -> Unit,
    onRequestOpenOfficialDownloadPage: () -> Unit,
    onShare: () -> Unit,
    onCopyShareText: () -> Unit,
    onOpenWebPage: () -> Unit,
    onOpenOriginalComic: (() -> Unit)?,
    onShowAllPlaylist: (() -> Unit)?,
    onPlaylistScrollChange: (Int) -> Unit,
    onIntroductionScrollChange: (Int, Int) -> Unit,
    onIntroductionLinkClick: (String) -> Unit,
) {
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = introFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = introFirstVisibleItemScrollOffset,
    )
    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showQuickCheckInDialog by remember { mutableStateOf(false) }
    var showMyListDialog by remember { mutableStateOf(false) }
    var showDownloadQualityDialog by remember { mutableStateOf(false) }

    if (showDownloadQualityDialog) {
        DownloadQualityDialog(
            videoUrls = video.videoUrls,
            onDismiss = { showDownloadQualityDialog = false },
            onOpenOfficial = {
                showDownloadQualityDialog = false
                onRequestOpenOfficialDownloadPage()
            },
            onSelectQuality = { quality ->
                showDownloadQualityDialog = false
                onPrepareDownload(quality)
            },
        )
    }

    if (downloadPrompt != null) {
        DownloadConfirmDialog(
            video = video,
            prompt = downloadPrompt,
            onDismiss = onDismissDownloadPrompt,
            onConfirm = onConfirmDownloadPrompt,
            onOpenOfficial = {
                onDismissDownloadPrompt()
                onRequestOpenOfficialDownloadPage()
            },
        )
    }

    if (showPlaylistSheet && video.playlist != null) {
        PlaylistBottomSheet(
            playlist = video.playlist,
            onDismiss = { showPlaylistSheet = false },
            onOpenVideo = {
                showPlaylistSheet = false
                onOpenVideo(it)
            },
        )
    }

    if (showQuickCheckInDialog) {
        QuickCheckInDialog(
            video = video,
            onDismiss = { showQuickCheckInDialog = false },
            onConfirm = {
                onQuickCheckIn(it)
                showQuickCheckInDialog = false
            },
        )
    }

    if (showMyListDialog && video.myList != null) {
        MyListDialog(
            myList = video.myList,
            onDismiss = { showMyListDialog = false },
            onConfirm = { selectedStates ->
                onManageMyList(video.myList.titleArray.toList(), selectedStates)
                showMyListDialog = false
            },
        )
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.distinctUntilChanged().collect { (index, offset) ->
            onIntroductionScrollChange(index, offset)
        }
    }

    val nestedScrollInterop = rememberNestedScrollInteropConnection()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val relatedItems = video.relatedHanimes
        val relatedIsNormal = relatedItems.firstOrNull()?.itemType == HanimeInfo.NORMAL
        val relatedMinCardWidth =
            if (relatedIsNormal) VideoNormalCardMinWidth else VideoSimplifiedCardMinWidth
        val relatedAvailableWidth = (maxWidth - 12.dp).coerceAtLeast(0.dp)
        val relatedColumns = maxOf(
            2,
            ((relatedAvailableWidth + SpacingNormal) / (relatedMinCardWidth + SpacingNormal)).toInt(),
        )
        val relatedRows = remember(relatedItems, relatedColumns) {
            relatedItems.chunked(relatedColumns)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(nestedScrollInterop),
            contentPadding = PaddingValues(
                start = 6.dp,
                top = 12.dp,
                end = 6.dp,
                bottom = 24.dp + bottomInset
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            video.artist?.let { artist ->
                item(key = "artist") {
                    ArtistSection(
                        artist = artist,
                        onOpenArtist = { onOpenArtist(artist) },
                        onToggleSubscribe = { onToggleSubscribe(artist) },
                    )
                }
            }

            item(key = "title") {
                TitleSection(video = video)
            }

            item(key = "meta") {
                MetaSection(
                    video = video,
                    fromDownload = fromDownload,
                    onRateVideo = onRateVideo,
                )
            }

            item(key = "intro") {
                ExpandableIntroductionSection(
                    introduction = video.introduction.orEmpty(),
                    onIntroductionLinkClick = onIntroductionLinkClick,
                )
            }

            if (!fromDownload) {
                item(key = "actions") {
                    ActionSection(
                        isFav = video.isFav,
                        hasOriginalComic = !video.originalComic.isNullOrBlank(),
                        checkInEnabled = checkInEnabled,
                        onQuickCheckIn = { showQuickCheckInDialog = true },
                        onOpenOriginalComic = onOpenOriginalComic,
                        onToggleFavorite = onToggleFavorite,
                        onManageMyList = {
                            onRequestManageMyList { showMyListDialog = true }
                        },
                        onDownload = { showDownloadQualityDialog = true },
                        onShare = onShare,
                        onCopyShareText = onCopyShareText,
                        onOpenWebPage = onOpenWebPage,
                    )
                }
            }

            if (video.tags.isNotEmpty()) {
                item(key = "tags") {
                    TagsSection(
                        tags = video.tags,
                        onTagClick = onNavigateToSearch,
                    )
                }
            }

            if (!fromDownload && video.playlist != null && video.playlist.video.isNotEmpty()) {
                item(key = "playlist") {
                    PlaylistSection(
                        playlist = video.playlist,
                        initialIndex = playlistInitialIndex,
                        onOpenVideo = onOpenVideo,
                        onShowAllPlaylist = if (onShowAllPlaylist != null) {
                            { showPlaylistSheet = true }
                        } else {
                            null
                        },
                        onPlaylistScrollChange = onPlaylistScrollChange,
                    )
                }
            }

            if (!fromDownload && !hideRelatedInIntro && relatedItems.isNotEmpty()) {
                item(key = "related_header", contentType = "section_header") {
                    SectionHeader(title = stringResource(R.string.related_video))
                }
                itemsIndexed(
                    items = relatedRows,
                    key = { index, row -> "related_row_${index}_${row.first().videoCode}" },
                    contentType = { _, _ -> "related_row" },
                ) { _, row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(SpacingNormal),
                    ) {
                        row.forEach { item ->
                            RelatedVideoCard(
                                item = item,
                                onOpenVideo = onOpenVideo,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(relatedColumns - row.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadQualityDialog(
    videoUrls: ResolutionLinkMap,
    onDismiss: () -> Unit,
    onOpenOfficial: () -> Unit,
    onSelectQuality: (String) -> Unit,
) {
    val view = LocalView.current
    val qualities = videoUrls.keys.toList()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.download)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                qualities.forEach { quality ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = false,
                                onClick = {
                                    VibrationUtil.performHapticFeedback(view)
                                    if (quality == io.github.daisukikaffuchino.han1meviewer.HanimeResolution.RES_UNKNOWN) {
                                        onOpenOfficial()
                                    } else {
                                        onSelectQuality(quality)
                                    }
                                },
                            )
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(quality)
                        if (quality == io.github.daisukikaffuchino.han1meviewer.HanimeResolution.RES_UNKNOWN) {
                            Text(
                                text = stringResource(R.string.go_to_official),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun DownloadConfirmDialog(
    video: HanimeVideo,
    prompt: DownloadPromptState,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit,
    onOpenOfficial: () -> Unit,
) {
    val view = LocalView.current
    var autoCreateGroup by remember(prompt, video.title) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (prompt.oldQuality != null) R.string.sure_to_redownload else R.string.sure_to_download
                )
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.download_video_detail_below))
                prompt.oldQuality?.let {
                    Text(stringResource(R.string.check_video_exists_in_download, it))
                }
                Text(stringResource(R.string.name_with_colon) + video.title)
                Text(
                    stringResource(R.string.quality_with_colon) + if (
                        prompt.oldQuality != null && prompt.oldQuality != prompt.newQuality
                    ) {
                        "${prompt.oldQuality} → ${prompt.newQuality}"
                    } else {
                        prompt.newQuality
                    }
                )
                Text(
                    text = stringResource(R.string.after_download_tips),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = autoCreateGroup,
                            onValueChange = { checked ->
                                VibrationUtil.performHapticFeedback(view)
                                autoCreateGroup = checked
                            },
                        )
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Checkbox(
                        checked = autoCreateGroup,
                        onCheckedChange = null,
                    )
                    Text(stringResource(R.string.auto_create_same_name_download_group))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(autoCreateGroup) }) {
                Text(stringResource(R.string.sure))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onOpenOfficial) {
                    Text(stringResource(R.string.go_to_official))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.no))
                }
            }
        },
    )
}

@Composable
private fun QuickCheckInDialog(
    video: HanimeVideo,
    onDismiss: () -> Unit,
    onConfirm: (CheckInRecordEntity) -> Unit,
) {
    var feeling by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.quick_checkin)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                OutlinedTextField(
                    value = feeling,
                    onValueChange = { if (it.length <= 200) feeling = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.dialog_feeling_hint)) },
                    minLines = 3,
                    supportingText = { Text("${feeling.length}/200") },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val time = java.time.LocalTime.now()
                        .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                    onConfirm(
                        CheckInRecordEntity(
                            date = java.time.LocalDate.now().toString(),
                            time = time,
                            type = io.github.daisukikaffuchino.han1meviewer.logic.entity.CheckInType.MASTURBATION.storeName,
                            feeling = feeling,
                        )
                    )
                },
            ) {
                Text(stringResource(R.string.dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dialog_cancel))
            }
        },
    )
}

@Composable
private fun MyListDialog(
    myList: HanimeVideo.MyList,
    onDismiss: () -> Unit,
    onConfirm: (List<Boolean>) -> Unit,
) {
    val view = LocalView.current
    var selectedStates by remember(myList.myListInfo) {
        mutableStateOf(myList.myListInfo.map { it.isSelected })
    }
    val hasCustomPlaylist = myList.myListInfo.any { it.code != "save" }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_to_playlist)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!hasCustomPlaylist) {
                    Text(
                        text = stringResource(R.string.no_custom_playlist_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(myList.myListInfo.indices.toList()) { index ->
                        val info = myList.myListInfo[index]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = selectedStates[index],
                                    onValueChange = { checked ->
                                        VibrationUtil.performHapticFeedback(view)
                                        selectedStates =
                                            selectedStates.toMutableList()
                                                .also { it[index] = checked }
                                    },
                                )
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Checkbox(
                                checked = selectedStates[index],
                                onCheckedChange = null,
                            )
                            Text(info.title)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selectedStates) },
            ) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.back))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistBottomSheet(
    playlist: HanimeVideo.Playlist,
    onDismiss: () -> Unit,
    onOpenVideo: (HanimeInfo) -> Unit,
) {
    val view = LocalView.current
    val uniquePlaylistVideos = remember(playlist) {
        playlist.video.distinctBy(HanimeInfo::videoCode)
    }
    val playingIndex = remember(uniquePlaylistVideos) {
        uniquePlaylistVideos.indexOfFirst { it.isPlaying }.coerceAtLeast(0)
    }

    HanimeModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = HanimeDefaults.Colors.pageSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.series_video),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    playlist.playlistName?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.blank_brackets, uniquePlaylistVideos.size),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            val listState = remember(uniquePlaylistVideos, playingIndex) {
                LazyListState(firstVisibleItemIndex = playingIndex)
            }
            LaunchedEffect(playingIndex) {
                listState.scrollToItem(playingIndex)
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(uniquePlaylistVideos, key = { it.videoCode }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                            .background(
                                if (item.isPlaying) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                }
                            )
                            .combinedClickable(
                                enabled = !item.isPlaying,
                                onClick = {
                                    VibrationUtil.performHapticFeedback(view)
                                    onOpenVideo(item)
                                },
                                onLongClick = null,
                            )
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AsyncImage(
                            model = item.coverUrl,
                            contentDescription = item.title,
                            modifier = Modifier
                                .width(100.dp)
                                .height(66.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            val metaColor = if (item.isPlaying) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (item.isPlaying) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            item.currentArtist?.takeIf { it.isNotBlank() }?.let { artist ->
                                Text(
                                    text = artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = metaColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            item.duration?.takeIf { it.isNotBlank() }?.let { duration ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_access_time),
                                        contentDescription = null,
                                        tint = metaColor,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = duration,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = metaColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (item.isPlaying) {
                            Text(
                                text = stringResource(R.string.now_playing),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistSection(
    artist: HanimeVideo.Artist,
    onOpenArtist: () -> Unit,
    onToggleSubscribe: () -> Unit,
) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val cardShape = shapeByInteraction(
        shapes = HanimeDefaults.cardShapes(),
        pressed = pressed,
        animationSpec = HanimeDefaults.shapesDefaultAnimationSpec,
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = cardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    onClick = {
                        VibrationUtil.performHapticFeedback(view)
                        onOpenArtist()
                    },
                    onLongClick = null,
                )
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AsyncImage(
                model = artist.avatarUrl,
                contentDescription = artist.name,
                modifier = Modifier
                    .size(52.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape),
                contentScale = ContentScale.Crop,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = artist.genre,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            artist.post?.let {
                if (artist.isSubscribed) {
                    OutlinedButton(
                        onClick = {
                            VibrationUtil.performHapticFeedback(view)
                            onToggleSubscribe()
                        },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Text(text = stringResource(R.string.subscribed))
                    }
                } else {
                    Button(
                        onClick = onToggleSubscribe,
                    ) {
                        Text(text = stringResource(R.string.subscribe))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TitleSection(video: HanimeVideo) {
    val primaryTitle = video.chineseTitle?.takeIf { it.isNotBlank() } ?: video.title
    val secondaryTitle = video.title.takeIf { it != primaryTitle }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SelectionContainer {
            Text(
                text = primaryTitle,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = { },
                )
            )
        }

        secondaryTitle?.let {
            SelectionContainer {
                Text(
                    text = it,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.combinedClickable(
                        onClick = {},
                        onLongClick = { },
                    )
                )
            }
        }
    }
}

@Composable
private fun MetaSection(
    video: HanimeVideo,
    fromDownload: Boolean,
    onRateVideo: (Boolean) -> Unit,
) {
    val viewsText = if (fromDownload) {
        stringResource(R.string.s_view_times, "0721")
    } else {
        DisplayTextLocalizer.localizeViews(video.views.toString())
    }
    val uploadTime = video.uploadTime?.format(previewSafeDateFormat).orEmpty()

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!fromDownload && video.ratingCount != null) {
            VideoRatingButtons(
                video = video,
                onRateVideo = onRateVideo,
            )
        }
        MetaInfoItem(
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_play_arrow),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
            },
            text = viewsText,
        )

        MetaInfoItem(
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_access_time),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
            },
            text = uploadTime,
        )
    }
}

@Composable
private fun MetaInfoItem(
    icon: @Composable () -> Unit,
    text: String,
) {
    Row(
        modifier = Modifier.height(32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        icon()
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun VideoRatingButtons(
    video: HanimeVideo,
    onRateVideo: (Boolean) -> Unit,
) {
    val view = LocalView.current
    val likeContentColor by animateColorAsState(
        targetValue = if (video.isFav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "LikeColor"
    )
    val likeContainerColor by animateColorAsState(
        targetValue = if (video.isFav) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        },
        label = "LikeContainer"
    )

    val dislikeContentColor by animateColorAsState(
        targetValue = if (video.isUnlike) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "DislikeColor"
    )
    val dislikeContainerColor by animateColorAsState(
        targetValue = if (video.isUnlike) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        },
        label = "DislikeContainer"
    )

    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .height(32.dp)
                .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
                .background(likeContainerColor)
                .combinedClickable(
                    onClick = {
                        VibrationUtil.performHapticFeedback(view)
                        onRateVideo(true)
                    },
                )
                .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter =
                    if (video.isFav) painterResource(R.drawable.ic_thumb_up_alt)
                    else painterResource(R.drawable.ic_thumb_up_off_alt),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = likeContentColor,
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "${video.likeRatio ?: 0}% (${video.ratingCount ?: 0})",
                style = MaterialTheme.typography.labelMedium,
                color = likeContentColor,
            )
        }

        Box(
            modifier = Modifier
                .width(1.dp)
                .height(32.dp)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        )

        Box(
            modifier = Modifier
                .size(width = 34.dp, height = 32.dp)
                .clip(RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp))
                .background(dislikeContainerColor)
                .combinedClickable(
                    onClick = {
                        VibrationUtil.performHapticFeedback(view)
                        onRateVideo(false)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter =
                    if (video.isUnlike) painterResource(R.drawable.ic_thumb_down_alt)
                    else painterResource(R.drawable.ic_thumb_down_off_alt),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = dislikeContentColor
            )
        }
    }
}

@Composable
private fun ExpandableIntroductionSection(
    introduction: String,
    onIntroductionLinkClick: (String) -> Unit,
) {
    if (introduction.isBlank()) return
    ExpandableRichText(
        text = introduction,
        onLinkClick = onIntroductionLinkClick,
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ActionSection(
    isFav: Boolean,
    hasOriginalComic: Boolean,
    checkInEnabled: Boolean,
    onQuickCheckIn: () -> Unit,
    onOpenOriginalComic: (() -> Unit)?,
    onToggleFavorite: () -> Unit,
    onManageMyList: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    onCopyShareText: () -> Unit,
    onOpenWebPage: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (checkInEnabled) {
            VideoActionButton(
                iconRes = R.drawable.ic_check_circle,
                label = stringResource(R.string.quick_checkin),
                onClick = onQuickCheckIn,
            )
        }
        if (hasOriginalComic && onOpenOriginalComic != null) {
            VideoActionButton(
                iconRes = R.drawable.ic_book,
                label = stringResource(R.string.original_comic),
                onClick = onOpenOriginalComic,
            )
        }
        VideoActionButton(
            iconRes = if (isFav) R.drawable.ic_favorite else R.drawable.ic_favorite_border,
            label = if (isFav) stringResource(R.string.liked) else stringResource(R.string.add_to_fav),
            onClick = onToggleFavorite,
        )
        VideoActionButton(
            iconRes = R.drawable.ic_format_list_bulleted_add,
            label = stringResource(R.string.add_to_playlist),
            onClick = onManageMyList,
        )
        VideoActionButton(
            iconRes = R.drawable.ic_download,
            label = stringResource(R.string.download),
            onClick = onDownload,
        )
        VideoActionButton(
            iconRes = R.drawable.ic_share,
            label = stringResource(R.string.share),
            onClick = onShare,
            onLongClick = onCopyShareText,
        )
        VideoActionButton(
            iconRes = R.drawable.ic_language,
            label = stringResource(R.string.jump_to_webpage),
            onClick = onOpenWebPage,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoActionButton(
    iconRes: Int,
    label: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val view = LocalView.current
    Column(
        modifier = Modifier
            .widthIn(min = 76.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = {
                    VibrationUtil.performHapticFeedback(view)
                    onClick()
                },
                onLongClick = onLongClick?.let { action ->
                    {
                        VibrationUtil.performHapticFeedback(view)
                        action()
                    }
                },
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun TagsSection(
    tags: List<String>,
    onTagClick: (String) -> Unit,
) {
    TagChipGroup(
        tags = tags,
        collapsible = true,
        collapsedMaxLines = 2,
        modifier = Modifier.fillMaxWidth(),
        onTagClick = onTagClick,
    )
}

@Composable
private fun PlaylistSection(
    playlist: HanimeVideo.Playlist,
    initialIndex: Int?,
    onOpenVideo: (HanimeInfo) -> Unit,
    onShowAllPlaylist: (() -> Unit)?,
    onPlaylistScrollChange: (Int) -> Unit,
) {
    val (_, itemsToShow) = rememberCardResponsiveWidth()
    val videos = remember(playlist.video) { playlist.video.distinctBy(HanimeInfo::videoCode) }
    val playingIndex = videos.indexOfFirst { it.isPlaying }
    val visibleItemCount = itemsToShow.toInt().coerceAtLeast(1)
    val centeredInitialIndex = if (playingIndex >= 0) {
        val centerOffset = (itemsToShow / 2f).toInt()
        val maxStartIndex = (videos.size - visibleItemCount).coerceAtLeast(0)
        (playingIndex - centerOffset).coerceIn(0, maxStartIndex)
    } else {
        0
    }
    val resolvedInitialIndex = (initialIndex ?: centeredInitialIndex)
        .coerceIn(0, videos.lastIndex.coerceAtLeast(0))
    val listState = remember(videos, resolvedInitialIndex) {
        LazyListState(firstVisibleItemIndex = resolvedInitialIndex)
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect(onPlaylistScrollChange)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(
            title = stringResource(R.string.series_video),
            subtitle = playlist.playlistName,
            actionText = if (onShowAllPlaylist != null) stringResource(R.string.more) else null,
            onActionClick = onShowAllPlaylist,
        )
        val (cardWidth, _) = rememberCardResponsiveWidth()
        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp)
        ) {
            items(videos, key = { it.videoCode }) { item ->
                VideoCardItem(
                    modifier = Modifier.width(cardWidth),
                    videoItem = item,
                    isHorizontalCard = item.itemType == HanimeInfo.NORMAL,
                    isPlaying = item.isPlaying,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    onClickVideosItem = { onOpenVideo(item) },
                    onLongClickVideosItem = { _, _ -> },
                )
            }
        }
    }
}

@Composable
internal fun RelatedVideosSection(
    videos: List<HanimeInfo>,
    onOpenVideo: (HanimeInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uniqueVideos = remember(videos) { videos.distinctBy(HanimeInfo::videoCode) }
    val isNormal = uniqueVideos.firstOrNull()?.itemType == HanimeInfo.NORMAL
    val minCardWidth = if (isNormal) VideoNormalCardMinWidth else VideoSimplifiedCardMinWidth
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = minCardWidth),
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(SpacingNormal),
        verticalArrangement = Arrangement.spacedBy(SpacingNormal),
    ) {
        item(
            key = "related_header",
            span = { GridItemSpan(maxLineSpan) },
            contentType = "section_header",
        ) {
            SectionHeader(title = stringResource(R.string.related_video))
        }
        items(
            items = uniqueVideos,
            key = { it.videoCode },
            contentType = { "related_video" },
        ) { item ->
            RelatedVideoCard(
                item = item,
                onOpenVideo = onOpenVideo,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun RelatedVideoCard(
    item: HanimeInfo,
    onOpenVideo: (HanimeInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    VideoCardItem(
        modifier = modifier,
        videoItem = item,
        isHorizontalCard = item.itemType == HanimeInfo.NORMAL,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        onClickVideosItem = { onOpenVideo(item) },
        onLongClickVideosItem = { _, _ -> },
    )
}

@Composable
private fun SectionHeader(
    title: String,
    subtitle: String? = null,
    actionText: String? = null,
    onActionClick: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.padding(start = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                )
                subtitle?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!actionText.isNullOrBlank() && onActionClick != null) {
                TextButton(
                    onClick = onActionClick,
                ) {
                    Text(actionText)
                }
            }
        }
        HorizontalDivider()
    }
}

@Preview(showBackground = true, widthDp = 420, heightDp = 900, device = "id:pixel_tablet")
@Composable
private fun VideoIntroductionScreenPreview() {
    ComponentPreview {
        VideoIntroductionScreen(
            video = fakeVideoIntroduction,
            state = UiState.Success(fakeVideoIntroduction),
            fromDownload = false,
            hideRelatedInIntro = false,
            playlistInitialIndex = 1,
            downloadPrompt = null,
            onRetry = {},
            onOpenVideo = {},
            onOpenArtist = {},
            onNavigateToSearch = {},
            onToggleSubscribe = {},
            onToggleFavorite = {},
            onRequestManageMyList = { it() },
            onRateVideo = {},
            onManageMyList = { _, _ -> },
            checkInEnabled = true,
            onQuickCheckIn = {},
            onPrepareDownload = {},
            onDismissDownloadPrompt = {},
            onConfirmDownloadPrompt = {},
            onRequestOpenOfficialDownloadPage = {},
            onShare = {},
            onCopyShareText = {},
            onOpenWebPage = {},
            onOpenOriginalComic = {},
            onShowAllPlaylist = {},
            onPlaylistScrollChange = {},
            introFirstVisibleItemIndex = 0,
            introFirstVisibleItemScrollOffset = 0,
            onIntroductionScrollChange = { _, _ -> },
            onIntroductionLinkClick = {},
        )
    }
}

@Preview(showBackground = true, widthDp = 420, heightDp = 900)
@Composable
private fun VideoIntroductionScreenLoadingPreview() {
    ComponentPreview {
        VideoIntroductionScreen(
            video = null,
            state = UiState.Loading,
            fromDownload = false,
            hideRelatedInIntro = false,
            playlistInitialIndex = 0,
            downloadPrompt = null,
            onRetry = {},
            onOpenVideo = {},
            onOpenArtist = {},
            onNavigateToSearch = {},
            onToggleSubscribe = {},
            onToggleFavorite = {},
            onRequestManageMyList = { it() },
            onRateVideo = {},
            onManageMyList = { _, _ -> },
            checkInEnabled = true,
            onQuickCheckIn = {},
            onPrepareDownload = {},
            onDismissDownloadPrompt = {},
            onConfirmDownloadPrompt = {},
            onRequestOpenOfficialDownloadPage = {},
            onShare = {},
            onCopyShareText = {},
            onOpenWebPage = {},
            onOpenOriginalComic = null,
            onShowAllPlaylist = null,
            onPlaylistScrollChange = {},
            introFirstVisibleItemIndex = 0,
            introFirstVisibleItemScrollOffset = 0,
            onIntroductionScrollChange = { _, _ -> },
            onIntroductionLinkClick = {},
        )
    }
}

@Preview(showBackground = true, widthDp = 420, heightDp = 900)
@Composable
private fun VideoIntroductionScreenErrorPreview() {
    ComponentPreview {
        VideoIntroductionScreen(
            video = null,
            state = UiState.Error(Throwable("network error")),
            fromDownload = false,
            hideRelatedInIntro = false,
            playlistInitialIndex = 0,
            downloadPrompt = null,
            onRetry = {},
            onOpenVideo = {},
            onOpenArtist = {},
            onNavigateToSearch = {},
            onToggleSubscribe = {},
            onToggleFavorite = {},
            onRequestManageMyList = { it() },
            onRateVideo = {},
            onManageMyList = { _, _ -> },
            checkInEnabled = true,
            onQuickCheckIn = {},
            onPrepareDownload = {},
            onDismissDownloadPrompt = {},
            onConfirmDownloadPrompt = {},
            onRequestOpenOfficialDownloadPage = {},
            onShare = {},
            onCopyShareText = {},
            onOpenWebPage = {},
            onOpenOriginalComic = null,
            onShowAllPlaylist = null,
            onPlaylistScrollChange = {},
            introFirstVisibleItemIndex = 0,
            introFirstVisibleItemScrollOffset = 0,
            onIntroductionScrollChange = { _, _ -> },
            onIntroductionLinkClick = {},
        )
    }
}
