package io.github.daisukikaffuchino.han1meviewer.logic.parser

import io.github.daisukikaffuchino.han1meviewer.logic.exception.ParseException
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationDisplayType
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationDropdown
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationPage
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationParserTest {

    @Test
    fun `parses notification page with reply target, like type, and pagination`() {
        val html = """
            <html>
              <body>
                <div class="notif-page-list">
                  <a class="notif-page-item is-unread"
                     data-notif-id="1001"
                     data-notif-kind="reply"
                     href="https://hanime1.me/watch?v=410028&comment=880&reply=990">
                    <div class="notif-page-avatar"><img src="https://cdn.example.com/a1.jpg" /></div>
                    <div class="notif-page-actor">Alice</div>
                    <div class="notif-page-message">回覆了你的評論：「好耶」</div>
                    <div class="notif-page-meta">5分鐘前</div>
                    <div class="notif-page-thumb"><img src="https://cdn.example.com/t1.jpg" /></div>
                  </a>
                  <a class="notif-page-item"
                     data-notif-id="1002"
                     data-notif-kind="like"
                     href="/watch?v=410028&comment=880">
                    <div class="notif-page-actor">Bob</div>
                    <div class="notif-page-message">讚了你的評論：「好耶」</div>
                    <div class="notif-page-meta">1小時前</div>
                  </a>
                </div>
                <ul class="pagination">
                  <li><a class="page-link" href="/notifications?filter=all&page=1">1</a></li>
                  <li><a class="page-link" href="/notifications?filter=all&page=3">3</a></li>
                </ul>
              </body>
            </html>
        """.trimIndent()

        val result = assertIs<UiState.Success<HanimeNotificationPage>>(
            NotificationParser.parsePage(html, requestedPage = 1)
        )
        assertEquals(1, result.data.currentPage)
        assertEquals(3, result.data.totalPages)
        assertTrue(result.data.hasMore)
        assertEquals(2, result.data.items.size)

        val first = result.data.items[0]
        assertEquals("1001", first.id)
        assertEquals("reply", first.kind)
        assertEquals("Alice", first.actor)
        assertTrue(first.isUnread)
        assertEquals(HanimeNotificationDisplayType.REPLY, first.displayType)
        assertEquals("410028", first.target?.videoCode)
        assertEquals("880", first.target?.commentId)
        assertEquals("990", first.target?.replyId)

        val second = result.data.items[1]
        assertEquals("1002", second.id)
        assertFalse(second.isUnread)
        // 「讚了你的評論」含「評論」字樣，但必須優先判定為點讚。
        assertEquals(HanimeNotificationDisplayType.LIKE, second.displayType)
        assertEquals("410028", second.target?.videoCode)
        assertEquals("880", second.target?.commentId)
        assertNull(second.target?.replyId)
    }

    @Test
    fun `returns Empty when empty notification container is present`() {
        val html = """<html><body><div class="notif-page-empty">暫無通知</div></body></html>"""
        assertIs<UiState.Empty>(NotificationParser.parsePage(html, requestedPage = 1))
    }

    @Test
    fun `throws ParseException when notification page structure is missing`() {
        assertFailsWith<ParseException> {
            NotificationParser.parsePage("<html><body>unexpected</body></html>", requestedPage = 1)
        }
    }

    @Test
    fun `parses dropdown json with csrf token and unread items`() {
        val body = """
            {
              "unread_count": 2,
              "csrf_token": "tok-xyz",
              "html": "<a class=\"notif-dropdown-item is-unread\" data-notif-id=\"2001\" data-notif-kind=\"notification\" href=\"/watch?v=12345&comment=66\"><span class=\"notif-item-actor\">Carol</span><span class=\"notif-item-message\">commented on your video</span><span class=\"notif-item-time\">2m ago</span></a>"
            }
        """.trimIndent()

        val result = assertIs<UiState.Success<HanimeNotificationDropdown>>(
            NotificationParser.parseDropdown(body)
        )
        assertEquals(2, result.data.reportedUnreadCount)
        assertEquals(1, result.data.unreadItemCount)
        assertEquals("tok-xyz", result.data.csrfToken)
        assertEquals("2001", result.data.items.single().id)
        assertEquals("12345", result.data.items.single().target?.videoCode)
        assertEquals("66", result.data.items.single().target?.commentId)
    }
}
