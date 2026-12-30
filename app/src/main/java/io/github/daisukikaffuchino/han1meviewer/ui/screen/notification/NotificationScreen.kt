package io.github.daisukikaffuchino.han1meviewer.ui.screen.notification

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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotification
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationDisplayType
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationFilter
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationTarget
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
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.NotificationViewModel
import io.github.daisukikaffuchino.han1meviewer.util.DisplayTextLocalizer
import io.github.daisukikaffuchino.han1meviewer.util.toUiMessage
import io.github.daisukikaffuchino.utils.VibrationUtil
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NotificationTabContent(
    viewModel: NotificationViewModel,
    onOpenTarget: (HanimeNotificationTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pagedState by viewModel.pagedState.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val hasMoreOnServer by viewModel.hasMoreOnServer.collectAsStateWithLifecycle()

    val notifications = pagedState.items
    val uiState = pagedState.uiState
    val canLoadMore = pagedState.canLoadMore && hasMoreOnServer
    val listState = rememberLazyListState()
    val refreshState = rememberPullToRefreshState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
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

    LaunchedEffect(canLoadMore, listState, notifications.size) {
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
            NotificationFilterRow(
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
            val isFirstPageLoading = uiState is PagedUiState.Loading && notifications.isEmpty()
            val isFirstPageError = uiState is PagedUiState.Error && notifications.isEmpty()
            val errorMessage = (uiState as? PagedUiState.Error)?.throwable?.toUiMessage(context).orEmpty()
            val footerState = when {
                uiState is PagedUiState.Success && !hasMoreOnServer -> PagedUiState.NoMoreData
                else -> uiState
            }

            PageContent(
                isLoading = isFirstPageLoading,
                isError = isFirstPageError,
                isEmpty = notifications.isEmpty() && !isFirstPageLoading && !isFirstPageError,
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
                    EmptyContent(
                        hint = stringResource(
                            if (filter == HanimeNotificationFilter.SYSTEM) {
                                R.string.no_system_notifications
                            } else {
                                R.string.no_notifications
                            }
                        )
                    )
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(notifications, key = { it.stableKey }) { notification ->
                        NotificationCard(
                            notification = notification,
                            onClick = {
                                viewModel.markRead(notification)
                                val target = notification.target
                                if (target != null) {
                                    onOpenTarget(target)
                                } else {
                                    resolveExternalUrl(notification.rawHref)?.let { url ->
                                        try {
                                            uriHandler.openUri(url)
                                        } catch (_: Throwable) {
                                        }
                                    }
                                }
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

private fun resolveExternalUrl(rawHref: String?): String? {
    val href = rawHref?.trim()?.takeIf { it.isNotEmpty() && it != "#" } ?: return null
    return when {
        href.startsWith("http://", ignoreCase = true) ||
            href.startsWith("https://", ignoreCase = true) -> href
        href.startsWith("/") -> SettingsRepository.baseUrl.trimEnd('/') + href
        else -> null
    }
}

@Composable
private fun NotificationFilterRow(
    selected: HanimeNotificationFilter,
    onSelected: (HanimeNotificationFilter) -> Unit,
) {
    val view = LocalView.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HanimeNotificationFilter.entries.forEach { filter ->
            val label = when (filter) {
                HanimeNotificationFilter.ALL -> R.string.comment_filter_all
                HanimeNotificationFilter.UNREAD -> R.string.notification_filter_unread
                HanimeNotificationFilter.REPLIES -> R.string.notification_filter_replies
                HanimeNotificationFilter.LIKES -> R.string.notification_filter_likes
                HanimeNotificationFilter.SYSTEM -> R.string.notification_filter_system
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
private fun NotificationCard(
    notification: HanimeNotification,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val displayType = notification.displayType
    val colorScheme = MaterialTheme.colorScheme

    val accentContainer = when (displayType) {
        HanimeNotificationDisplayType.LIKE -> colorScheme.tertiaryContainer
        HanimeNotificationDisplayType.REPLY -> colorScheme.primaryContainer
        HanimeNotificationDisplayType.OTHER -> colorScheme.surfaceContainerHighest
    }

    val accentContent = when (displayType) {
        HanimeNotificationDisplayType.LIKE -> colorScheme.onTertiaryContainer
        HanimeNotificationDisplayType.REPLY -> colorScheme.onPrimaryContainer
        HanimeNotificationDisplayType.OTHER -> colorScheme.onSurfaceVariant
    }

    val cardColor = if (notification.isUnread) {
        colorScheme.surfaceContainerHigh
    } else {
        HanimeDefaults.Colors.card
    }

    CardContainerSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shapes = HanimeDefaults.cardShapes(),
        color = cardColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // 头像及未读标记
            Box {
                if (notification.avatarUrl != null) {
                    AsyncImage(
                        model = notification.avatarUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape),
                        placeholder = painterResource(R.drawable.h_chan_default_avatar),
                        error = painterResource(R.drawable.h_chan_default_avatar),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(accentContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(
                                when (displayType) {
                                    HanimeNotificationDisplayType.LIKE -> R.drawable.ic_thumb_up_alt
                                    HanimeNotificationDisplayType.REPLY -> R.drawable.ic_forum
                                    HanimeNotificationDisplayType.OTHER -> R.drawable.ic_notifications
                                }
                            ),
                            contentDescription = null,
                            tint = accentContent,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                if (notification.isUnread) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(11.dp)
                            .background(cardColor, CircleShape)
                            .padding(2.dp)
                            .background(colorScheme.error, CircleShape),
                    )
                }
            }

            // 通知主体
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (
                    notification.actor.isNotBlank() ||
                    displayType != HanimeNotificationDisplayType.OTHER
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (notification.actor.isNotBlank()) {
                            Text(
                                text = notification.actor,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }

                        if (displayType != HanimeNotificationDisplayType.OTHER) {
                            val isLike = displayType == HanimeNotificationDisplayType.LIKE
                            Surface(
                                color = accentContainer,
                                contentColor = accentContent,
                                shape = CircleShape,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        painter = painterResource(
                                            if (isLike) {
                                                R.drawable.ic_thumb_up_alt
                                            } else {
                                                R.drawable.ic_forum
                                            }
                                        ),
                                        contentDescription = null,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = stringResource(
                                            if (isLike) {
                                                R.string.notification_type_like
                                            } else {
                                                R.string.notification_type_reply
                                            }
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = notification.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                if (notification.time.isNotBlank()) {
                    Text(
                        text = DisplayTextLocalizer.localizeRelativeTime(notification.time),
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 内容缩略图
            notification.thumbnailUrl?.let { url ->
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .width(84.dp)
                        .height(60.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 420, heightDp = 400)
@Composable
private fun NotificationCardPreview() {
    ComponentPreview {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NotificationCard(
                notification = HanimeNotification(
                    id = "1",
                    kind = "notification",
                    actor = "示例用户",
                    message = "回覆了你的評論：「示例內容」",
                    time = "5分鐘前",
                    avatarUrl = null,
                    thumbnailUrl = null,
                    isUnread = true,
                    target = HanimeNotificationTarget("410028", commentId = "123"),
                    rawHref = null,
                ),
                onClick = {},
            )
            NotificationCard(
                notification = HanimeNotification(
                    id = "2",
                    kind = "notification",
                    actor = "另一位用户",
                    message = "讚了你的評論：「示例內容」",
                    time = "10分鐘前",
                    avatarUrl = null,
                    thumbnailUrl = null,
                    isUnread = false,
                    target = HanimeNotificationTarget("410028"),
                    rawHref = null,
                ),
                onClick = {},
            )
        }
    }
}
