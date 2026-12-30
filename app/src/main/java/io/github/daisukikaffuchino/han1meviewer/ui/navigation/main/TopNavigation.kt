package io.github.daisukikaffuchino.han1meviewer.ui.navigation.main

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.daisukikaffuchino.han1meviewer.ui.activity.MainActivity
import io.github.daisukikaffuchino.han1meviewer.ui.screen.account.AccountScreen
import io.github.daisukikaffuchino.han1meviewer.ui.screen.account.AvatarCropScreen
import io.github.daisukikaffuchino.han1meviewer.ui.screen.notification.InteractionScreen
import io.github.daisukikaffuchino.han1meviewer.ui.theme.fadeScale
import io.github.daisukikaffuchino.han1meviewer.ui.theme.materialSharedAxisX
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.UserAccountViewModel

private const val PageTransitionOffsetFactor = 0.10f

@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TopNavigation(
    activity: MainActivity,
    backStack: TopLevelBackStack<HanimeScreen>,
    showHomeNavigationIcon: Boolean,
    homeContentStartPadding: Dp,
    onOpenDrawer: () -> Unit,
    onTryCloseDrawer: () -> Boolean,
) {
    val pendingAvatarCropResultState = remember { mutableStateOf<String?>(null) }
    // Navigation 3 1.2.2 的 rememberDecoratedNavEntries 仅以 backStack.toList() 缓存 NavEntry，
    // 需以 State 引用透传动态参数并在 entry 组合体内读取，否则旋转屏幕后首页侧边栏状态会被冻结。
    val showHomeNavigationIconState = rememberUpdatedState(showHomeNavigationIcon)
    val homeContentStartPaddingState = rememberUpdatedState(homeContentStartPadding)
    val onOpenDrawerState = rememberUpdatedState(onOpenDrawer)
    val onTryCloseDrawerState = rememberUpdatedState(onTryCloseDrawer)

    val onBack: () -> Unit = { backStack.removeLast() }
    val onNavigateToVideo: (String) -> Unit = { code -> backStack.add(VideoRoute(code)) }
    val onNavigateToLocalVideo: (String, String?) -> Unit =
        { code, uri -> backStack.add(VideoRoute(code, uri)) }

    val pageTransitionMetadata = remember {
        NavDisplay.transitionSpec {
            materialSharedAxisX(
                initialOffsetX = { (it * PageTransitionOffsetFactor).toInt() },
                targetOffsetX = { -(it * PageTransitionOffsetFactor).toInt() },
            )
        } + NavDisplay.popTransitionSpec {
            materialSharedAxisX(
                initialOffsetX = { -(it * PageTransitionOffsetFactor).toInt() },
                targetOffsetX = { (it * PageTransitionOffsetFactor).toInt() },
            )
        } + NavDisplay.predictivePopTransitionSpec {
            materialSharedAxisX(
                initialOffsetX = { -(it * PageTransitionOffsetFactor).toInt() },
                targetOffsetX = { (it * PageTransitionOffsetFactor).toInt() },
            )
        }
    }

    val videoTransitionMetadata = remember {
        NavDisplay.transitionSpec {
            ContentTransform(EnterTransition.None, ExitTransition.None)
        } + NavDisplay.popTransitionSpec {
            ContentTransform(EnterTransition.None, ExitTransition.None)
        } + NavDisplay.predictivePopTransitionSpec {
            ContentTransform(EnterTransition.None, ExitTransition.None)
        }
    }

    val defaultTransition = fadeScale(
        effectSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
    )

    SharedTransitionLayout {
        NavDisplay(
            backStack = backStack.backStack,
            onBack = onBack,
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            transitionSpec = { defaultTransition },
            popTransitionSpec = { defaultTransition },
            predictivePopTransitionSpec = { defaultTransition },
            entryProvider = entryProvider {
                registerMainEntries(
                    activity = activity,
                    backStack = backStack,
                    showHomeNavigationIconState = showHomeNavigationIconState,
                    homeContentStartPaddingState = homeContentStartPaddingState,
                    onOpenDrawerState = onOpenDrawerState,
                    onTryCloseDrawerState = onTryCloseDrawerState,
                    onBack = onBack,
                    onNavigateToVideo = onNavigateToVideo,
                    onNavigateToLocalVideo = onNavigateToLocalVideo,
                )
                registerAccountAndAuthEntries(
                    activity = activity,
                    backStack = backStack,
                    pageTransitionMetadata = pageTransitionMetadata,
                    pendingAvatarCropResultState = pendingAvatarCropResultState,
                    onPendingAvatarCropResultChange = { pendingAvatarCropResultState.value = it },
                    onBack = onBack,
                )
                registerSettingsEntries(
                    activity = activity,
                    backStack = backStack,
                    pageTransitionMetadata = pageTransitionMetadata,
                    onNavigateToVideo = onNavigateToVideo,
                )
                registerBrowseAndVideoEntries(
                    activity = activity,
                    backStack = backStack,
                    pageTransitionMetadata = pageTransitionMetadata,
                    videoTransitionMetadata = videoTransitionMetadata,
                    onBack = onBack,
                    onNavigateToVideo = onNavigateToVideo,
                )
            },
        )
    }
}

