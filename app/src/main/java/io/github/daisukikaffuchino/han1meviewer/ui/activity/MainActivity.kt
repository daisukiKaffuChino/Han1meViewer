package io.github.daisukikaffuchino.han1meviewer.ui.activity

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import io.github.daisukikaffuchino.utils.LogUtil
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import io.github.daisukikaffuchino.han1meviewer.BuildConfig
import io.github.daisukikaffuchino.han1meviewer.logic.NotificationCenter
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.network.SiteRotationMonitor
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logout
import io.github.daisukikaffuchino.han1meviewer.ui.bridge.VideoPageHost
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.main.AccountRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.main.AppNavigator
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.main.HanimeScreen
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.main.LoginRoute
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.main.TopLevelBackStack
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.main.VideoRoute
import io.github.daisukikaffuchino.han1meviewer.ui.screen.main.MainActivityContent
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage.HomePageViewModel
import io.github.daisukikaffuchino.utils.ActivityManager
import io.github.daisukikaffuchino.utils.isX86_64Device
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : BaseActivity() {

    val viewModel by viewModels<HomePageViewModel>()

    val navigator by viewModels<AppNavigator>()

    private val mainBackStack: TopLevelBackStack<HanimeScreen>
        get() = navigator.backStack
    private var showAuthGuard by mutableStateOf(true)
    private var currentVideoHost: VideoPageHost? = null
    private val keepScreenOnOwners = linkedSetOf<Any>()
    private var showSiteSwitchConfirm by mutableStateOf(false)
    private var logoutDialogCloseCurrentPage by mutableStateOf<Boolean?>(null)
    private var rotatedSite by mutableStateOf<String?>(null)

    companion object {
        const val ACTION_TOGGLE_PLAY = "io.github.daisukikaffuchino.han1meviewer.ACTION_TOGGLE_PLAY"
    }

    private var hasAuthenticated = false
    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            LogUtil.i("pipmode", "✅ onReceive called with action: ${intent?.action}")
            when (intent?.action) {
                ACTION_TOGGLE_PLAY -> {
                    LogUtil.i("pipmode", "🎬 ACTION_TOGGLE_PLAY triggered")
                    togglePlayPause()
                }
            }
        }
    }

    private fun initData() {
        setHanimeContent {
            MainActivityContent(
                activity = this,
                viewModel = viewModel,
                navigator = navigator,
                showAuthGuard = showAuthGuard,
                onOpenAccount = { mainBackStack.add(AccountRoute) },
                showSiteSwitchConfirm = showSiteSwitchConfirm,
                logoutDialogCloseCurrentPage = logoutDialogCloseCurrentPage,
                rotatedSite = rotatedSite,
                onLogoutClick = { showLogoutConfirmDialog() },
                onRequireLogin = { openLogin() },
                onSwitchSiteClick = { showSiteSwitchConfirm = true },
                onDismissSiteSwitch = { showSiteSwitchConfirm = false },
                onSelectSite = ::switchSite,
                onDismissSiteRotation = ::dismissSiteRotation,
                onConfirmSiteRotation = ::confirmSiteRotation,
                onDismissLogout = { logoutDialogCloseCurrentPage = null },
                onConfirmLogout = ::confirmLogout,
                onOpenClipboardVideo = ::showVideoDetailFragment,
            )
        }
    }

    override fun beforeSuperOnCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            installSplashScreen().apply {
                setKeepOnScreenCondition { !hasAuthenticated }
            }
        }
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        observeSiteRotation()
        val useLock = SettingsRepository.current.useLockScreen

        if (useLock && isDeviceSecureCompat(this)) {
            navigator.onLaunchIntent(intent, canNavigate = false)
            authenticate(
                this,
                onSuccess = {
                    hasAuthenticated = true
                    showAuthGuard = false
                    initData()
                    navigator.consumePendingIntent()
                },
                onFailed = {
                    finish()
                }
            )
        } else {
            hasAuthenticated = true
            showAuthGuard = false
            initData()
            navigator.onLaunchIntent(intent, canNavigate = true)
            navigator.consumePendingIntent()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        navigator.onNewIntent(intent, canNavigate = hasAuthenticated)
    }

    private fun isDeviceSecureCompat(context: Context): Boolean {
        val km = context.getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        return km.isDeviceSecure
    }

    private fun authenticate(
        activity: FragmentActivity,
        onSuccess: () -> Unit,
        onFailed: () -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val biometricPrompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationFailed() {
                    // 指纹被识别但不匹配（单次）
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // 取消、锁定、连续失败后触发
                    onFailed()
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.auth_request))
            .setSubtitle(getString(R.string.unlock_method))
            .setDescription(getString(R.string.unlock_desc))
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()

        biometricPrompt.authenticate(promptInfo)
    }

    override fun onStart() {
        super.onStart()
        registerPipReceiver()
        if (SettingsRepository.isAlreadyLogin) {
            NotificationCenter.refreshUnreadCount()
        }
    }

    private fun registerPipReceiver() {
        val filter = IntentFilter().apply {
            addAction(ACTION_TOGGLE_PLAY)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(pipActionReceiver, filter, RECEIVER_NOT_EXPORTED)
            LogUtil.i("pipmode", "✅ registerReceiver with RECEIVER_NOT_EXPORTED")
        } else {
            @SuppressLint("UnspecifiedRegisterReceiverFlag")
            registerReceiver(pipActionReceiver, filter)
            LogUtil.i("pipmode", "✅ registerReceiver (legacy)")
        }
    }

    override fun onStop() {
        super.onStop()
        unregisterReceiver(pipActionReceiver)
    }

    override fun onSupportNavigateUp(): Boolean {
        return if (mainBackStack.removeLast()) {
            true
        } else {
            super.onSupportNavigateUp()
        }
    }

    private fun switchSite(targetUrl: String) {
        showSiteSwitchConfirm = false
        if (targetUrl == SettingsRepository.baseUrl) return
        lifecycleScope.launch {
            SettingsRepository.update {
                it.copy(
                    selectedBaseUrl = targetUrl,
                    domainName = targetUrl,
                    useCustomMirrorSite = false,
                )
            }
            delay(500)
            ActivityManager.restart(killProcess = true)
        }
    }

    /** 站点域名探测轮换，部分站点会 302 跳转到最新的域名 */
    private fun observeSiteRotation() {
        lifecycleScope.launch {
            SiteRotationMonitor.proposedSite.collect { rotatedSite = it }
        }
    }

    private fun dismissSiteRotation() = SiteRotationMonitor.dismiss()

    /**
     * 确认更换到轮换后的新域名：写入设置并登出（登录态绑在旧域名的 Cookie 上，换域名后无法延续），
     * 再重启进程让新地址生效。须等设置落盘后再重启，否则新域名可能来不及保存。
     */
    private fun confirmSiteRotation() {
        val newSite = rotatedSite ?: return
        SiteRotationMonitor.dismiss()
        lifecycleScope.launch {
            SettingsRepository.update { settings ->
                if (settings.useCustomMirrorSite) {
                    settings.copy(customMirrorSite = newSite)
                } else {
                    settings.copy(
                        domainName = newSite,
                        selectedBaseUrl = newSite,
                    )
                }
            }
            logout()
            delay(500)
            ActivityManager.restart(killProcess = true)
        }
    }

    fun openLogin() {
        mainBackStack.add(LoginRoute, launchSingleTop = true)
    }

    fun showLogoutConfirmDialog(closeCurrentPageOnConfirm: Boolean = false) {
        logoutDialogCloseCurrentPage = closeCurrentPageOnConfirm
    }

    private fun confirmLogout() {
        val closeCurrentPage = logoutDialogCloseCurrentPage ?: return
        logoutDialogCloseCurrentPage = null
        if (closeCurrentPage) {
            mainBackStack.removeLast()
        }
        logoutWithRefresh()
    }

    fun logoutWithRefresh() {
        lifecycleScope.launch {
            logout()
            viewModel.getHomePage()
        }
    }

    fun showVideoDetailFragment(videoCode: String, fileUri: String? = null) {
        mainBackStack.add(VideoRoute(videoCode, fileUri))
    }

    val hasActiveVideoHost: Boolean
        get() = currentVideoHost != null

    fun registerCurrentVideoHost(host: VideoPageHost) {
        currentVideoHost = host
    }

    fun unregisterCurrentVideoHost(host: VideoPageHost) {
        if (currentVideoHost === host) {
            currentVideoHost = null
        }
    }

    fun setKeepScreenOn(owner: Any, enabled: Boolean) {
        if (enabled) {
            keepScreenOnOwners.add(owner)
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else if (keepScreenOnOwners.remove(owner) && keepScreenOnOwners.isEmpty()) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ 由 PictureInPictureParams.setAutoEnterEnabled 接管平滑进入 PiP
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S || isInPictureInPictureMode) return
        val currentFragment = currentVideoHost
        val allowPip = SettingsRepository.current.allowPipMode

        LogUtil.i("pipmode", "enter pip mode?\n$currentFragment\nallowpip:$allowPip\n")

        if (currentFragment?.shouldEnterPip() == true && allowPip) {
            LogUtil.i("pipmode", "enter pip mode")
            currentFragment.enterPipMode()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)

        val currentFragment = currentVideoHost

        currentFragment?.onPipModeChanged(isInPictureInPictureMode)
    }

    fun togglePlayPause() {
        currentVideoHost?.togglePlayPause()
    }

    init {
        if (!(BuildConfig.DEBUG && isX86_64Device)) {
            System.loadLibrary("chino")
        }
    }
}
