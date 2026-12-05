package io.github.daisukikaffuchino.han1meviewer.ui.navigation

import android.os.Build
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import java.util.IdentityHashMap

/**
 * 预测性返回（Predictive Back）progress 清洗分发器。
 *
 * 部分 OEM ROM（例如 vivo Android 14）在快速轻扫返回时会在 `BackEvent.getProgress()` 中下发 `NaN`，
 * 而 `navigationevent` / `navigation3` 未对 progress 做有限值校验，直接传入
 * `SeekableTransitionState.seekTo(progress)` 会触发 `IllegalArgumentException`。
 *
 * 在宿主 Activity 的 [OnBackInvokedDispatcher] 层直接包装 [OnBackAnimationCallback]，
 * 无需覆盖 Compose 的 `LocalNavigationEventDispatcherOwner`，从而避免污染独立窗口
 * （如 `ModalBottomSheet`、`AlertDialog`）自身的返回事件分发器。
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal class SanitizingOnBackInvokedDispatcher(
    private val delegate: () -> OnBackInvokedDispatcher,
) : OnBackInvokedDispatcher {

    private val wrappedCallbacks = IdentityHashMap<OnBackInvokedCallback, OnBackInvokedCallback>()

    override fun registerOnBackInvokedCallback(priority: Int, callback: OnBackInvokedCallback) {
        val target = if (callback is OnBackAnimationCallback) {
            synchronized(wrappedCallbacks) {
                wrappedCallbacks.getOrPut(callback) {
                    SanitizingBackAnimationCallback(callback)
                }
            }
        } else {
            callback
        }
        delegate().registerOnBackInvokedCallback(priority, target)
    }

    override fun unregisterOnBackInvokedCallback(callback: OnBackInvokedCallback) {
        val target = if (callback is OnBackAnimationCallback) {
            synchronized(wrappedCallbacks) {
                wrappedCallbacks.remove(callback) ?: callback
            }
        } else {
            callback
        }
        delegate().unregisterOnBackInvokedCallback(target)
    }
}

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private class SanitizingBackAnimationCallback(
    private val delegate: OnBackAnimationCallback,
) : OnBackAnimationCallback {

    private var lastGoodProgress = 0f

    override fun onBackStarted(backEvent: BackEvent) {
        lastGoodProgress = 0f
        delegate.onBackStarted(sanitize(backEvent))
    }

    override fun onBackProgressed(backEvent: BackEvent) {
        delegate.onBackProgressed(sanitize(backEvent))
    }

    override fun onBackInvoked() {
        lastGoodProgress = 0f
        delegate.onBackInvoked()
    }

    override fun onBackCancelled() {
        lastGoodProgress = 0f
        delegate.onBackCancelled()
    }

    private fun sanitize(event: BackEvent): BackEvent {
        val rawProgress = event.progress
        val safeProgress = if (rawProgress.isFinite() && rawProgress >= 0f) {
            rawProgress.coerceAtMost(1f).also { lastGoodProgress = it }
        } else {
            lastGoodProgress
        }
        val rawTouchX = event.touchX
        val safeTouchX = if (rawTouchX.isFinite() && rawTouchX >= 0f) rawTouchX else 0f
        val rawTouchY = event.touchY
        val safeTouchY = if (rawTouchY.isFinite() && rawTouchY >= 0f) rawTouchY else 0f

        if (safeProgress == rawProgress && safeTouchX == rawTouchX && safeTouchY == rawTouchY) {
            return event
        }
        return if (Build.VERSION.SDK_INT >= 36) {
            BackEvent(safeTouchX, safeTouchY, safeProgress, event.swipeEdge, event.frameTimeMillis)
        } else {
            BackEvent(safeTouchX, safeTouchY, safeProgress, event.swipeEdge)
        }
    }
}
