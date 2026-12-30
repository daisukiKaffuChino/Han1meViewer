package io.github.daisukikaffuchino.han1meviewer.logic.repository

import io.github.daisukikaffuchino.han1meviewer.logic.Parser
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationFilter
import io.github.daisukikaffuchino.han1meviewer.logic.network.HanimeApi
import io.github.daisukikaffuchino.han1meviewer.logic.network.websiteIOFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 评论与点赞通知接口仓库。
 */
object NotificationRepository {

    fun getNotifications(filter: HanimeNotificationFilter, page: Int) = websiteIOFlow(
        request = { HanimeApi.getNotifications(filter.queryValue, page) },
        action = { Parser.notifications(it, page) },
    )

    fun getNotificationDropdown() = websiteIOFlow(
        request = { HanimeApi.getNotificationDropdown() },
        action = Parser::notificationDropdown,
    )

    /**
     * 网站只在点击未读通知时标记已读。请求失败返回 false，由调用方恢复/刷新未读数。
     * 网站发送的是 JSON `{type}`，类型值来自通知条目的 `data-notif-kind`。
     */
    suspend fun markNotificationRead(
        notificationId: String,
        type: String,
        csrfToken: String?,
    ): Boolean = withContext(Dispatchers.IO) {
        if (csrfToken.isNullOrBlank()) return@withContext false
        try {
            HanimeApi.markNotificationRead(
                id = notificationId,
                type = type,
                csrfToken = csrfToken,
            ).isSuccessful
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }
}
