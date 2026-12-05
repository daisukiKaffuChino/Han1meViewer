package io.github.daisukikaffuchino.han1meviewer.ui.component

import android.os.Build
import android.view.View
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties

/**
 * 封装 Material 3 [DropdownMenu]，规避 Compose UI 1.13.1 + NavigationEvent 1.1.1 在 Android 14+ 上
 * Popup 通过 `OnBackInvokedOverlayInput`（`OnBackAnimationCallback`）关闭时因 `BackProgressAnimator`
 * 尾帧回调导致的 `IllegalStateException: This input is not added to any dispatcher.` 崩溃。
 */
@Composable
fun HanimeDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    scrollState: ScrollState = rememberScrollState(),
    properties: PopupProperties = PopupProperties(focusable = true),
    shape: Shape = MenuDefaults.shape,
    containerColor: Color = MenuDefaults.containerColor,
    tonalElevation: Dp = MenuDefaults.TonalElevation,
    shadowElevation: Dp = MenuDefaults.ShadowElevation,
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val handleBackViaPlainCallback =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            properties.focusable &&
            properties.dismissOnBackPress
    val effectiveProperties = if (handleBackViaPlainCallback) {
        PopupProperties(
            focusable = properties.focusable,
            dismissOnBackPress = false,
            dismissOnClickOutside = properties.dismissOnClickOutside,
            securePolicy = properties.securePolicy,
            excludeFromSystemGesture = properties.excludeFromSystemGesture,
            clippingEnabled = properties.clippingEnabled,
        )
    } else {
        properties
    }

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
        scrollState = scrollState,
        properties = effectiveProperties,
        shape = shape,
        containerColor = containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        border = border,
    ) {
        if (handleBackViaPlainCallback) {
            PopupPlainBackEffect(
                enabled = expanded,
                onDismissRequest = onDismissRequest,
            )
        }
        content()
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun PopupPlainBackEffect(
    enabled: Boolean,
    onDismissRequest: () -> Unit,
) {
    if (LocalInspectionMode.current) return
    val view = LocalView.current
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)

    DisposableEffect(view) {
        var registeredDispatcher: OnBackInvokedDispatcher? = null
        val callback = OnBackInvokedCallback {
            if (currentEnabled) {
                currentOnDismissRequest()
            }
        }

        fun register() {
            if (registeredDispatcher != null) return
            val dispatcher = view.findOnBackInvokedDispatcher() ?: return
            dispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                callback,
            )
            registeredDispatcher = dispatcher
        }

        fun unregister() {
            val dispatcher = registeredDispatcher ?: return
            try {
                dispatcher.unregisterOnBackInvokedCallback(callback)
            } catch (_: Exception) {
                // Popup window may already be detached.
            }
            registeredDispatcher = null
        }

        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                register()
            }

            override fun onViewDetachedFromWindow(v: View) {
                unregister()
            }
        }

        view.addOnAttachStateChangeListener(attachListener)
        if (view.isAttachedToWindow) {
            register()
        }

        onDispose {
            view.removeOnAttachStateChangeListener(attachListener)
            unregister()
        }
    }
}
