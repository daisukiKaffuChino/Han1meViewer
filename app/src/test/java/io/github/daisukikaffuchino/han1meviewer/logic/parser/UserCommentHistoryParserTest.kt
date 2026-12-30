package io.github.daisukikaffuchino.han1meviewer.logic.parser

import io.github.daisukikaffuchino.han1meviewer.logic.exception.ParseException
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserCommentHistoryKind
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserCommentHistoryPage
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UserCommentHistoryParserTest {

    @Test
    fun `parses comment and reply history rows with pagination`() {
        val html = """
            <html>
              <body>
                <div class="user-activity-row" id="user-tab-item-comments-comment-501">
                  <img class="main-thumb" src="https://cdn.example.com/c501.jpg" />
                  <h4 class="video-title">
                    <a href="https://hanime1.me/watch?v=410028&comment=501">這部超讚！</a>
                  </h4>
                  <div class="meta-author"><a href="/watch?v=410028">示例番劇 EP1</a></div>
                  <div class="meta-stats">
                    <span>評論</span>
                    <span>1,234 讚</span>
                    <span>3天前</span>
                  </div>
                </div>
                <div class="user-activity-row" id="user-tab-item-comments-reply-702">
                  <h4 class="video-title">
                    <a href="https://hanime1.me/watch?v=410028&comment=501&reply=702">同意樓上</a>
                  </h4>
                  <div class="meta-author"><a href="#">評論 • 這部超讚！</a></div>
                  <div class="meta-stats">
                    <span>回覆</span>
                    <span>9 讚</span>
                    <span>2小時前</span>
                  </div>
                </div>
                <div class="user-activity-row" id="user-tab-item-comments-comment-503">
                  <h4 class="video-title">
                    <a href="#">已失效影片的評論</a>
                  </h4>
                  <div class="meta-stats">
                    <span>評論</span>
                    <span>0</span>
                    <span>1年前</span>
                  </div>
                </div>
                <ul class="pagination">
                  <li><a class="page-link" href="/user/42/comments?sub=all&page=2">2</a></li>
                </ul>
              </body>
            </html>
        """.trimIndent()

        val result = assertIs<UiState.Success<UserCommentHistoryPage>>(
            UserCommentHistoryParser.parse(html, requestedPage = 1)
        )
        assertEquals(1, result.data.currentPage)
        assertEquals(2, result.data.totalPages)
        assertTrue(result.data.hasMore)
        assertEquals(3, result.data.items.size)

        val comment = result.data.items[0]
        assertEquals("501", comment.id)
        assertEquals(UserCommentHistoryKind.COMMENT, comment.kind)
        assertEquals("410028", comment.videoCode)
        assertEquals("501", comment.commentId)
        assertNull(comment.replyId)
        assertEquals(1234, comment.likeCount)
        assertEquals("3天前", comment.date)
        assertEquals("示例番劇 EP1", comment.context)

        val reply = result.data.items[1]
        assertEquals("702", reply.id)
        assertEquals(UserCommentHistoryKind.REPLY, reply.kind)
        assertEquals("410028", reply.videoCode)
        assertEquals("501", reply.commentId)
        assertEquals("702", reply.replyId)
        assertEquals(9, reply.likeCount)

        val deadLink = result.data.items[2]
        assertEquals("503", deadLink.id)
        assertNull(deadLink.videoCode)
        assertEquals("503", deadLink.commentId)
        assertFalse(deadLink.content.isBlank())
    }

    @Test
    fun `returns Empty when empty activity placeholder is present`() {
        val html = """<html><body><div class="user-activity-empty">暫無評論</div></body></html>"""
        assertIs<UiState.Empty>(UserCommentHistoryParser.parse(html, requestedPage = 1))
    }

    @Test
    fun `throws ParseException when rows and empty placeholder are missing`() {
        assertFailsWith<ParseException> {
            UserCommentHistoryParser.parse("<html><body>broken</body></html>", requestedPage = 1)
        }
    }
}
