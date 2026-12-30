package io.github.daisukikaffuchino.han1meviewer.logic.parser

import io.github.daisukikaffuchino.han1meviewer.logic.model.VideoComments
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CommentReplyParserTest {

    @Test
    fun `parses 2026-12 single-node replies with data-reply-id`() {
        val repliesHtml = """
            <div id="reply-start-880">
              <div data-reply-id="901">
                <img src="https://cdn.example.com/u1.png" />
                <div class="comment-index-text"><a href="/user/1">UserOne</a><span>1小時前</span></div>
                <div class="comment-index-text">第一條新版回覆</div>
                <span class="report-btn" data-reportable-id="901" data-reportable-type="reply"></span>
                <input id="foreign_id" value="901" />
                <input name="comment-likes-count" value="7" />
                <input name="like-comment-status" value="1" />
              </div>
              <div data-reply-id="902">
                <img src="https://cdn.example.com/u2.png" />
                <div class="comment-index-text"><a href="/user/2">UserTwo</a><span>30分鐘前</span></div>
                <div class="comment-index-text">第二條新版回覆</div>
                <span>thumb_up</span><span>3</span>
              </div>
            </div>
        """.trimIndent()
        val json = """{"replies": ${kotlinx.serialization.json.JsonPrimitive(repliesHtml)}}"""

        val result = assertIs<UiState.Success<VideoComments>>(
            CommentReplyParser.parseReplies(json)
        )
        assertEquals(2, result.data.videoComment.size)

        val first = result.data.videoComment[0]
        assertEquals("901", first.id)
        assertEquals("UserOne", first.username)
        assertEquals("第一條新版回覆", first.content)
        assertEquals(7, first.thumbUp)
        assertTrue(first.post.likeCommentStatus)
        assertTrue(first.matchesCommentId("901"))

        val second = result.data.videoComment[1]
        assertEquals("902", second.id)
        assertEquals(3, second.thumbUp)
        assertTrue(second.matchesCommentId("902"))
    }

    @Test
    fun `parses legacy paired reply nodes`() {
        val html = """
            <div id="reply-start-100">
              <div class="reply-basic">
                <img src="https://cdn.example.com/u3.png" />
                <div class="comment-index-text"><a href="/user/3">LegacyUser</a><span>2天前</span></div>
                <div class="comment-index-text">舊版成對回覆</div>
                <span class="report-btn" data-reportable-id="301" data-reportable-type="reply"></span>
              </div>
              <div class="reply-like-form">
                <input id="foreign_id" value="301" />
                <input name="comment-likes-count" value="5" />
                <span style="color:red">icon</span>
                <span style="color:white">5</span>
              </div>
            </div>
        """.trimIndent()

        val replies = CommentReplyParser.parseReplyHtml(html)
        assertEquals(1, replies.size)
        val item = replies.single()
        assertEquals("LegacyUser", item.username)
        assertEquals(5, item.thumbUp)
        assertTrue(item.matchesCommentId("301"))
    }

    @Test
    fun `parses single posted reply in new data-reply-id structure`() {
        val singleHtml = """
            <div data-reply-id="999">
              <img src="https://cdn.example.com/me.png" />
              <div class="comment-index-text"><a href="/user/9">Me</a><span>剛剛</span></div>
              <div class="comment-index-text">剛發出的回覆</div>
              <input id="foreign_id" value="999" />
              <input name="comment-likes-count" value="0" />
            </div>
        """.trimIndent()

        val reply = CommentReplyParser.parseSingleReplyHtml(singleHtml)
        assertNotNull(reply)
        assertEquals("999", reply.id)
        assertEquals("剛發出的回覆", reply.content)
    }
}
