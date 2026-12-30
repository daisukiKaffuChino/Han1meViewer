package io.github.daisukikaffuchino.han1meviewer.ui.screen.comment

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserCommentHistoryFilter
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserCommentHistoryItem
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserCommentHistoryKind
import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.han1meviewer.ui.component.CardContainerSurface
import io.github.daisukikaffuchino.han1meviewer.ui.component.LoadMoreFooter
import io.github.daisukikaffuchino.han1meviewer.ui.component.PageContent
import io.github.daisukikaffuchino.han1meviewer.ui.component.SelectableTag
import io.github.daisukikaffuchino.han1meviewer.ui.component.content.EmptyContent
import io.github.daisukikaffuchino.han1meviewer.ui.component.content.ErrorContent
import io.github.daisukikaffuchino.han1meviewer.ui.preview.ComponentPreview
import io.github.daisukikaffuchino.han1meviewer.ui.screen.rememberRandomLoadingHint
import io.github.daisukikaffuchino.han1meviewer.ui.theme.HanimeDefaults
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.UserCommentHistoryViewModel
import io.github.daisukikaffuchino.han1meviewer.util.DisplayTextLocalizer
import io.github.daisukikaffuchino.han1meviewer.util.toUiMessage
import io.github.daisukikaffuchino.utils.VibrationUtil
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UserCommentHistoryTabContent(
    viewModel: UserCommentHistoryViewModel,
    onOpenCommentTarget: (videoCode: String, commentId: String?, replyId: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pagedState by viewModel.pagedState.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val hasMoreOnServer by viewModel.hasMoreOnServer.collectAsStateWithLifecycle()

    val items = pagedState.items
    val uiState = pagedState.uiState
    val canLoadMore = pagedState.canLoadMore && hasMoreOnServer
    val listState = rememberLazyListState()
    val refreshState = rememberPullToRefreshState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val loadingHint = rememberRandomLoadingHint()
    var filterBarVisible by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(listState) {
        var previousIndex = listState.firstVisibleItemIndex
        var previousOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.distinctUntilChanged().collect { (currentIndex, currentOffset) ->
            filterBarVisible = when {
                !listState.canScrollBackward -> true
                currentIndex < previousIndex -> true
                currentIndex > previousIndex -> false
                currentOffset < previousOffset -> true
                currentOffset > previousOffset -> false
                else -> filterBarVisible
            }
            previousIndex = currentIndex
            previousOffset = currentOffset
        }
    }

    LaunchedEffect(canLoadMore, listState, items.size) {
        if (!canLoadMore) return@LaunchedEffect
        snapshotFlow {
            val layout = listState.layoutInfo
            val lastVisibleIndex = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisibleIndex to layout.totalItemsCount
        }.distinctUntilChanged().collect { (lastVisibleIndex, totalItemsCount) ->
            if (totalItemsCount > 0 && lastVisibleIndex >= totalItemsCount - 4) {
                viewModel.loadMore()
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = filterBarVisible,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            UserCommentHistoryFilterRow(
                selected = filter,
                onSelected = { targetFilter ->
                    if (targetFilter != filter) {
                        filterBarVisible = true
                        viewModel.setFilter(targetFilter)
                        scope.launch { listState.scrollToItem(0) }
                    }
                },
            )
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { viewModel.refresh(isUserRefresh = true) },
            state = refreshState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = refreshState,
                    isRefreshing = isRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
        ) {
            val isFirstPageLoading = uiState is PagedUiState.Loading && items.isEmpty()
            val isFirstPageError = uiState is PagedUiState.Error && items.isEmpty()
            val errorMessage = (uiState as? PagedUiState.Error)?.throwable?.toUiMessage(context).orEmpty()
            val footerState = when {
                uiState is PagedUiState.Success && !hasMoreOnServer -> PagedUiState.NoMoreData
                else -> uiState
            }

            PageContent(
                isLoading = isFirstPageLoading,
                isError = isFirstPageError,
                isEmpty = items.isEmpty() && !isFirstPageLoading && !isFirstPageError,
                loadingMessage = loadingHint,
                errorMessage = errorMessage,
                onRetry = { viewModel.refresh(isUserRefresh = false) },
                error = {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        ErrorContent(
                            title = stringResource(R.string.load_failed_retry),
                            message = errorMessage,
                            onRetry = { viewModel.refresh(isUserRefresh = false) },
                        )
                    }
                },
                empty = {
                    EmptyContent(hint = stringResource(R.string.no_comment_history))
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(items, key = { it.stableKey }) { item ->
                        UserCommentHistoryCard(
                            item = item,
                            onClick = item.videoCode?.let { videoCode ->
                                { onOpenCommentTarget(videoCode, item.commentId, item.replyId) }
                            },
                        )
                    }
                    item(key = "load_more_footer") {
                        LoadMoreFooter(
                            state = footerState,
                            isLoadingMore = pagedState.isLoadingMore,
                            onRetry = viewModel::retry,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UserCommentHistoryFilterRow(
    selected: UserCommentHistoryFilter,
    onSelected: (UserCommentHistoryFilter) -> Unit,
) {
    val view = LocalView.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        UserCommentHistoryFilter.entries.forEach { filter ->
            val label = when (filter) {
                UserCommentHistoryFilter.ALL -> R.string.comment_filter_all
                UserCommentHistoryFilter.COMMENT -> R.string.comment
                UserCommentHistoryFilter.REPLY -> R.string.reply
            }
            SelectableTag(
                text = stringResource(label),
                selected = filter == selected,
                onClick = {
                    VibrationUtil.performHapticFeedback(view)
                    onSelected(filter)
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UserCommentHistoryCard(
    item: UserCommentHistoryItem,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (onClick != null) {
        CardContainerSurface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shapes = HanimeDefaults.cardShapes(),
        ) {
            UserCommentHistoryCardContent(item)
        }
    } else {
        // 网站部分记录链接为 "#"，仅展示内容，不提供点击交互。
        CardContainerSurface(
            modifier = modifier.fillMaxWidth(),
            shape = HanimeDefaults.Corners.large,
        ) {
            UserCommentHistoryCardContent(item)
        }
    }
}

@Composable
private fun UserCommentHistoryCardContent(
    item: UserCommentHistoryItem,
) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val isReply = item.kind == UserCommentHistoryKind.REPLY
    val accentColor = if (isReply) colors.tertiary else colors.primary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 类型与时间
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = if (isReply) colors.tertiaryContainer else colors.primaryContainer,
            ) {
                Icon(
                    painter = painterResource(
                        if (isReply) R.drawable.ic_reply else R.drawable.ic_comment
                    ),
                    contentDescription = null,
                    tint = if (isReply) colors.onTertiaryContainer else colors.onPrimaryContainer,
                    modifier = Modifier
                        .padding(8.dp)
                        .size(18.dp),
                )
            }

            Spacer(Modifier.width(10.dp))

            Text(
                text = stringResource(if (isReply) R.string.reply else R.string.comment),
                style = typography.titleSmall,
                color = accentColor,
                fontWeight = FontWeight.Medium,
            )

            Spacer(Modifier.width(12.dp))

            if (item.date.isNotBlank()) {
                Text(
                    text = DisplayTextLocalizer.localizeRelativeTime(item.date),
                    modifier = Modifier.weight(1f),
                    style = typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 评论正文
        Text(
            text = item.content,
            modifier = Modifier.fillMaxWidth(),
            style = typography.bodyLarge,
            color = colors.onSurface,
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
        )

        // 关联内容（缩略图 + 上下文合并展示）
        if (!item.thumbnailUrl.isNullOrBlank() || !item.context.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = colors.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
                        AsyncImage(
                            model = url,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .then(
                                    if (item.context.isNullOrBlank()) {
                                        Modifier.fillMaxWidth()
                                    } else {
                                        Modifier.width(96.dp)
                                    }
                                )
                                .aspectRatio(16f / 9f)
                                .clip(MaterialTheme.shapes.small)
                                .background(colors.surfaceContainerHighest),
                        )
                    }

                    item.context?.takeIf { it.isNotBlank() }?.let { context ->
                        Text(
                            text = context,
                            modifier = Modifier.weight(1f),
                            style = typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 点赞信息
        item.likeCount?.let { likeCount ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_thumb_up_off_alt),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = colors.onSurfaceVariant,
                )
                Text(
                    text = likeCount.toString(),
                    style = typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 420, heightDp = 500)
@Composable
private fun UserCommentHistoryCardPreview() {
    ComponentPreview {
        Column(modifier = Modifier.padding(12.dp)) {
            UserCommentHistoryCard(
                item = UserCommentHistoryItem(
                    id = "1001",
                    kind = UserCommentHistoryKind.REPLY,
                    videoCode = "410028",
                    thumbnailUrl = "https://example.com",
                    context = "评论 • 这是一条用于预览的父评论内容。",
                    content = "这是一条用于预览的回复内容。",
                    likeCount = 12,
                    date = "2小时前",
                    commentId = "900",
                    replyId = "1001",
                ),
                onClick = {},
            )
            Spacer(modifier = Modifier.height(10.dp))
            UserCommentHistoryCard(
                item = UserCommentHistoryItem(
                    id = "1002",
                    kind = UserCommentHistoryKind.COMMENT,
                    videoCode = "410028",
                    thumbnailUrl = "https://example.com",
                    context = "示例影片标题",
                    content = "这是一条用于预览的主评论内容。",
                    likeCount = 6,
                    date = "3小时前",
                    commentId = "1002",
                    replyId = null,
                ),
                onClick = {},
            )
        }
    }
}
