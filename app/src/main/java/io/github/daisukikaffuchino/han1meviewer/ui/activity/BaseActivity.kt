package io.github.daisukikaffuchino.han1meviewer.ui.activity

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.window.OnBackInvokedCallback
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
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventInput
import io.github.daisukikaffuchino.han1meviewer.BuildConfig
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.ui.theme.HanimeTheme
import io.github.daisukikaffuchino.utils.SonnerToast
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

abstract class BaseActivity : AppCompatActivity() {

    protected open fun beforeSuperOnCreate(savedInstanceState: Bundle?) = Unit

    protected open fun onActivityCreated(savedInstanceState: Bundle?) = Unit

    final override fun onCreate(savedInstanceState: Bundle?) {
        beforeSuperOnCreate(savedInstanceState)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            PredictiveBackController(this).attach()
        }
        onActivityCreated(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            window.isNavigationBarContrastEnforced = false
    }

    override fun onResume() {
        super.onResume()
        setSecureMode(SettingsRepository.secureMode)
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
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class PredictiveBackController(
    private val activity: BaseActivity,
) {
    private var callbackRegistered = false
    private var overlayInputAdded = false

    private val callback = OnBackInvokedCallback {
        activity.onBackPressedDispatcher.onBackPressed()
    }

    private val overlayInput = object : NavigationEventInput() {
        override fun onHasEnabledHandlersChanged(hasEnabledHandlers: Boolean) {
            if (hasEnabledHandlers && callbackRegistered) {
                registerOnTop()
            }
        }
    }

    fun attach() {
        val dispatcher = activity.navigationEventDispatcher
        activity.lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_CREATE -> {
                        if (!overlayInputAdded) {
                            dispatcher.addInput(
                                overlayInput,
                                NavigationEventDispatcher.PRIORITY_OVERLAY,
                            )
                            overlayInputAdded = true
                        }
                        setDisabled(SettingsRepository.disablePredictiveBack)
                    }

                    Lifecycle.Event.ON_DESTROY -> {
                        detach(dispatcher)
                    }

                    else -> Unit
                }
            }
        )
        activity.lifecycleScope.launch {
            SettingsRepository.settings
                .map { it.disablePredictiveBack }
                .distinctUntilChanged()
                .collect { disabled ->
                    setDisabled(disabled)
                }
        }
    }

    private fun setDisabled(disabled: Boolean) {
        if (disabled) {
            registerOnTop()
        } else if (callbackRegistered) {
            activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback)
            callbackRegistered = false
        }
    }

    private fun registerOnTop() {
        if (activity.isDestroyed) return
        val invoker = activity.onBackInvokedDispatcher
        if (callbackRegistered) {
            invoker.unregisterOnBackInvokedCallback(callback)
        }
        invoker.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_OVERLAY,
            callback,
        )
        callbackRegistered = true
    }

    private fun detach(dispatcher: NavigationEventDispatcher) {
        setDisabled(false)
        if (overlayInputAdded) {
            try {
                dispatcher.removeInput(overlayInput)
            } catch (_: IllegalStateException) {
                // Dispatcher already disposed.
            }
            overlayInputAdded = false
        }
    }
}
