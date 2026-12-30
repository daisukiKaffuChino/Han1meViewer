package io.github.daisukikaffuchino.han1meviewer.ui.screen.video

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import io.github.daisukikaffuchino.han1meviewer.ui.component.HanimeModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository.isAlreadyLogin
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.VIDEO_COMMENT_PREFIX
import io.github.daisukikaffuchino.han1meviewer.getHanimeShareText
import io.github.daisukikaffuchino.han1meviewer.logic.entity.CheckInRecordEntity
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeInfo
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeVideo
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.han1meviewer.ui.theme.HanimeDefaults
import io.github.daisukikaffuchino.han1meviewer.ui.theme.HanimeTheme
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.CommentViewModel
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.VideoViewModel
import io.github.daisukikaffuchino.utils.SonnerToast
import io.github.daisukikaffuchino.utils.application
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState

@Composable
fun RenderVideoIntroductionContent(
    videoCode: String,
    viewModel: VideoViewModel,
    pendingDownloadPrompt: DownloadPromptState?,
    onPendingDownloadPromptChange: (DownloadPromptState?) -> Unit,
    onOpenVideo: (HanimeInfo) -> Unit,
    onOpenArtist: (HanimeVideo.Artist) -> Unit,
    onNavigateToSearch: (String) -> Unit,
    onToggleSubscribe: (HanimeVideo.Artist) -> Unit,
    onToggleFavorite: (HanimeVideo) -> Unit,
    onRequestManageMyList: (() -> Unit) -> Unit,
    onRateVideo: (HanimeVideo, Boolean) -> Unit,
    onManageMyList: (HanimeVideo.MyList?, List<Boolean>) -> Unit,
    onQuickCheckIn: (CheckInRecordEntity) -> Unit,
    onPrepareDownload: (String, HanimeVideo?) -> Unit,
    onConfirmDownloadPrompt: (HanimeVideo?, Boolean) -> Unit,
    onRequestOpenOfficialDownloadPage: () -> Unit,
    onOpenWebPage: () -> Unit,
    onOpenOriginalComic: (String) -> Unit,
    onOpenShare: (String, String) -> Unit,
    onCopyText: (String) -> Unit,
    onIntroductionLinkClick: (String) -> Unit,
    stringLongPressShare: String,
) {
    val videoState = viewModel.hanimeVideoStateFlow.collectAsStateWithLifecycle().value
    val video = viewModel.displayVideoFlow.collectAsStateWithLifecycle().value
    val hideRelatedInIntro by remember(viewModel) {
        viewModel.videoHostUiStateFlow
            .map { it.hideRelatedInIntro }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = viewModel.videoHostUiStateFlow.collectAsState().value.hideRelatedInIntro)
    val checkInEnabled by SettingsRepository.checkInEnabledFlow.collectAsStateWithLifecycle()
    val videoShareText = video?.title?.let { title ->
        getHanimeShareText(title, videoCode)
    }.orEmpty()
    val introScrollState = viewModel.getIntroScrollState(videoCode)

    HanimeTheme {
        VideoIntroductionScreen(
            video = video,
            state = videoState,
            fromDownload = viewModel.fromDownload,
            hideRelatedInIntro = hideRelatedInIntro,
            playlistInitialIndex = viewModel.getPlaylistFirstVisibleIndex(videoCode),
            introFirstVisibleItemIndex = introScrollState.firstVisibleItemIndex,
            introFirstVisibleItemScrollOffset = introScrollState.firstVisibleItemScrollOffset,
            downloadPrompt = pendingDownloadPrompt,
            onRetry = { viewModel.getHanimeVideo(videoCode) },
            onOpenVideo = onOpenVideo,
            onOpenArtist = onOpenArtist,
            onNavigateToSearch = { tag ->
                onNavigateToSearch(viewModel.resolveTagSearchKey(tag))
            },
            onToggleSubscribe = onToggleSubscribe,
            onToggleFavorite = { video?.let(onToggleFavorite) },
            onRequestManageMyList = onRequestManageMyList,
            onRateVideo = { isPositive ->
                video?.let { onRateVideo(it, isPositive) }
            },
            onManageMyList = { _, selectedStates ->
                onManageMyList(video?.myList, selectedStates)
            },
            checkInEnabled = checkInEnabled,
            onQuickCheckIn = onQuickCheckIn,
            onPrepareDownload = { quality ->
                onPrepareDownload(quality, video)
            },
            onDismissDownloadPrompt = {
                onPendingDownloadPromptChange(null)
            },
            onConfirmDownloadPrompt = { autoCreateGroup ->
                onConfirmDownloadPrompt(video, autoCreateGroup)
            },
            onRequestOpenOfficialDownloadPage = onRequestOpenOfficialDownloadPage,
            onShare = {
                onOpenShare(videoShareText, stringLongPressShare)
            },
            onCopyShareText = {
                if (videoShareText.isNotBlank()) {
                    onCopyText(videoShareText)
                }
            },
            onOpenWebPage = onOpenWebPage,
            onOpenOriginalComic = video?.originalComic
                ?.takeIf { it.isNotBlank() }
                ?.let { comicLink -> { onOpenOriginalComic(comicLink) } },
            onShowAllPlaylist = if (!viewModel.fromDownload && video?.playlist != null) {
                {}
            } else {
                null
            },
            onPlaylistScrollChange = { index ->
                viewModel.setPlaylistFirstVisibleIndex(videoCode, index)
            },
            onIntroductionScrollChange = { index, offset ->
                viewModel.setIntroScrollState(videoCode, index, offset)
            },
            onIntroductionLinkClick = onIntroductionLinkClick,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RenderVideoCommentContent(
    videoCode: String,
    viewModel: CommentViewModel,
    reportMessages: MutableSharedFlow<CommentMessage>,
    getMessageText: (CommentViewModel.Message) -> String,
) {
    val commentUiState = remember(videoCode) {
        viewModel.getCommentUiState(videoCode)
    }
    val focusReady by viewModel.focusReady.collectAsStateWithLifecycle()
    var childCommentId by remember { mutableStateOf(commentUiState.childCommentId) }
    val childSheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(
            SheetValue.Hidden,
            SheetValue.PartiallyExpanded,
            SheetValue.Expanded,
        ),
    )
    val scope = rememberCoroutineScope()
    val canLoadMoreComments by viewModel.hasMoreCommentsFlow.collectAsStateWithLifecycle()

    LaunchedEffect(focusReady) {
        val target = focusReady ?: return@LaunchedEffect
        if (target.replyId != null) {
            // 先丢掉上一个父评论的旧回复，再打开面板；面板进场后自行请求当前回复。
            viewModel.prepareCommentReply(target.commentId)
            childCommentId = target.commentId
            viewModel.setChildCommentId(videoCode, target.commentId)
        }
    }

    // 發評論/回覆成功的反饋與兜底刷新：
    // 正常路徑下新評論由 ViewModel 本地插入（網站響應自帶渲染 HTML），
    // 不重新拉取——評論超過一批（100 條）時新評論不一定在第一頁，
    // 盲目刷新反而看不到自己的評論，還會丟掉已加載的分頁。
    LaunchedEffect(videoCode) {
        viewModel.postCommentFlow.collect { state ->
            when (state) {
                is UiState.Success -> {
                    SonnerToast.success(R.string.comment_post_success)
                    if (state.data.comment == null) {
                        viewModel.getComment(VIDEO_COMMENT_PREFIX, videoCode)
                    }
                }

                is UiState.Error -> SonnerToast.error(
                    state.throwable.message ?: application.getString(R.string.send_failed)
                )

                UiState.Loading, UiState.Empty -> Unit
            }
        }
    }
    LaunchedEffect(videoCode) {
        viewModel.postReplyFlow.collect { state ->
            when (state) {
                is UiState.Success -> {
                    SonnerToast.success(R.string.reply_post_success)
                    if (state.data.comment == null) {
                        viewModel.getComment(VIDEO_COMMENT_PREFIX, videoCode)
                    }
                }

                is UiState.Error -> SonnerToast.error(
                    state.throwable.message ?: application.getString(R.string.send_failed)
                )

                UiState.Loading, UiState.Empty -> Unit
            }
        }
    }

    HanimeTheme {
        // 评论数据请求与角标收集已上提到 VideoRouteContent：
        // 影片页总数（#tab-comments-count）优先，避免分批加载时被单页条数覆盖。

        childCommentId?.let { currentCommentId ->
            HanimeModalBottomSheet(
                onDismissRequest = {
                    if (focusReady?.commentId == currentCommentId && focusReady?.replyId != null) {
                        viewModel.consumeFocus()
                    }
                    childCommentId = null
                    viewModel.setChildCommentId(videoCode, null)
                    viewModel.clearVideoReplyList()
                },
                sheetState = childSheetState,
                containerColor = HanimeDefaults.Colors.pageSurface,
            ) {
                LaunchedEffect(currentCommentId) {
                    viewModel.getCommentReply(currentCommentId)
                }
                val childReportFlow = remember(viewModel.reportMessage) {
                    viewModel.reportMessage.map { message ->
                        val text = if (message.args.isNotEmpty()) {
                            application.getString(
                                message.resId,
                                *message.args.toTypedArray()
                            )
                        } else {
                            application.getString(message.resId)
                        }
                        CommentMessage(text)
                    }
                }
                ChildCommentScreen(
                    commentsFlow = viewModel.videoReplyFlow,
                    commentStateFlow = viewModel.videoReplyStateFlow,
                    reportMessageFlow = childReportFlow,
                    postReplyStateFlow = viewModel.postReplyFlow,
                    commentLikeStateFlow = viewModel.commentLikeFlow,
                    reportReasons = viewModel.reportReason,
                    isAlreadyLogin = isAlreadyLogin,
                    onRefresh = { viewModel.getCommentReply(currentCommentId) },
                    onReply = { _, text ->
                        viewModel.postReply(currentCommentId, text)
                    },
                    onReport = { comment, reason ->
                        viewModel.reportComment(
                            reason.reasonKey ?: reason.value,
                            viewModel.currentUserId,
                            "${SettingsRepository.baseUrl}watch?v=${videoCode}",
                            comment.reportableType,
                            comment.reportableId,
                        )
                    },
                    onThumbUp = { comment ->
                        viewModel.likeChildComment(
                            true,
                            0,
                            comment,
                            likeCommentStatus = comment.post.likeCommentStatus,
                        )
                    },
                    onThumbDown = { comment ->
                        viewModel.likeChildComment(
                            false,
                            0,
                            comment,
                            unlikeCommentStatus = comment.post.unlikeCommentStatus,
                        )
                    },
                    onCommentLikeSuccess = viewModel::handleCommentLike,
                    onReplyStateChange = { isReplying ->
                        if (isReplying) {
                            scope.launch { childSheetState.expand() }
                        }
                    },
                    focusedReplyId = focusReady?.takeIf { it.commentId == currentCommentId }?.replyId,
                    onFocusConsumed = viewModel::consumeFocus,
                    onFocusTargetMissing = viewModel::onFocusTargetMissing,
                )
            }
        }

        val sharedReportFlow = remember(reportMessages) { reportMessages.asSharedFlow() }
        CommentScreen(
            commentsFlow = viewModel.videoCommentFlow,
            commentStateFlow = viewModel.videoCommentStateFlow,
            reportMessageFlow = sharedReportFlow,
            currentSortType = viewModel.currentSortType,
            reportReasons = viewModel.reportReason,
            isPreviewCommentPrefetched = false,
            isAlreadyLogin = isAlreadyLogin,
            onRefresh = { viewModel.getComment(VIDEO_COMMENT_PREFIX, videoCode) },
            onReply = { comment, text ->
                if (!isAlreadyLogin) return@CommentScreen
                val replyTargetId = comment.replyTargetIdOrNull
                if (replyTargetId == null) {
                    scope.launch {
                        reportMessages.emit(CommentMessage(getMessageText(CommentViewModel.Message(R.string.there_is_a_small_issue))))
                    }
                    return@CommentScreen
                }
                viewModel.postReply(replyTargetId, text)
            },
            onReport = { comment, reason ->
                viewModel.reportComment(
                    reason.reasonKey ?: reason.value,
                    viewModel.currentUserId,
                    "${SettingsRepository.baseUrl}watch?v=${videoCode}",
                    comment.reportableType,
                    comment.reportableId,
                )
            },
            onThumbUp = { comment ->
                if (!isAlreadyLogin) return@CommentScreen
                if (comment.isChildComment) {
                    viewModel.likeChildComment(
                        true,
                        0,
                        comment,
                        likeCommentStatus = comment.post.likeCommentStatus,
                    )
                } else {
                    viewModel.likeComment(
                        true,
                        0,
                        comment,
                        likeCommentStatus = comment.post.likeCommentStatus,
                    )
                }
            },
            onThumbDown = { comment ->
                if (!isAlreadyLogin) return@CommentScreen
                if (comment.isChildComment) {
                    viewModel.likeChildComment(
                        false,
                        0,
                        comment,
                        unlikeCommentStatus = comment.post.unlikeCommentStatus,
                    )
                } else {
                    viewModel.likeComment(
                        false,
                        0,
                        comment,
                        unlikeCommentStatus = comment.post.unlikeCommentStatus,
                    )
                }
            },
            onViewMoreReplies = { comment ->
                val replyTargetId = comment.replyTargetIdOrNull
                if (replyTargetId == null) {
                    scope.launch {
                        reportMessages.emit(CommentMessage(getMessageText(CommentViewModel.Message(R.string.there_is_a_small_issue))))
                    }
                    return@CommentScreen
                }
                childCommentId = replyTargetId
                viewModel.setChildCommentId(videoCode, replyTargetId)
            },
            onSortChange = { viewModel.setSortType(it) },
            onComposeComment = {
                viewModel.currentUserId?.let { id ->
                    viewModel.postComment(id, videoCode, VIDEO_COMMENT_PREFIX, it)
                } ?: scope.launch {
                    reportMessages.emit(CommentMessage(getMessageText(CommentViewModel.Message(R.string.there_is_a_small_issue))))
                }
            },
            canLoadMore = canLoadMoreComments,
            onLoadMore = { viewModel.loadMoreComments() },
            initialFirstVisibleItemIndex = commentUiState.firstVisibleItemIndex,
            initialFirstVisibleItemScrollOffset = commentUiState.firstVisibleItemScrollOffset,
            onCommentScrollChange = { index, offset ->
                viewModel.setCommentScrollState(videoCode, index, offset)
            },
            focusedCommentId = focusReady?.commentId,
            consumeFocusAfterScroll = focusReady?.replyId == null,
            onFocusConsumed = viewModel::consumeFocus,
            onFocusTargetMissing = viewModel::onFocusTargetMissing,
        )
    }
}
