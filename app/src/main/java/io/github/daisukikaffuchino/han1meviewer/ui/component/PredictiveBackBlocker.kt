package io.github.daisukikaffuchino.han1meviewer.ui.component

import android.os.Build
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedDispatcher
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.findViewTreeNavigationEventDispatcherOwner
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository

/**
 * 在 Android 13+ 上按设置动态抑制窗口的预测性返回动画。
 *
 * 关键约束：
 * - 普通页面返回回调注册在 [OnBackInvokedDispatcher.PRIORITY_DEFAULT]，
 *   与系统输入法 [android.window.ImeOnBackInvokedDispatcher] 处于同一优先级，
 *   输入法弹出时会以 LIFO 顺序压在最上方，保证按返回先收起键盘而不是直接退出页面。
 * - 仅在存在启用中的 overlay 级处理器时才临时注册 [OnBackInvokedDispatcher.PRIORITY_OVERLAY] 回调。
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class WindowPredictiveBackBlocker(
    private val onBackInvokedDispatcher: () -> OnBackInvokedDispatcher,
    private val navigationEventDispatcher: NavigationEventDispatcher,
    private val onBackPressedDispatcher: OnBackPressedDispatcher,
    private val isHostAlive: () -> Boolean = { true },
) {
    private var defaultCallbackRegistered = false
    private var overlayCallbackRegistered = false
    private var inputsAttached = false
    private var disabled = false
    private var hasEnabledOverlayHandlers = false

    private val defaultCallback = OnBackInvokedCallback {
        onBackPressedDispatcher.onBackPressed()
    }

    private val overlayCallback = OnBackInvokedCallback {
        onBackPressedDispatcher.onBackPressed()
    }

    private val defaultInput = object : NavigationEventInput() {
        override fun onHasEnabledHandlersChanged(hasEnabledHandlers: Boolean) {
            if (disabled && hasEnabledHandlers) {
                // OnBackInvokedDefaultInput 刚刚在 PRIORITY_DEFAULT 注册了动画回调，
                // 立即将普通回调重新置顶到 PRIORITY_DEFAULT 栈顶以抑制预测性动画，
                // 同时不占用 PRIORITY_OVERLAY，避免抢占软键盘返回。
                registerDefaultOnTop()
            }
        }
    }

    private val overlayInput = object : NavigationEventInput() {
        override fun onHasEnabledHandlersChanged(hasEnabledHandlers: Boolean) {
            hasEnabledOverlayHandlers = hasEnabledHandlers
            updateOverlayCallback()
        }
    }

    fun attachInputs() {
        if (inputsAttached) return
        navigationEventDispatcher.addInput(defaultInput, NavigationEventDispatcher.PRIORITY_DEFAULT)
        navigationEventDispatcher.addInput(overlayInput, NavigationEventDispatcher.PRIORITY_OVERLAY)
        inputsAttached = true
        syncCallbacks()
    }

    fun setDisabled(disabled: Boolean) {
        if (this.disabled == disabled && (!disabled || defaultCallbackRegistered)) {
            return
        }
        this.disabled = disabled
        syncCallbacks()
    }

    fun detach() {
        disabled = false
        hasEnabledOverlayHandlers = false
        unregisterDefault()
        unregisterOverlay()
        if (inputsAttached) {
            try {
                navigationEventDispatcher.removeInput(defaultInput)
            } catch (_: IllegalStateException) {
                // Dispatcher already disposed.
            }
            try {
                navigationEventDispatcher.removeInput(overlayInput)
            } catch (_: IllegalStateException) {
                // Dispatcher already disposed.
            }
            inputsAttached = false
        }
    }

    private fun syncCallbacks() {
        if (disabled) {
            registerDefaultOnTop()
        } else {
            unregisterDefault()
        }
        updateOverlayCallback()
    }

    private fun updateOverlayCallback() {
        if (disabled && hasEnabledOverlayHandlers) {
            registerOverlayOnTop()
        } else {
            unregisterOverlay()
        }
    }

    private fun registerDefaultOnTop() {
        if (!isHostAlive()) return
        val invoker = onBackInvokedDispatcher()
        if (defaultCallbackRegistered) {
            invoker.unregisterOnBackInvokedCallback(defaultCallback)
        }
        invoker.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_DEFAULT,
            defaultCallback,
        )
        defaultCallbackRegistered = true
    }

    private fun unregisterDefault() {
        if (!defaultCallbackRegistered) return
        try {
            onBackInvokedDispatcher().unregisterOnBackInvokedCallback(defaultCallback)
        } catch (_: Exception) {
            // Window may already be detached.
        }
        defaultCallbackRegistered = false
    }

    private fun registerOverlayOnTop() {
        if (!isHostAlive()) return
        val invoker = onBackInvokedDispatcher()
        if (overlayCallbackRegistered) {
            invoker.unregisterOnBackInvokedCallback(overlayCallback)
        }
        invoker.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_OVERLAY,
            overlayCallback,
        )
        overlayCallbackRegistered = true
    }

    private fun unregisterOverlay() {
        if (!overlayCallbackRegistered) return
        try {
            onBackInvokedDispatcher().unregisterOnBackInvokedCallback(overlayCallback)
        } catch (_: Exception) {
            // Window may already be detached.
        }
        overlayCallbackRegistered = false
    }
}

/**
 * 为独立窗口的 [ComponentDialog]（如 ModalBottomSheet）同步应用内的“关闭预测性返回动画”设置。
 */
@Composable
internal fun DialogPredictiveBackEffect() {
    if (LocalInspectionMode.current || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val dialog = LocalView.current.findViewTreeNavigationEventDispatcherOwner() as? ComponentDialog ?: return
    val settings by SettingsRepository.settings.collectAsStateWithLifecycle()
    val disablePredictiveBack = settings.disablePredictiveBack
    val currentDisabled by rememberUpdatedState(disablePredictiveBack)

    val blocker = remember(dialog) {
        WindowPredictiveBackBlocker(
            onBackInvokedDispatcher = { dialog.onBackInvokedDispatcher },
            navigationEventDispatcher = dialog.navigationEventDispatcher,
            onBackPressedDispatcher = dialog.onBackPressedDispatcher,
            isHostAlive = { dialog.lifecycle.currentState != Lifecycle.State.DESTROYED },
        )
    }

    DisposableEffect(dialog, blocker) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_CREATE -> {
                    blocker.attachInputs()
                    blocker.setDisabled(currentDisabled)
                }

                Lifecycle.Event.ON_DESTROY -> {
                    blocker.detach()
                }

                else -> Unit
            }
        }
        dialog.lifecycle.addObserver(observer)
        onDispose {
            dialog.lifecycle.removeObserver(observer)
            blocker.detach()
        }
    }

    LaunchedEffect(dialog, blocker, disablePredictiveBack) {
        if (dialog.lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) {
            blocker.setDisabled(disablePredictiveBack)
        }
    }
}
