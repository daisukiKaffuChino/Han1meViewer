package io.github.daisukikaffuchino.han1meviewer.ui.navigation.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.EntryProviderScope
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.ui.activity.MainActivity
import io.github.daisukikaffuchino.han1meviewer.ui.component.IconButton
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.AboutSettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.AppearanceSettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.DataPrivacySettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.DeveloperOptionsSettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.DownloadSettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.DownloadSettingsRouteScreen
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.EchTestRouteScreen
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.EchTestSettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.HKeyframeSettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.HKeyframeSettingsRouteScreen
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.HKeyframesRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.HKeyframesRouteScreen
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.HomeSettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.HomeSettingsRouteScreen
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.InterfaceInteractionSettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.MpvPlayerSettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.MpvPlayerSettingsRouteScreen
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.NetworkDownloadSettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.NetworkSettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.NetworkSettingsRouteScreen
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.OpenSourceLicensesRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.PlayerSettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.PlayerSettingsRouteScreen
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.SettingsDestinationSpec
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.SettingsScaffold
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.SharedHKeyframesRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.SharedHKeyframesRouteScreen
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.settings.VideoPlaybackSettingsRoute
import io.github.daisukikaffuchino.han1meviewer.ui.screen.settings.HomeSettingsPage
import io.github.daisukikaffuchino.han1meviewer.ui.screen.settings.OpenSourceLicensesScreen
import io.github.daisukikaffuchino.han1meviewer.ui.screen.settings.SettingsMainScreen
import io.github.daisukikaffuchino.utils.VibrationUtil

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun EntryProviderScope<HanimeScreen>.registerSettingsEntries(
    activity: MainActivity,
    backStack: TopLevelBackStack<HanimeScreen>,
    pageTransitionMetadata: Map<String, Any>,
    onNavigateToVideo: (String) -> Unit,
) {
    entry<HomeSettingsRoute> {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.Home,
            fallbackDestination = HomeRoute,
        ) {
            SettingsMainScreen(
                onOpenVideoPlayback = { backStack.add(VideoPlaybackSettingsRoute) },
                onOpenPlayerSettings = { backStack.add(PlayerSettingsRoute) },
                onOpenNetworkDownload = { backStack.add(NetworkDownloadSettingsRoute) },
                onOpenAppearance = { backStack.add(AppearanceSettingsRoute) },
                onOpenInterfaceInteraction = {
                    backStack.add(InterfaceInteractionSettingsRoute)
                },
                onOpenDataPrivacy = { backStack.add(DataPrivacySettingsRoute) },
                onOpenDeveloperOptions = { backStack.add(DeveloperOptionsSettingsRoute) },
                onOpenAbout = { backStack.add(AboutSettingsRoute) },
            )
        }
    }
    entry<VideoPlaybackSettingsRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.VideoPlayback,
            fallbackDestination = HomeSettingsRoute,
        ) {
            HomeSettingsRouteScreen(
                activity = activity,
                page = HomeSettingsPage.VideoPlayback,
                onNavigateToHKeyframes = { backStack.add(HKeyframesRoute) },
                onNavigateToSharedHKeyframes = { backStack.add(SharedHKeyframesRoute) },
            )
        }
    }
    entry<NetworkDownloadSettingsRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.NetworkDownload,
            fallbackDestination = HomeSettingsRoute,
        ) {
            HomeSettingsRouteScreen(
                activity = activity,
                page = HomeSettingsPage.NetworkDownload,
                onNavigateToEchTest = { backStack.add(EchTestSettingsRoute) },
            )
        }
    }
    entry<AppearanceSettingsRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.Appearance,
            fallbackDestination = HomeSettingsRoute,
        ) {
            HomeSettingsRouteScreen(
                activity = activity,
                page = HomeSettingsPage.Appearance,
            )
        }
    }
    entry<InterfaceInteractionSettingsRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.InterfaceInteraction,
            fallbackDestination = HomeSettingsRoute,
        ) {
            HomeSettingsRouteScreen(
                activity = activity,
                page = HomeSettingsPage.InterfaceInteraction,
            )
        }
    }
    entry<DataPrivacySettingsRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.DataPrivacy,
            fallbackDestination = HomeSettingsRoute,
        ) {
            HomeSettingsRouteScreen(
                activity = activity,
                page = HomeSettingsPage.DataPrivacy,
            )
        }
    }
    entry<DeveloperOptionsSettingsRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.DeveloperOptions,
            fallbackDestination = HomeSettingsRoute,
        ) {
            HomeSettingsRouteScreen(
                activity = activity,
                page = HomeSettingsPage.DeveloperOptions,
            )
        }
    }
    entry<AboutSettingsRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.About,
            fallbackDestination = HomeSettingsRoute,
        ) {
            HomeSettingsRouteScreen(
                activity = activity,
                page = HomeSettingsPage.About,
                onNavigateToOpenSourceLicenses = {
                    backStack.add(OpenSourceLicensesRoute)
                },
            )
        }
    }
    entry<OpenSourceLicensesRoute>(metadata = pageTransitionMetadata) {
        var searchMode by remember { mutableStateOf(false) }
        BackHandler(enabled = searchMode) {
            searchMode = false
        }
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.OpenSourceLicenses,
            fallbackDestination = AboutSettingsRoute,
            onNavigateBack = {
                if (searchMode) {
                    searchMode = false
                    true
                } else {
                    false
                }
            },
            actions = {
                AnimatedVisibility(
                    visible = !searchMode,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        scaleIn(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        scaleOut(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    IconButton(
                        shapes = IconButtonDefaults.shapes(),
                        onClick = { searchMode = true },
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_search),
                            contentDescription = stringResource(R.string.search),
                        )
                    }
                }
            },
        ) {
            OpenSourceLicensesScreen(
                searchMode = searchMode,
            )
        }
    }
    entry<PlayerSettingsRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.Player,
            fallbackDestination = HomeSettingsRoute,
        ) {
            PlayerSettingsRouteScreen(
                onNavigateToMpvSettings = { backStack.add(MpvPlayerSettingsRoute) },
            )
        }
    }
    entry<NetworkSettingsRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.Network,
            fallbackDestination = NetworkDownloadSettingsRoute,
        ) {
            NetworkSettingsRouteScreen(
                onOpenEchTest = { backStack.add(EchTestSettingsRoute) },
            )
        }
    }
    entry<DownloadSettingsRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.Download,
            fallbackDestination = NetworkDownloadSettingsRoute,
        ) {
            DownloadSettingsRouteScreen()
        }
    }
    entry<EchTestSettingsRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.EchTest,
            fallbackDestination = NetworkDownloadSettingsRoute,
        ) {
            EchTestRouteScreen()
        }
    }
    entry<MpvPlayerSettingsRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.Mpv,
            fallbackDestination = PlayerSettingsRoute,
        ) {
            MpvPlayerSettingsRouteScreen()
        }
    }
    entry<HKeyframesRoute>(metadata = pageTransitionMetadata) {
        var showImportDialog by remember { mutableStateOf(false) }
        val view = LocalView.current
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.HKeyframes,
            fallbackDestination = VideoPlaybackSettingsRoute,
            floatingActionButton = {
                FloatingActionButton(
                    onClick = {
                        VibrationUtil.performHapticFeedback(view)
                        showImportDialog = true
                    },
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = stringResource(R.string.h_keyframes_import_shared),
                    )
                }
            },
        ) {
            HKeyframesRouteScreen(
                onOpenVideo = onNavigateToVideo,
                showImportDialog = showImportDialog,
                onImportDialogDismiss = { showImportDialog = false },
            )
        }
    }
    entry<SharedHKeyframesRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.SharedHKeyframes,
            fallbackDestination = VideoPlaybackSettingsRoute,
        ) {
            SharedHKeyframesRouteScreen(
                onOpenVideo = onNavigateToVideo,
            )
        }
    }
    entry<HKeyframeSettingsRoute>(metadata = pageTransitionMetadata) {
        SettingsScaffold(
            backStack = backStack,
            destination = SettingsDestinationSpec.HKeyframeSettings,
            fallbackDestination = VideoPlaybackSettingsRoute,
        ) {
            HKeyframeSettingsRouteScreen(
                onNavigateToHKeyframes = { backStack.add(HKeyframesRoute) },
                onNavigateToSharedHKeyframes = { backStack.add(SharedHKeyframesRoute) },
            )
        }
    }
}
