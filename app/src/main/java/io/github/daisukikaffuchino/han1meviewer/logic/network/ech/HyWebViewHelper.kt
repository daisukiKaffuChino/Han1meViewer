package io.github.daisukikaffuchino.han1meviewer.logic.network.ech

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import io.github.daisukikaffuchino.han1meviewer.HanimeConstants.HANIME_HOSTNAME
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.network.HDns
import io.github.daisukikaffuchino.han1meviewer.logic.network.HProxySelector
import io.github.daisukikaffuchino.han1meviewer.logic.network.interceptor.MediaCdnRefererInterceptor
import io.github.daisukikaffuchino.han1meviewer.replaceBackupMediaCdnHost
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.net.Proxy
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Routes protected WebView traffic through Conscrypt ECH with streaming responses
 * (preventing OOM on large subresources), and strips `Referer` for CDN77 image hosts
 * so hotlink checks on mirror/AV login pages do not return HTTP 403.
 */
object HyWebViewHelper {

    private const val TAG = "HY-ECH-WEBVIEW"
    private const val MAX_REDIRECTS = 5

    fun installWebView(
        webView: WebView,
        onFormLoginSuccess: ((String) -> Unit)? = null,
    ): EchWebBridge {
        val bridge = EchWebBridge(webView, onFormLoginSuccess)
        if (!shouldUseEchWebView()) return bridge
        webView.addJavascriptInterface(bridge, EchWebBridge.NAME)
        return bridge
    }

    fun injectBridge(webView: WebView, url: String?) {
        if (!shouldUseEchWebView()) return
        val host = url?.let { runCatching { URI(it).host }.getOrNull() } ?: return
        if (!EchHosts.isCoreDomain(host)) return
        runCatching {
            webView.evaluateJavascript(EchWebBridgeJs.script(HANIME_HOSTNAME), null)
        }.onFailure {
            EchLog.w(TAG, "Unable to inject ECH bridge: ${it.message}")
        }
    }

