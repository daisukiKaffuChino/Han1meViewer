package io.github.daisukikaffuchino.han1meviewer.logic.network.interceptor

import io.github.daisukikaffuchino.han1meviewer.HANIME_BACKUP_MEDIA_CDN_HOST
import io.github.daisukikaffuchino.han1meviewer.HANIME_MEDIA_CDN_HOST
import okhttp3.Interceptor
import okhttp3.Response
import java.util.Locale

/**
 * 剥离发往图片 CDN（CDN77）请求上的 `Referer` 请求头。
 *
 * CDN77 对 `vdownload.hembed.com` 与 `1497203185.rsc.cdn77.org` 做了 Referer 白名单防盗链：
 * 携带非白名单域名（如 `javchu.com` 镜像页）的 Referer 会直接返回 403，而不带 Referer
 * 则按直接访问放行。其余域名（如 getchu / 主站）保持原样不受影响。
 */
class MediaCdnRefererInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!isImageCdnHost(request.url.host) || request.header("Referer") == null) {
            return chain.proceed(request)
        }
        val stripped = request.newBuilder()
            .removeHeader("Referer")
            .build()
        return chain.proceed(stripped)
    }

    companion object {
        private val IMAGE_CDN_HOSTS = setOf(
            HANIME_MEDIA_CDN_HOST.lowercase(Locale.ROOT),
            HANIME_BACKUP_MEDIA_CDN_HOST.lowercase(Locale.ROOT),
        )

        fun isImageCdnHost(host: String?): Boolean {
            if (host.isNullOrBlank()) return false
            return host.trim().trimEnd('.').lowercase(Locale.ROOT) in IMAGE_CDN_HOSTS
        }
    }
}
