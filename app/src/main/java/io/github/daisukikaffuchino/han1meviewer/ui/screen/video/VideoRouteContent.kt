package io.github.daisukikaffuchino.han1meviewer.ui.screen.video

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.VIDEO_COMMENT_PREFIX
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeInfo
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.han1meviewer.ui.bridge.VideoPageHost
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.CommentViewModel
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.VideoViewModel
import io.github.daisukikaffuchino.utils.application
import kotlinx.coroutines.launch

@Composable
fun VideoRouteContent(
    videoCode: String,
    videoState: UiState<*>,
    videoViewModel: VideoViewModel,
    commentViewModel: CommentViewModel,
    fromDownload: Boolean,
    initialCommentId: String? = null,
    initialReplyId: String? = null,
    pendingDownloadPrompt: DownloadPromptState?,
    onPendingDownloadPromptChange: (DownloadPromptState?) -> Unit,
    onRetry: () -> Unit,
    onOpenVideo: (HanimeInfo) -> Unit,
    onOpenArtist: (io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeVideo.Artist) -> Unit,
    onNavigateToSearch: (String) -> Unit,
    onToggleSubscribe: (io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeVideo.Artist) -> Unit,
    onToggleFavorite: (io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeVideo) -> Unit,
    onRequestManageMyList: (() -> Unit) -> Unit,
    onRateVideo: (io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeVideo, Boolean) -> Unit,
    onManageMyList: (io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeVideo.MyList?, List<Boolean>) -> Unit,
    onQuickCheckIn: (io.github.daisukikaffuchino.han1meviewer.logic.entity.CheckInRecordEntity) -> Unit,
    onPrepareDownload: (String, io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeVideo?) -> Unit,
    onConfirmDownloadPrompt: (io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeVideo?, Boolean) -> Unit,
    onRequestOpenOfficialDownloadPage: () -> Unit,
    onOpenWebPage: () -> Unit,
    onOpenOriginalComic: (String) -> Unit,
    onOpenShare: (String, String) -> Unit,
    onCopyText: (String) -> Unit,
    onIntroductionLinkClick: (String) -> Unit,
    stringLongPressShare: String,
    pageHost: VideoPageHost,
) {
    val hostUiState by videoViewModel.videoHostUiStateFlow.collectAsStateWithLifecycle()
    val settings by SettingsRepository.settings.collectAsStateWithLifecycle()
    val disableComments = settings.disableComments
    var initialCommentTabApplied by rememberSaveable(videoCode, initialCommentId, initialReplyId) {
        mutableStateOf(false)
    }
    val tabs = remember(disableComments, hostUiState.commentBadgeCount, fromDownload) {
        buildList {
            add(VideoTabItem(R.string.introduction))
            if (!fromDownload && !disableComments) {
                add(VideoTabItem(R.string.comment, badgeCount = hostUiState.commentBadgeCount))
            }
        }
    }

    // 评论加载与角标同步上提到 VideoRouteContent：
    // 角标优先取影片页解析出的评论总数（#tab-comments-count）：
    // 2025-11 改版后评论分批加载（每批 100 条），列表大小只是已加载条数，
    // 大于 100 时用 size 会错误地显示 100。
    LaunchedEffect(videoCode, fromDownload, disableComments) {
        if (fromDownload || disableComments) return@LaunchedEffect
        commentViewModel.code = videoCode
        commentViewModel.getCommentIfNeeded(VIDEO_COMMENT_PREFIX, videoCode)
        launch {
            videoViewModel.hanimeVideoFlow.collect { video ->
                val total = video?.commentCount
                if (total != null && total > 0) {
                    videoViewModel.setCommentBadgeCount(total)
                }
            }
        }
        launch {
            // 發表評論成功後，響應帶新的評論總數，直接更新角標
            commentViewModel.postCommentFlow.collect { state ->
                val count = (state as? UiState.Success)?.data?.commentCount
                if (count != null && count > 0) {
                    videoViewModel.setCommentBadgeCount(count)
                }
            }
        }
        commentViewModel.videoCommentStateFlow.collect { state ->
            if (state is UiState.Success) {
                commentViewModel.currentUserId = state.data.currentUserId
                // 影片页总数可用时不覆盖；下载播放等无总数的场景退回列表大小
                val pageTotal = videoViewModel.hanimeVideoFlow.value?.commentCount
                if (pageTotal == null || pageTotal <= 0) {
                    videoViewModel.setCommentBadgeCount(state.data.videoComment.size)
                }
            }
        }
    }

    // 必须在 getCommentIfNeeded 之后发起定位：否则首次进场时 getComment 会把先发起的 focusJob 取消。
    LaunchedEffect(videoCode, fromDownload, disableComments, initialCommentId, initialReplyId) {
        if (fromDownload || disableComments || initialCommentId.isNullOrBlank()) return@LaunchedEffect
        commentViewModel.code = videoCode
        commentViewModel.getCommentIfNeeded(VIDEO_COMMENT_PREFIX, videoCode)
        if (!initialCommentTabApplied) {
            initialCommentTabApplied = true
            videoViewModel.setSelectedTabIndex(videoCode, 1)
        }
        commentViewModel.focusComment(initialCommentId, initialReplyId)
    }

    VideoScreen(
        state = videoState,
        onRetry = onRetry,
    ) {
        VideoTabsContent(
            tabs = tabs,
            selectedTabIndex = hostUiState.selectedTabIndex,
            onSelectedTabChange = { videoViewModel.setSelectedTabIndex(videoCode, it) },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            if (page == 0) {
                RenderVideoIntroductionContent(
                    videoCode = videoCode,
                    viewModel = videoViewModel,
                    pendingDownloadPrompt = pendingDownloadPrompt,
                    onPendingDownloadPromptChange = onPendingDownloadPromptChange,
                    onOpenVideo = onOpenVideo,
                    onOpenArtist = onOpenArtist,
                    onNavigateToSearch = onNavigateToSearch,
                    onToggleSubscribe = onToggleSubscribe,
                    onToggleFavorite = onToggleFavorite,
                    onRequestManageMyList = onRequestManageMyList,
                    onRateVideo = onRateVideo,
                    onManageMyList = onManageMyList,
                    onQuickCheckIn = onQuickCheckIn,
                    onPrepareDownload = onPrepareDownload,
                    onConfirmDownloadPrompt = onConfirmDownloadPrompt,
                    onRequestOpenOfficialDownloadPage = onRequestOpenOfficialDownloadPage,
                    onOpenWebPage = onOpenWebPage,
                    onOpenOriginalComic = onOpenOriginalComic,
                    onOpenShare = onOpenShare,
                    onCopyText = onCopyText,
                    onIntroductionLinkClick = onIntroductionLinkClick,
                    stringLongPressShare = stringLongPressShare,
                )
            } else {
                RenderVideoCommentContent(
                    videoCode = videoCode,
                    viewModel = commentViewModel,
                    reportMessages = remember { kotlinx.coroutines.flow.MutableSharedFlow() },
                    getMessageText = { message ->
                        if (message.args.isNotEmpty()) {
                            application.getString(message.resId, *message.args.toTypedArray())
                        } else {
                            application.getString(message.resId)
                        }
                    },
                )
            }
        }
    }
}