package io.github.daisukikaffuchino.han1meviewer.logic.parser

import io.github.daisukikaffuchino.han1meviewer.logic.model.UserAccount
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class HanimeUserParserTest {

    @Test
    fun `parses new readonly email input by id`() {
        val html = sampleAccountHtml("""<input id="email" type="email" value="new@example.com" disabled>""")

        val result = assertIs<UiState.Success<UserAccount>>(HanimeUserParser.userAccountPage(html))

        assertEquals("new@example.com", result.data.email)
        assertFalse(result.data.emailEditable)
        assertEquals("test-user", result.data.username)
        assertEquals("123456", result.data.userId)
    }

    @Test
    fun `falls back to legacy name email input and preserves editable state`() {
        val html = sampleAccountHtml("""<input name="email" type="email" value="legacy@example.com">""")

        val result = assertIs<UiState.Success<UserAccount>>(HanimeUserParser.userAccountPage(html))

        assertEquals("legacy@example.com", result.data.email)
        assertTrue(result.data.emailEditable)
    }

    @Test
    fun `marks email editable when new id input is not disabled`() {
        val html = sampleAccountHtml("""<input id="email" type="email" value="editable@example.com">""")

        val result = assertIs<UiState.Success<UserAccount>>(HanimeUserParser.userAccountPage(html))

        assertEquals("editable@example.com", result.data.email)
        assertTrue(result.data.emailEditable)
    }

    private fun sampleAccountHtml(emailInputTag: String): String = """
        <html>
            <body>
                <input type="hidden" name="_token" value="csrf-123">
                <img id="playlist-avatar" src="https://example.com/avatar.png">
                <div class="profile-sub-stats-id">@123456</div>
                <div id="user-modal-created">加入於 1年前</div>
                <div class="profile-sub-stats-new-line">12 訂閱 · 3 影片</div>
                <input name="name" value="test-user">
                $emailInputTag
            </body>
        </html>
    """.trimIndent()
}