    fun intercept(request: WebResourceRequest): WebResourceResponse? {
        val uri = request.url ?: return null
        val rawUrl = uri.toString()
        val host = uri.host ?: return null
        val method = (request.method ?: "GET").uppercase(Locale.ROOT)

        // POST bodies are unavailable in shouldInterceptRequest; EchWebBridge handles them.
        if (method != "GET" || !rawUrl.startsWith("https://", ignoreCase = true)) return null

        val isCore = EchHosts.isCoreDomain(host)
        val isImageCdn = MediaCdnRefererInterceptor.isImageCdnHost(host)

        if (isImageCdn) {
            return interceptImageCdn(rawUrl, request)
        }
        if (!isCore || !shouldUseEchWebView()) return null

        if (!ConscryptEch.ready && !ConscryptEch.install()) {
            return if (EchTransportPolicy.shouldFailClosed(host)) {
                failClosed(host, "ECH transport is not ready")
            } else {
                null
            }
        }

        var lastError = "unknown error"
        repeat(2) { attempt ->
            try {
                val response = executeWithRedirects(
                    initialUrl = rawUrl,
                    initialHost = host,
                    request = request,
                    httpClient = echClient,
                )
                if (response != null) {
                    return toStreamingWebResourceResponse(response)
                }
            } catch (throwable: Throwable) {
                lastError = throwable.message ?: throwable.javaClass.simpleName
                EchLog.w(TAG, "WebView ECH request failed for $host (attempt ${attempt + 1}/2): $lastError")
                if (attempt == 0) {
                    EchDoh.invalidateEch(host)
                    try {
                        Thread.sleep(300)
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        return if (EchTransportPolicy.shouldFailClosed(host)) {
            failClosed(host, lastError)
        } else {
            null
        }
    }

    private fun interceptImageCdn(
        rawUrl: String,
        request: WebResourceRequest,
    ): WebResourceResponse? {
        val effectiveUrl = rawUrl.replaceBackupMediaCdnHost()
        return runCatching {
            val req = buildOkHttpRequest(
                url = effectiveUrl,
                request = request,
                includeCookies = false,
                stripReferer = true,
            )
            val response = mediaCdnClient.newCall(req).execute()
            toStreamingWebResourceResponse(response)
        }.onFailure {
            EchLog.w(TAG, "WebView CDN image fetch failed for ${hostOf(effectiveUrl)}: ${it.message}")
        }.getOrNull()
    }

    private fun executeWithRedirects(
        initialUrl: String,
        initialHost: String,
        request: WebResourceRequest,
        httpClient: OkHttpClient,
    ): Response? {
        var fetchUrl = initialUrl
        var redirects = 0
        while (true) {
            val req = buildOkHttpRequest(
                url = fetchUrl,
                request = request,
                includeCookies = true,
                stripReferer = MediaCdnRefererInterceptor.isImageCdnHost(hostOf(fetchUrl)),
            )
            val response = httpClient.newCall(req).execute()
            syncCookies(fetchUrl, response)

            if (response.code in 500..599) {
                val code = response.code
                response.close()
                throw IOException("upstream HTTP $code")
            }
            if (response.code in 300..399 && redirects < MAX_REDIRECTS) {
                val location = response.header("Location")?.trim()?.ifEmpty { null }
                if (location == null) {
                    return response
                }
                val nextUrl = resolveUrl(fetchUrl, location)
                val nextHost = hostOf(nextUrl)
                if (nextHost == null || !isSameOrSubdomain(nextHost, initialHost)) {
                    EchLog.d(TAG, "Cross-site redirect stopped in WebView ECH fetch: host=$nextHost")
                    response.close()
                    return null
                }
                response.close()
                fetchUrl = nextUrl
                redirects++
                continue
            }
            return response
        }
    }

    private fun buildOkHttpRequest(
        url: String,
        request: WebResourceRequest,
        includeCookies: Boolean,
        stripReferer: Boolean,
    ): Request {
        val builder = Request.Builder().url(url).get()
        request.requestHeaders.forEach { (key, value) ->
            if (key.equals("Host", true) ||
                key.equals("Content-Length", true) ||
                key.equals("Cookie", true) ||
                key.contains('\n') ||
                key.contains('\r')
            ) {
                return@forEach
            }
            if (stripReferer && key.equals("Referer", true)) {
                return@forEach
            }
            try {
                builder.header(key, value)
            } catch (_: Throwable) {
            }
        }
        if (includeCookies) {
            val cookie = runCatching {
                CookieManager.getInstance().getCookie(url)
            }.getOrNull()
            if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)
        }
        return builder.build()
    }

    private fun toStreamingWebResourceResponse(response: Response): WebResourceResponse {
        val headers = LinkedHashMap<String, String>()
        for ((name, value) in response.headers) {
            when {
                name.equals("Set-Cookie", ignoreCase = true) -> Unit
                name.equals("Content-Length", ignoreCase = true) -> Unit
                name.equals("Transfer-Encoding", ignoreCase = true) -> Unit
                name.isNotEmpty() -> headers[name] = value
            }
        }
        val contentType = headers.entries
            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.value ?: "text/html"
        val (mime, charset) = parseContentType(contentType)
        val statusCode = if (response.code in 300..399) 200 else response.code
        val reasonPhrase = response.message.ifBlank { "OK" }
        val stream = ResponseClosingInputStream(response)
        return WebResourceResponse(
            mime,
            charset,
            statusCode,
            reasonPhrase,
            headers,
            stream,
        )
    }

    private fun shouldUseEchWebView(): Boolean =
        SettingsRepository.useEch && !EchTransportPolicy.isProxyRoute()

    private fun syncCookies(url: String, response: Response) {
        val manager = CookieManager.getInstance()
        response.headers.values("Set-Cookie").forEach { raw ->
            var cookie = raw.replace(
                Regex(""";\s*Domain=[^;]+""", RegexOption.IGNORE_CASE),
                "",
            )
            cookie = cookie.replace(
                Regex(""";\s*Secure(?=;|$)""", RegexOption.IGNORE_CASE),
                "",
            )
            cookie = cookie.replace(
                Regex(""";\s*SameSite=[^;]+""", RegexOption.IGNORE_CASE),
                "; SameSite=Lax",
            )
            try {
                manager.setCookie(url, cookie)
            } catch (_: Throwable) {
            }
        }
        try {
            manager.flush()
        } catch (_: Throwable) {
        }
    }

    private fun parseContentType(value: String): Pair<String, String?> {
        var mime = "text/html"
        var charset: String? = "utf-8"
        value.split(';').forEachIndexed { index, part ->
            val trimmed = part.trim()
            if (index == 0) {
                mime = trimmed.ifBlank { "text/html" }
            } else if (trimmed.startsWith("charset=", ignoreCase = true)) {
                charset = trimmed.substringAfter('=').trim()
            }
        }
        return mime to charset
    }

    private fun isSameOrSubdomain(host: String, base: String): Boolean {
        val h = host.lowercase(Locale.ROOT)
        val b = base.lowercase(Locale.ROOT)
        return h == b || h.endsWith(".$b")
    }

    private fun hostOf(url: String): String? =
        runCatching { URI(url).host }.getOrNull()

    private fun resolveUrl(base: String, location: String): String =
        runCatching { URI(base).resolve(location).toString() }.getOrNull() ?: location

    private fun failClosed(host: String, reason: String): WebResourceResponse {
        EchLog.e(TAG, "fail-closed host=$host reason=$reason")
        val safeReason = reason
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        val page = """
            <!DOCTYPE html><html><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1"></head>
            <body style="font-family:sans-serif;padding:24px;line-height:1.6">
            <h3>连接失败</h3>
            <p>无法安全地连接到 $host，已阻止本次访问。</p>
            <p style="color:#888;font-size:13px">原因：$safeReason</p>
            <p style="color:#888;font-size:13px">可到「设置 - 网络」检查 DoH 配置后重试。</p>
            </body></html>
        """.trimIndent()
        return WebResourceResponse(
            "text/html",
            "utf-8",
            502,
            "Bad Gateway",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(page.toByteArray(Charsets.UTF_8)),
        )
    }

    private val echClient: OkHttpClient by lazy {
        ConscryptEch.install()
        OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .sslSocketFactory(ConscryptEch.socketFactory, ConscryptEch.trustManager)
            .dns(EchDns())
            .cookieJar(CookieJar.NO_COOKIES)
            .addInterceptor(MediaCdnRefererInterceptor())
            .addInterceptor(EchRetryInterceptor())
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val mediaCdnClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(HDns())
            .proxySelector(HProxySelector())
            .cookieJar(CookieJar.NO_COOKIES)
            .addInterceptor(MediaCdnRefererInterceptor())
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Streams OkHttp response bytes directly to WebView and guarantees the underlying
     * OkHttp [Response] is closed once WebView finishes reading or cancels the stream.
     */
    private class ResponseClosingInputStream(
        private val response: Response,
    ) : FilterInputStream(response.body.byteStream()) {
        override fun close() {
            try {
                super.close()
            } finally {
                try {
                    response.close()
                } catch (_: Throwable) {
                }
            }
        }
    }
}
