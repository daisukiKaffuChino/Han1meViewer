package io.github.daisukikaffuchino.han1meviewer.logic.network.interceptor

import io.github.daisukikaffuchino.han1meviewer.USER_AGENT
import io.github.daisukikaffuchino.han1meviewer.hanimeMediaHeadersFor
import io.github.daisukikaffuchino.han1meviewer.ui.player.formatMpvHttpHeaderFields
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaRefererTest {

    @Test
    fun hanimeMediaHeadersFor_attachesRefererForMirrorAndVideoCdnUrls() {
        val baseUrl = "https://www.hanime163.com/"
        val headers = hanimeMediaHeadersFor(
            url = "https://www.hanime163.com/jmpres/video.mp4",
            baseUrl = baseUrl,
        )
        assertEquals(baseUrl, headers["Referer"])
        assertEquals(USER_AGENT, headers["User-Agent"])
    }

    @Test
    fun hanimeMediaHeadersFor_omitsRefererForCdn77Hosts() {
        val baseUrl = "https://javchu.com/"
        val primary = hanimeMediaHeadersFor(
            url = "https://vdownload.hembed.com/video/sample.mp4",
            baseUrl = baseUrl,
        )
        val backup = hanimeMediaHeadersFor(
            url = "https://1497203185.rsc.cdn77.org/video/sample.mp4",
            baseUrl = baseUrl,
        )
        assertNull(primary["Referer"])
        assertEquals(USER_AGENT, primary["User-Agent"])
        assertNull(backup["Referer"])
        assertEquals(USER_AGENT, backup["User-Agent"])
    }

    @Test
    fun hanimeMediaHeadersFor_returnsEmptyForLocalUris() {
        assertTrue(hanimeMediaHeadersFor("file:///storage/emulated/0/a.mp4", "https://hanime1.me/").isEmpty())
        assertTrue(hanimeMediaHeadersFor("content://com.android.providers/media/1", "https://hanime1.me/").isEmpty())
        assertTrue(hanimeMediaHeadersFor("", "https://hanime1.me/").isEmpty())
    }

    @Test
    fun mediaRefererInterceptor_setsRefererForNonCdn77AndSkipsCdn77() {
        val mirrorReq = runThroughInterceptors(
            Request.Builder().url("https://www.hanime163.com/jmpres/abc").build(),
            Interceptor { chain ->
                MediaRefererInterceptor.interceptWithBaseUrl(chain, "https://www.hanime163.com/")
            },
        )
        assertEquals("https://www.hanime163.com/", mirrorReq.header("Referer"))

        val cdn77Req = runThroughInterceptors(
            Request.Builder().url("https://vdownload.hembed.com/video/123.mp4").build(),
            Interceptor { chain ->
                MediaRefererInterceptor.interceptWithBaseUrl(chain, "https://javchu.com/")
            },
        )
        assertNull(cdn77Req.header("Referer"))
    }

    @Test
    fun mediaCdnRefererInterceptor_stripsExistingRefererForCdn77() {
        val strippedReq = runThroughInterceptors(
            Request.Builder()
                .url("https://1497203185.rsc.cdn77.org/video/123.mp4")
                .header("Referer", "https://www.hanime163.com/")
                .build(),
            MediaCdnRefererInterceptor(),
        )
        assertNull(strippedReq.header("Referer"))
    }

    @Test
    fun formatMpvHttpHeaderFields_filtersUserAgentAndFormatsRemainingHeaders() {
        val formatted = formatMpvHttpHeaderFields(
            linkedMapOf(
                "Referer" to "https://www.hanime163.com/",
                "User-Agent" to USER_AGENT,
                "X-Test" to "1",
            )
        )
        assertEquals("Referer: https://www.hanime163.com/,X-Test: 1", formatted)

        val onlyUserAgent = formatMpvHttpHeaderFields(mapOf("user-agent" to USER_AGENT))
        assertEquals("", onlyUserAgent)
    }

    private fun runThroughInterceptors(
        request: Request,
        vararg interceptors: Interceptor,
    ): Request {
        var observed: Request? = null
        val client = OkHttpClient.Builder().apply {
            interceptors.forEach(::addInterceptor)
            addInterceptor { chain ->
                observed = chain.request()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("".toResponseBody(null))
                    .build()
            }
        }.build()
        client.newCall(request).execute().use { }
        return requireNotNull(observed)
    }
}
