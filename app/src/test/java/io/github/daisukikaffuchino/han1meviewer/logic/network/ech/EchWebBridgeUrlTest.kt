package io.github.daisukikaffuchino.han1meviewer.logic.network.ech

import io.github.daisukikaffuchino.han1meviewer.HanimeConstants.HANIME_HOSTNAME
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EchWebBridgeUrlTest {

    @Test
    fun `isProtectedUrl accepts protected https hosts and rejects plaintext or non-protected urls`() {
        assertTrue(EchWebBridge.isProtectedUrl("https://hanime1.me/login"))
        assertTrue(EchWebBridge.isProtectedUrl("https://www.hanime1.me/watch?v=123"))
        assertFalse(EchWebBridge.isProtectedUrl("http://hanime1.me/login"))
        assertFalse(EchWebBridge.isProtectedUrl("https://attacker.example/login"))
        assertFalse(EchWebBridge.isProtectedUrl("file:///data/data/pkg/files/secret"))
        assertFalse(EchWebBridge.isProtectedUrl("javascript:alert(1)"))
        assertFalse(EchWebBridge.isProtectedUrl("/cdn-cgi/challenge-platform/test"))
        assertFalse(EchWebBridge.isProtectedUrl(null))
    }

    @Test
    fun `resolveProtectedUrl resolves relative urls on protected pages`() {
        val page = "https://hanime1.me/watch?v=408583"

        assertEquals(
            "https://hanime1.me/cdn-cgi/challenge-platform/h/b/orchestrate",
            EchWebBridge.resolveProtectedUrl("/cdn-cgi/challenge-platform/h/b/orchestrate", page),
        )
        assertEquals(
            "https://hanime1.me/login",
            EchWebBridge.resolveProtectedUrl("login", page),
        )
        assertEquals(
            "https://www.hanime1.me/api/like",
            EchWebBridge.resolveProtectedUrl("//www.hanime1.me/api/like", page),
        )
        assertEquals(
            "https://hanime1.me/api/fav",
            EchWebBridge.resolveProtectedUrl("https://hanime1.me/api/fav", page),
        )
    }

    @Test
    fun `resolveProtectedUrl blocks untrusted page origin and cross-origin targets`() {
        // 恶意页面尝试调用桥接访问受保护站（SOP 绕过防护）
        assertNull(
            EchWebBridge.resolveProtectedUrl(
                rawUrl = "https://hanime1.me/user",
                trustedPageUrl = "https://attacker.example/exploit.html",
            ),
        )
        assertNull(
            EchWebBridge.resolveProtectedUrl(
                rawUrl = "https://hanime1.me/user",
                trustedPageUrl = null,
            ),
        )
        // 受保护页面尝试指向外部域名或降级协议
        assertNull(
            EchWebBridge.resolveProtectedUrl(
                rawUrl = "https://attacker.example/steal",
                trustedPageUrl = "https://hanime1.me/login",
            ),
        )
        assertNull(
            EchWebBridge.resolveProtectedUrl(
                rawUrl = "http://hanime1.me/login",
                trustedPageUrl = "https://hanime1.me/login",
            ),
        )
        assertNull(
            EchWebBridge.resolveProtectedUrl(
                rawUrl = "javascript:alert(1)",
                trustedPageUrl = "https://hanime1.me/login",
            ),
        )
    }

    @Test
    fun `bridge javascript resolves urls before invoking nativeSend`() {
        val js = EchWebBridgeJs.script(HANIME_HOSTNAME)
        assertTrue(js.contains("function resolveUrl(url)"))
        assertTrue(js.contains("nativeSend(method, resolvedUrl,"))
        assertTrue(js.contains("nativeSend(state.method, resolvedUrl,"))
    }
}
