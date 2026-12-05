package io.github.daisukikaffuchino.han1meviewer.ui.activity

import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.window.OnBackInvokedDispatcher
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.daisukikaffuchino.han1meviewer.BuildConfig
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.ui.component.WindowPredictiveBackBlocker
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.SanitizingOnBackInvokedDispatcher
import io.github.daisukikaffuchino.han1meviewer.ui.theme.HanimeTheme
import io.github.daisukikaffuchino.han1meviewer.util.AppLanguageManager
import io.github.daisukikaffuchino.utils.SonnerToast
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

abstract class BaseActivity : AppCompatActivity() {

    private val sanitizingBackInvokedDispatcher by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            SanitizingOnBackInvokedDispatcher { super.getOnBackInvokedDispatcher() }
        } else {
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun getOnBackInvokedDispatcher(): OnBackInvokedDispatcher {
        return sanitizingBackInvokedDispatcher ?: super.getOnBackInvokedDispatcher()
    }

    protected open fun beforeSuperOnCreate(savedInstanceState: Bundle?) = Unit

    protected open fun onActivityCreated(savedInstanceState: Bundle?) = Unit

    final override fun onCreate(savedInstanceState: Bundle?) {
        beforeSuperOnCreate(savedInstanceState)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            attachPredictiveBackController()
        }
        onActivityCreated(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            window.isNavigationBarContrastEnforced = false
    }

    override fun onResume() {
        super.onResume()
        setSecureMode(SettingsRepository.secureMode)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppLanguageManager.syncDefaultLocale(newConfig)
    }

    fun setSecureMode(enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    protected fun setHanimeContent(content: @Composable () -> Unit) {
        setContent {
            val settings by SettingsRepository.settings.collectAsStateWithLifecycle()
            val systemDensity = LocalDensity.current
            val densityScale = if (BuildConfig.DEBUG) settings.displayDensity.scale else 1f
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = systemDensity.density * densityScale,
                    fontScale = systemDensity.fontScale,
                ),
            ) {
                HanimeTheme {
                    content()
                    SonnerToast.Host()
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun attachPredictiveBackController() {
        // 先触发 navigationEventDispatcher / onBackPressedDispatcher 初始化，
        // 确保 ComponentActivity 的 ON_CREATE 观察者先注册 OnBackInvokedDefaultInput，
        // 再由下方观察者紧随其后挂载 WindowPredictiveBackBlocker。
        val blocker = WindowPredictiveBackBlocker(
            onBackInvokedDispatcher = { onBackInvokedDispatcher },
            navigationEventDispatcher = navigationEventDispatcher,
            onBackPressedDispatcher = onBackPressedDispatcher,
            isHostAlive = { !isDestroyed },
        )
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_CREATE -> {
                        blocker.attachInputs()
                        blocker.setDisabled(SettingsRepository.disablePredictiveBack)
                    }

                    Lifecycle.Event.ON_DESTROY -> {
                        blocker.detach()
                    }

                    else -> Unit
                }
            }
        )
        lifecycleScope.launch {
            SettingsRepository.settings
                .map { it.disablePredictiveBack }
                .distinctUntilChanged()
                .collect { disabled ->
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                        blocker.setDisabled(disabled)
                    }
                }
        }
    }
}
