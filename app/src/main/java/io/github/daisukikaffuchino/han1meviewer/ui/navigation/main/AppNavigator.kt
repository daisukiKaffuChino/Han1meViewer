package io.github.daisukikaffuchino.han1meviewer.ui.navigation.main

import android.content.Intent
import androidx.lifecycle.ViewModel

/**
 * 顶层导航。
 *
 * 持有顶层返回栈（`TopLevelBackStack<HanimeScreen>`），并在允许导航后把 Activity
 * 收到的 Intent 同步翻译为路由。
 */
class AppNavigator : ViewModel() {

    val backStack = TopLevelBackStack<HanimeScreen>(HomeRoute)

    private var pendingIntent: Intent? = null
    private var launchIntentHandled = false

    /**
     * 处理首次启动 Intent。
     *
     * 配置变更重建 Activity 时 ViewModel 存活，`launchIntentHandled` 避免重复消费同一次启动 Intent；
     * 若此时尚未通过应用锁认证（`canNavigate == false`），仅暂存待认证通过后由 [consumePendingIntent] 消费。
     */
    fun onLaunchIntent(intent: Intent?, canNavigate: Boolean) {
        if (launchIntentHandled || intent == null) return
        launchIntentHandled = true
        onNewIntent(intent, canNavigate)
    }

    /** 处理运行时到达的新 Intent；未放行时暂存，已放行时直接翻译为路由。 */
    fun onNewIntent(intent: Intent?, canNavigate: Boolean) {
        if (intent == null) return
        if (canNavigate) {
            backStack.handleMainIntent(intent)
        } else {
            pendingIntent = intent
        }
    }

    /** 应用锁认证通过、主界面放行后调用，消费认证期间暂存的 Intent。 */
    fun consumePendingIntent() {
        val intent = pendingIntent ?: return
        pendingIntent = null
        backStack.handleMainIntent(intent)
    }
}