private fun EntryProviderScope<HanimeScreen>.registerMainEntries(
    activity: MainActivity,
    backStack: TopLevelBackStack<HanimeScreen>,
    showHomeNavigationIconState: State<Boolean>,
    homeContentStartPaddingState: State<Dp>,
    onOpenDrawerState: State<() -> Unit>,
    onTryCloseDrawerState: State<() -> Boolean>,
    onBack: () -> Unit,
    onNavigateToVideo: (String) -> Unit,
    onNavigateToLocalVideo: (String, String?) -> Unit,
) {
    entry<HomeRoute> {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = homeContentStartPaddingState.value),
        ) {
            HomeRouteScreen(
                activity = activity,
                showNavigationIcon = showHomeNavigationIconState.value,
                onOpenDrawer = { onOpenDrawerState.value() },
                onTryCloseDrawer = { onTryCloseDrawerState.value() },
                onNavigateToPreview = { backStack.add(PreviewRoute) },
                onNavigateToSearch = { query -> backStack.add(SearchRoute(query = query)) },
                onNavigateToSearchAdvanced = { params ->
                    backStack.add(SearchRoute(advancedSearchParams = params))
                },
                onNavigateToVideo = onNavigateToVideo,
            )
        }
    }
    entry<WatchHistoryRoute> {
        WatchHistoryRouteScreen(
            onBack = onBack,
            onNavigateToVideo = onNavigateToVideo,
        )
    }
    entry<MyFavVideoRoute> {
        FavVideoRouteScreen(
            onBack = onBack,
            onNavigateToVideo = onNavigateToVideo,
        )
    }
    entry<MyWatchLaterRoute> {
        WatchLaterRouteScreen(
            onBack = onBack,
            onNavigateToVideo = onNavigateToVideo,
        )
    }
    entry<MyPlaylistRoute> {
        MyPlaylistRouteScreen(
            onBack = onBack,
            onNavigateToVideo = onNavigateToVideo,
        )
    }
    entry<SubscriptionRoute> {
        SubscriptionRouteScreen(
            onBack = onBack,
            onNavigateToSearch = { query -> backStack.add(SearchRoute(query = query)) },
            onNavigateToVideo = onNavigateToVideo,
        )
    }
    entry<DailyCheckInRoute> {
        DailyCheckInRouteScreen(
            activity = activity,
            onBack = onBack,
        )
    }
    entry<DownloadRoute> {
        DownloadRouteScreen(
            onBack = onBack,
            onNavigateToVideo = onNavigateToVideo,
            onNavigateToLocalVideo = onNavigateToLocalVideo,
        )
    }
}

