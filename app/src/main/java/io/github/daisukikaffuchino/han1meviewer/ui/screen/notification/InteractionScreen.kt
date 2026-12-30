package io.github.daisukikaffuchino.han1meviewer.ui.screen.notification

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationTarget
import io.github.daisukikaffuchino.han1meviewer.ui.component.ConfirmDialog
import io.github.daisukikaffuchino.han1meviewer.ui.component.HapticTextButton as TextButton
import io.github.daisukikaffuchino.han1meviewer.ui.component.UnreadNotificationCountBadge
import io.github.daisukikaffuchino.han1meviewer.ui.component.appbar.HanimeScaffold
import io.github.daisukikaffuchino.han1meviewer.ui.screen.comment.UserCommentHistoryTabContent
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.NotificationViewModel
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.UserCommentHistoryViewModel
import io.github.daisukikaffuchino.utils.VibrationUtil
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InteractionScreen(
    onBack: () -> Unit,
    onOpenNotificationTarget: (HanimeNotificationTarget) -> Unit,
    onOpenCommentTarget: (videoCode: String, commentId: String?, replyId: String?) -> Unit,
    notificationViewModel: NotificationViewModel = viewModel(),
    commentHistoryViewModel: UserCommentHistoryViewModel = viewModel(),
) {
    val notificationState by notificationViewModel.pagedState.collectAsStateWithLifecycle()
    val unreadCount by notificationViewModel.unreadCount.collectAsStateWithLifecycle()
    val isMarkingAllRead by notificationViewModel.isMarkingAllRead.collectAsStateWithLifecycle()

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    var confirmMarkAllRead by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage == 1) {
            commentHistoryViewModel.loadIfNeeded()
        }
    }

    ConfirmDialog(
        visible = confirmMarkAllRead,
        title = stringResource(R.string.mark_all_read_title),
        message = stringResource(R.string.mark_all_read_message),
        confirmText = stringResource(R.string.mark_all_read),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            confirmMarkAllRead = false
            notificationViewModel.markAllRead()
        },
        onDismiss = { confirmMarkAllRead = false },
    )

    HanimeScaffold(
        title = stringResource(R.string.interaction_messages),
        onBack = onBack,
        actions = {
            if (pagerState.currentPage == 0) {
                TextButton(
                    onClick = { confirmMarkAllRead = true },
                    enabled = (unreadCount > 0 || notificationState.items.any { it.isUnread }) && !isMarkingAllRead,
                ) {
                    if (isMarkingAllRead) {
                        LoadingIndicator(modifier = Modifier.size(18.dp))
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_done_all),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.mark_all_read))
                }
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
                Tab(
                    selected = pagerState.currentPage == 0,
                    onClick = {
                        VibrationUtil.performHapticFeedback(view)
                        scope.launch { pagerState.animateScrollToPage(0) }
                    },
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.notifications),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (unreadCount > 0) {
                                UnreadNotificationCountBadge(count = unreadCount)
                            }
                        }
                    },
                )
                Tab(
                    selected = pagerState.currentPage == 1,
                    onClick = {
                        VibrationUtil.performHapticFeedback(view)
                        scope.launch { pagerState.animateScrollToPage(1) }
                    },
                    text = {
                        Text(
                            text = stringResource(R.string.my_comments),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    },
                )
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { page ->
                when (page) {
                    0 -> NotificationTabContent(
                        viewModel = notificationViewModel,
                        onOpenTarget = onOpenNotificationTarget,
                        modifier = Modifier.fillMaxSize(),
                    )

                    else -> UserCommentHistoryTabContent(
                        viewModel = commentHistoryViewModel,
                        onOpenCommentTarget = onOpenCommentTarget,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}
