package io.github.daisukikaffuchino.han1meviewer.logic.parser

import io.github.daisukikaffuchino.han1meviewer.logic.exception.ParseException
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotification
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationDropdown
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationPage
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationTarget
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** 解析 `/notifications` 整页，以及未读角标使用的 `/notifications/dropdown`。 */
object NotificationParser {

    fun parsePage(body: String, requestedPage: Int): UiState<HanimeNotificationPage> {
        val document = Jsoup.parse(body)
        val items = parseItems(document, "a.notif-page-item")
        if (items.isEmpty()) {
            // 有内容的页是一列 notif-page-item；空分类只渲染 notif-page-empty，没有列表容器。
            if (document.selectFirst("div.notif-page-list, div.notif-page-empty") != null) {
                return UiState.Empty
            }
            throw ParseException("Notification list and empty container are both missing.")
        }

        val currentPage = requestedPage.coerceAtLeast(1)
        val totalPages = maxOf(
            currentPage,
            document.select("a.page-link[href]")
                .mapNotNull { parseQuery(it.attr("href"))["page"]?.toIntOrNull() }
                .maxOrNull() ?: currentPage,
        )
        return UiState.Success(
            HanimeNotificationPage(
                items = items,
                currentPage = currentPage,
                totalPages = totalPages,
            )
        )
    }

    fun parseDropdown(body: String): UiState<HanimeNotificationDropdown> {
        val json = runCatching { Json.parseToJsonElement(body).jsonObject }
            .getOrElse { throw ParseException("Notification dropdown is not valid JSON.") }
        val html = json["html"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val reportedUnreadCount = json["unread_count"]?.jsonPrimitive?.intOrNull ?: 0
        val csrfToken = json["csrf_token"]?.jsonPrimitive?.contentOrNull
        val items = parseItems(Jsoup.parseBodyFragment(html), "a.notif-dropdown-item")
        return UiState.Success(
            HanimeNotificationDropdown(
                items = items,
                reportedUnreadCount = reportedUnreadCount,
                csrfToken = csrfToken,
            )
        )
    }

    private fun parseItems(document: Document, selector: String): List<HanimeNotification> =
        document.select(selector).mapNotNull(::parseItem)

    private fun parseItem(row: Element): HanimeNotification? {
        val id = row.attr("data-notif-id").trim().takeIf { it.isNotEmpty() } ?: return null
        val message = row.selectFirst(".notif-page-message, .notif-item-message")
            ?.text()?.trim().orEmpty()
        if (message.isEmpty()) return null
        val href = row.attr("href").trim().takeIf { it.isNotEmpty() }
        return HanimeNotification(
            id = id,
            kind = row.attr("data-notif-kind").trim().ifEmpty { "notification" },
            actor = row.selectFirst(".notif-page-actor, .notif-item-actor")?.text()?.trim()
                .orEmpty(),
            message = message,
            time = row.selectFirst(".notif-page-meta, .notif-item-time")?.text()?.trim().orEmpty(),
            avatarUrl = row.selectFirst(".notif-page-avatar img, .notif-item-avatar img")
                ?.attr("src")?.trim()?.takeIf { it.isNotEmpty() },
            thumbnailUrl = row.selectFirst(".notif-page-thumb img, .notif-item-thumb img")
                ?.attr("src")?.trim()?.takeIf { it.isNotEmpty() },
            isUnread = row.hasClass("is-unread"),
            target = parseTarget(href),
            rawHref = href,
        )
    }

    private fun parseTarget(href: String?): HanimeNotificationTarget? {
        if (href.isNullOrBlank() || !href.contains("/watch", ignoreCase = true)) return null
        val query = parseQuery(href)
        val videoCode = query["v"]?.takeIf { it.isNotBlank() } ?: return null
        return HanimeNotificationTarget(
            videoCode = videoCode,
            commentId = query["comment"]?.takeIf { it.isNotBlank() },
            replyId = query["reply"]?.takeIf { it.isNotBlank() },
        )
    }

    private fun parseQuery(href: String): Map<String, String> {
        val query = href.substringAfter('?', missingDelimiterValue = "")
            .substringBefore('#')
        if (query.isEmpty()) return emptyMap()
        return query.split('&').mapNotNull { part ->
            if (!part.contains('=')) return@mapNotNull null
            val key = part.substringBefore('=')
            val value = part.substringAfter('=')
            if (key.isBlank()) null else key to value
        }.toMap()
    }
}
