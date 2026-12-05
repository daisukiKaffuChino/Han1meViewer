package io.github.daisukikaffuchino.han1meviewer.ui.navigation.main

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import io.github.daisukikaffuchino.han1meviewer.ui.component.FilledIconButton
import io.github.daisukikaffuchino.han1meviewer.ui.component.HanimeModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.daisukikaffuchino.han1meviewer.PREVIEW_COMMENT_PREFIX
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.han1meviewer.ui.activity.MainActivity
import io.github.daisukikaffuchino.han1meviewer.ui.component.appbar.HanimeScaffold
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.currentDateCode as currentMonthCode
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.shiftMonthCode
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.toNormalDateLabel
import io.github.daisukikaffuchino.han1meviewer.ui.screen.video.ChildCommentScreen
import io.github.daisukikaffuchino.han1meviewer.ui.screen.video.CommentMessage
import io.github.daisukikaffuchino.han1meviewer.ui.screen.video.CommentScreen
import io.github.daisukikaffuchino.han1meviewer.ui.theme.HanimeDefaults
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.CommentViewModel
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.PreviewCommentPrefetcher
import io.github.daisukikaffuchino.utils.SonnerToast
import io.github.daisukikaffuchino.utils.application
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewCommentRouteScreen(
    activity: MainActivity,
    route: PreviewCommentRoute,
    onBack: () -> Unit,
) {
    val viewModel: CommentViewModel = viewModel(viewModelStoreOwner = activity)
    val comments = viewModel.videoCommentFlow
    val commentState = viewModel.videoCommentStateFlow
    val currentMonth = remember { currentMonthCode() }
    var currentDateCode by rememberSaveable { mutableStateOf(route.dateCode) }
    val currentDateLabel = remember(currentDateCode) { toNormalDateLabel(currentDateCode) }
    val commentUiState = remember(currentDateCode) {
        viewModel.getCommentUiState(currentDateCode)
    }
    var childCommentId by rememberSaveable { mutableStateOf(commentUiState.childCommentId) }
    var initialPrefetchConsumed by rememberSaveable { mutableStateOf(false) }

    fun shiftCommentMonth(delta: Int) {
        val targetDateCode = shiftMonthCode(currentDateCode, delta)
        if (targetDateCode == currentDateCode) return
        if (targetDateCode > currentMonth) return
        childCommentId = null
        viewModel.setChildCommentId(targetDateCode, null)
        viewModel.clearVideoReplyList()
        viewModel.clearCommentData()
        viewModel.code = targetDateCode
        currentDateCode = targetDateCode
    }

    val childSheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(
            SheetValue.Hidden,
            SheetValue.PartiallyExpanded,
            SheetValue.Expanded,
        ),
    )
    val scope = rememberCoroutineScope()
    val prefetchedComments = PreviewCommentPrefetcher.here(viewModel)
        .commentFlow
        .collectAsStateWithLifecycle()
        .value
    val hasPrefetchedComments = prefetchedComments.isNotEmpty() &&
            viewModel.lastCommentCode == route.dateCode
    val reportMessages = remember { kotlinx.coroutines.flow.MutableSharedFlow<CommentMessage>() }
    val canLoadMoreComments by viewModel.hasMoreCommentsFlow.collectAsStateWithLifecycle()

    LaunchedEffect(currentDateCode) {
        viewModel.code = currentDateCode
        if (!initialPrefetchConsumed &&
            currentDateCode == route.dateCode &&
            hasPrefetchedComments
        ) {
            initialPrefetchConsumed = true
        } else {
            initialPrefetchConsumed = true
            viewModel.getComment(PREVIEW_COMMENT_PREFIX, currentDateCode)
        }
    }

    DisposableEffect(Unit) {
        PreviewCommentPrefetcher.here(viewModel)
            .tag(PreviewCommentPrefetcher.Scope.PREVIEW_COMMENT_ACTIVITY)
        onDispose {
            PreviewCommentPrefetcher.bye(PreviewCommentPrefetcher.Scope.PREVIEW_COMMENT_ACTIVITY)
        }
    }

    LaunchedEffect(Unit) {
        commentState.collect { state ->
            if (state is UiState.Success) {
                viewModel.currentUserId = state.data.currentUserId
            }
        }
    }

    LaunchedEffect(currentDateCode) {
        viewModel.postCommentFlow.collect { state ->
            when (state) {
                is UiState.Success -> {
                    SonnerToast.success(R.string.comment_post_success)
                    // 新評論已由 ViewModel 本地插入；僅當響應解析失敗時退回刷新
                    if (state.data.comment == null) {
                        viewModel.getComment(PREVIEW_COMMENT_PREFIX, currentDateCode)
                    }
                }

                is UiState.Error -> SonnerToast.error(
                    state.throwable.message ?: activity.getString(R.string.send_failed)
                )

                UiState.Loading, UiState.Empty -> Unit
            }
        }
    }

    LaunchedEffect(currentDateCode) {
        viewModel.postReplyFlow.collect { state ->
            when (state) {
                is UiState.Success -> {
                    SonnerToast.success(R.string.reply_post_success)
                    if (state.data.comment == null) {
                        viewModel.getComment(PREVIEW_COMMENT_PREFIX, currentDateCode)
                    }
                }

                is UiState.Error -> SonnerToast.error(
                    state.throwable.message ?: activity.getString(R.string.send_failed)
                )

                UiState.Loading, UiState.Empty -> Unit
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.commentLikeFlow.collect { state ->
            if (state is UiState.Success) {
                viewModel.handleCommentLike(state.data)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.reportMessage.collect { msg ->
            val text = if (msg.args.isNotEmpty()) {
                activity.getString(msg.resId, *msg.args.toTypedArray())
            } else {
                activity.getString(msg.resId)
            }
            reportMessages.emit(CommentMessage(text))
        }
    }

    childCommentId?.let { currentCommentId ->
        HanimeModalBottomSheet(
            onDismissRequest = {
                childCommentId = null
                viewModel.setChildCommentId(currentDateCode, null)
                viewModel.clearVideoReplyList()
            },
            sheetState = childSheetState,
            containerColor = HanimeDefaults.Colors.pageSurface,
        ) {
            LaunchedEffect(currentCommentId) {
                viewModel.getCommentReply(currentCommentId)
            }
            val mappedReportFlow = remember(viewModel.reportMessage) {
                viewModel.reportMessage.map { message ->
                    val text = if (message.args.isNotEmpty()) {
                        application.getString(message.resId, *message.args.toTypedArray())
                    } else {
                        application.getString(message.resId)
                    }
                    CommentMessage(text)
                }
            }
            ChildCommentScreen(
                commentsFlow = viewModel.videoReplyFlow,
                commentStateFlow = viewModel.videoReplyStateFlow,
                reportMessageFlow = mappedReportFlow,
                postReplyStateFlow = viewModel.postReplyFlow,
                commentLikeStateFlow = viewModel.commentLikeFlow,
                reportReasons = viewModel.reportReason,
                isAlreadyLogin = SettingsRepository.isAlreadyLogin,
                onRefresh = { viewModel.getCommentReply(currentCommentId) },
                onReply = { _, text ->
                    viewModel.postReply(currentCommentId, text)
                },
                onReport = { comment, reason ->
                    viewModel.reportComment(
                        reason.reasonKey ?: reason.value,
                        viewModel.currentUserId,
                        // 新番預告評論的檢舉應跳回對應月份的預告頁，而非 watch 頁
                        "${SettingsRepository.baseUrl}previews/$currentDateCode",
                        comment.reportableType,
                        comment.reportableId,
                    )
                },
                onThumbUp = { comment ->
                    viewModel.likeChildComment(
                        true, 0, comment,
                        likeCommentStatus = comment.post.likeCommentStatus,
                    )
                },
                onThumbDown = { comment ->
                    viewModel.likeChildComment(
                        false, 0, comment,
                        unlikeCommentStatus = comment.post.unlikeCommentStatus,
                    )
                },
                onCommentLikeSuccess = viewModel::handleCommentLike,
                onReplyStateChange = { isReplying ->
                    if (isReplying) {
                        scope.launch { childSheetState.expand() }
                    }
                },
            )
        }
    }

    HanimeScaffold(
        title = stringResource(R.string.latest_hanime_comment, currentDateLabel),
        onBack = onBack,
        actions = {
            FilledIconButton(onClick = { shiftCommentMonth(-1) }) {
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_left),
                    contentDescription = stringResource(R.string.previous_month),
                )
            }
            FilledIconButton(
                onClick = { shiftCommentMonth(1) },
                enabled = currentDateCode < currentMonth,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = stringResource(R.string.next_month),
                )
            }
        },
    ) { paddingValues ->
        key(currentDateCode) {
            CommentScreen(
                commentsFlow = comments,
                commentStateFlow = commentState,
                reportMessageFlow = reportMessages,
                currentSortType = viewModel.currentSortType,
                reportReasons = viewModel.reportReason,
                isPreviewCommentPrefetched = hasPrefetchedComments,
                isAlreadyLogin = SettingsRepository.isAlreadyLogin,
                onRefresh = { viewModel.getComment(PREVIEW_COMMENT_PREFIX, currentDateCode) },
                onReply = { comment, text ->
                    if (!SettingsRepository.isAlreadyLogin) return@CommentScreen
                    val replyTargetId = comment.replyTargetIdOrNull
                    if (replyTargetId == null) {
                        scope.launch {
                            reportMessages.emit(CommentMessage(activity.getString(R.string.there_is_a_small_issue)))
                        }
                        return@CommentScreen
                    }
                    viewModel.postReply(replyTargetId, text)
                },
                onReport = { comment, reason ->
                    viewModel.reportComment(
                        reason.reasonKey ?: reason.value,
                        viewModel.currentUserId,
                        // 新番預告評論的檢舉應跳回對應月份的預告頁，而非 watch 頁
                        "${SettingsRepository.baseUrl}previews/$currentDateCode",
                        comment.reportableType,
                        comment.reportableId,
                    )
                },
                onThumbUp = { comment ->
                    if (!SettingsRepository.isAlreadyLogin) return@CommentScreen
                    if (comment.isChildComment) {
                        viewModel.likeChildComment(
                            true,
                            0,
                            comment,
                            likeCommentStatus = comment.post.likeCommentStatus
                        )
                    } else {
                        viewModel.likeComment(
                            true,
                            0,
                            comment,
                            likeCommentStatus = comment.post.likeCommentStatus
                        )
                    }
                },
                onThumbDown = { comment ->
                    if (!SettingsRepository.isAlreadyLogin) return@CommentScreen
                    if (comment.isChildComment) {
                        viewModel.likeChildComment(
                            false,
                            0,
                            comment,
                            unlikeCommentStatus = comment.post.unlikeCommentStatus
                        )
                    } else {
                        viewModel.likeComment(
                            false,
                            0,
                            comment,
                            unlikeCommentStatus = comment.post.unlikeCommentStatus
                        )
                    }
                },
                onViewMoreReplies = { comment ->
                    comment.replyTargetIdOrNull?.let {
                        childCommentId = it
                        viewModel.setChildCommentId(currentDateCode, it)
                    }
                },
                onSortChange = viewModel::setSortType,
                canLoadMore = canLoadMoreComments,
                onLoadMore = { viewModel.loadMoreComments() },
                onComposeComment = { text ->
                    viewModel.currentUserId?.let { id ->
                        viewModel.postComment(id, currentDateCode, PREVIEW_COMMENT_PREFIX, text)
                    } ?: scope.launch {
                        reportMessages.emit(CommentMessage(activity.getString(R.string.there_is_a_small_issue)))
                    }
                },
                listContentPadding = PaddingValues(vertical = 8.dp),
                initialFirstVisibleItemIndex = commentUiState.firstVisibleItemIndex,
                initialFirstVisibleItemScrollOffset = commentUiState.firstVisibleItemScrollOffset,
                onCommentScrollChange = { index, offset ->
                    viewModel.setCommentScrollState(currentDateCode, index, offset)
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
            )
        }
    }
}
