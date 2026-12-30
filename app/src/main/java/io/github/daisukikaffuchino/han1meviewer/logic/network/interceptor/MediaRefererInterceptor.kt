package io.github.daisukikaffuchino.han1meviewer.logic.network.interceptor

import io.github.daisukikaffuchino.han1meviewer.HANIME_BASE_URL
import okhttp3.Interceptor
import okhttp3.Response

/**
 * 为影片等媒体请求补上 `Referer`（当前站点首页）。
 *
 * 部分镜像站的影片 CDN 校验 Referer 防盗链，缺失时返回占位影片的 HLS 清单而非真正的 MP4
 * （详见 [io.github.daisukikaffuchino.han1meviewer.HANIME_MEDIA_HEADERS]）。
 * 每次请求时读取 [HANIME_BASE_URL]，站点切换后立即生效，无需重建客户端。
 * 若目标主机属于 CDN77（[MediaCdnRefererInterceptor.isImageCdnHost]），则跳过不附加 Referer，
 * 避免非白名单镜像站触发 403。
 */
object MediaRefererInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        interceptWithBaseUrl(chain, HANIME_BASE_URL)

    internal fun interceptWithBaseUrl(chain: Interceptor.Chain, baseUrl: String): Response {
        val request = chain.request()
        if (MediaCdnRefererInterceptor.isImageCdnHost(request.url.host)) {
            return chain.proceed(request)
        }
        val withReferer = request.newBuilder()
            .header("Referer", baseUrl)
            .build()
        return chain.proceed(withReferer)
    }
}