private fun EntryProviderScope<HanimeScreen>.registerAccountAndAuthEntries(
    activity: MainActivity,
    backStack: TopLevelBackStack<HanimeScreen>,
    pageTransitionMetadata: Map<String, Any>,
    pendingAvatarCropResultState: State<String?>,
    onPendingAvatarCropResultChange: (String?) -> Unit,
    onBack: () -> Unit,
) {
    entry<AccountRoute>(metadata = pageTransitionMetadata) {
        val accountViewModel: UserAccountViewModel = viewModel()
        AccountScreen(
            viewModel = accountViewModel,
            onBack = onBack,
            onOpenAvatarCrop = { sourceUri ->
                backStack.add(AvatarCropRoute(sourceUri))
            },
            pendingAvatarCropResult = pendingAvatarCropResultState.value,
            onAvatarCropResultConsumed = { onPendingAvatarCropResultChange(null) },
            onRefreshHome = { activity.viewModel.getHomePage() },
            onLogout = { activity.showLogoutConfirmDialog(closeCurrentPageOnConfirm = true) },
        )
    }
    entry<InteractionRoute>(metadata = pageTransitionMetadata) {
        InteractionScreen(
            onBack = onBack,
            onOpenNotificationTarget = { target ->
                backStack.add(
                    VideoRoute(
                        videoCode = target.videoCode,
                        initialCommentId = target.commentId,
                        initialReplyId = target.replyId,
                    )
                )
            },
            onOpenCommentTarget = { videoCode, commentId, replyId ->
                backStack.add(
                    VideoRoute(
                        videoCode = videoCode,
                        initialCommentId = commentId,
                        initialReplyId = replyId,
                    )
                )
            },
        )
    }
    entry<LoginRoute>(metadata = pageTransitionMetadata) {
        LoginRouteScreen(
            activity = activity,
            onBack = onBack,
            onOpenManualCookies = { backStack.add(ManualCookiesRoute) },
            onLoginSucceeded = {
                backStack.popTo(LoginRoute, inclusive = true)
                activity.viewModel.getHomePage()
            },
        )
    }
    entry<ManualCookiesRoute>(metadata = pageTransitionMetadata) {
        ManualCookiesRouteScreen(
            onBack = onBack,
            onLoginSucceeded = {
                backStack.popTo(LoginRoute, inclusive = true)
                activity.viewModel.getHomePage()
            },
        )
    }
    entry<CloudflareRoute>(metadata = pageTransitionMetadata) { route ->
        CloudflareRouteScreen(
            activity = activity,
            route = route,
            onBack = onBack,
        )
    }
    entry<AvatarCropRoute>(metadata = pageTransitionMetadata) { route ->
        AvatarCropScreen(
            sourceUri = route.sourceUri,
            onBack = onBack,
            onConfirm = { file ->
                onPendingAvatarCropResultChange(file.absolutePath)
                onBack()
            },
        )
    }
}

private fun EntryProviderScope<HanimeScreen>.registerBrowseAndVideoEntries(
    activity: MainActivity,
    backStack: TopLevelBackStack<HanimeScreen>,
    pageTransitionMetadata: Map<String, Any>,
    videoTransitionMetadata: Map<String, Any>,
    onBack: () -> Unit,
    onNavigateToVideo: (String) -> Unit,
) {
    entry<SearchRoute>(metadata = pageTransitionMetadata) { route ->
        SearchRouteScreen(
            route = route,
            onBack = onBack,
            onNavigateToVideo = onNavigateToVideo,
        )
    }
    entry<PreviewRoute>(metadata = pageTransitionMetadata) {
        PreviewRouteScreen(
            activity = activity,
            onBack = onBack,
            onNavigateToGetchuPreview = {
                backStack.add(GetchuPreviewRoute)
            },
            onNavigateToPreviewComment = { date, dateCode ->
                backStack.add(PreviewCommentRoute(date, dateCode))
            },
            onNavigateToVideo = onNavigateToVideo,
        )
    }
    entry<GetchuPreviewRoute>(metadata = pageTransitionMetadata) {
        GetchuPreviewRouteScreen(
            onBack = onBack,
            onNavigateToDetail = { id -> backStack.add(GetchuPreviewDetailRoute(id)) },
        )
    }
    entry<GetchuPreviewDetailRoute>(metadata = pageTransitionMetadata) { route ->
        GetchuPreviewDetailRouteScreen(
            route = route,
            onBack = onBack,
            onNavigateToDetail = { id -> backStack.add(GetchuPreviewDetailRoute(id)) },
            onNavigateToVideoUrl = { url -> backStack.add(VideoRoute.directMedia(url)) },
        )
    }
    entry<PreviewCommentRoute>(metadata = pageTransitionMetadata) { route ->
        PreviewCommentRouteScreen(
            activity = activity,
            route = route,
            onBack = onBack,
        )
    }
    entry<VideoRoute>(metadata = videoTransitionMetadata) { route ->
        VideoRouteScreen(
            activity = activity,
            route = route,
        )
    }
}
