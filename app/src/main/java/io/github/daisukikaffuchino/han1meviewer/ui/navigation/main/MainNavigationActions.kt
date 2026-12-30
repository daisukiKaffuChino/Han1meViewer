package io.github.daisukikaffuchino.han1meviewer.ui.navigation.main

import android.content.Intent
import io.github.daisukikaffuchino.han1meviewer.logic.network.CloudflareVerificationCoordinator

private val loginRequiredDrawerItems = setOf(
    MainDrawerDestination.Subscription,
    MainDrawerDestination.InteractionMessages,
)

const val EXTRA_OPEN_DAILY_CHECK_IN = "openDailyCheckIn"
const val ACTION_OPEN_CLOUDFLARE_VERIFICATION =
    "io.github.daisukikaffuchino.han1meviewer.action.OPEN_CLOUDFLARE_VERIFICATION"
const val EXTRA_CLOUDFLARE_TOKEN = "cloudflare_token"

fun TopLevelBackStack<HanimeScreen>.navigateDrawerDestination(
    destination: MainDrawerDestination,
    isLoggedIn: Boolean,
    onRequireLogin: () -> Unit,
): Boolean {
    if (destination in loginRequiredDrawerItems && !isLoggedIn) {
        onRequireLogin()
        return false
    }

    addTopLevel(destination.route)
    return true
}

fun TopLevelBackStack<HanimeScreen>.handleMainIntent(intent: Intent) {
    if (intent.action == ACTION_OPEN_CLOUDFLARE_VERIFICATION) {
        val token = intent.getStringExtra(EXTRA_CLOUDFLARE_TOKEN)
        intent.removeExtra(EXTRA_CLOUDFLARE_TOKEN)
        intent.removeExtra("cloudflare_url")
        intent.removeExtra("cloudflare_host")
        intent.action = null
        val launch = CloudflareVerificationCoordinator.consumeLaunchRequest(token)
        if (launch != null) {
            add(CloudflareRoute(url = launch.url, host = launch.host), launchSingleTop = true)
        }
        return
    }

    intent.data?.let { uri ->
        when (uri.scheme) {
            "http", "https" -> {
                val videoCode = uri.getQueryParameter("v")
                if (videoCode != null) {
                    intent.data = null
                    add(VideoRoute(videoCode))
                    return
                }
            }

            "file", "content" -> {
                intent.data = null
                add(VideoRoute.directMedia(uri.toString()))
                return
            }
        }
    }

    if (intent.getBooleanExtra(EXTRA_OPEN_DAILY_CHECK_IN, false)) {
        intent.removeExtra(EXTRA_OPEN_DAILY_CHECK_IN)
        add(DailyCheckInRoute, launchSingleTop = true)
        return
    }

    intent.getStringExtra("startSearchFromTag")?.let { tag ->
        intent.removeExtra("startSearchFromTag")
        add(SearchRoute(query = tag))
        return
    }

    val videoCode = intent.getStringExtra("startVideoCode")
    if (!videoCode.isNullOrEmpty()) {
        intent.removeExtra("startVideoCode")
        add(VideoRoute(videoCode))
    }
}
