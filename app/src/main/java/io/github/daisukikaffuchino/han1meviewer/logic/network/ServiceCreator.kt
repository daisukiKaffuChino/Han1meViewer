package io.github.daisukikaffuchino.han1meviewer.logic.network

import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.network.interceptor.CloudflareInterceptor
import io.github.daisukikaffuchino.han1meviewer.logic.network.interceptor.GetchuInterceptor
import io.github.daisukikaffuchino.han1meviewer.logic.network.interceptor.MediaCdnRefererInterceptor
import io.github.daisukikaffuchino.han1meviewer.logic.network.interceptor.MediaRefererInterceptor
import io.github.daisukikaffuchino.han1meviewer.logic.network.interceptor.SpeedLimitInterceptor
import io.github.daisukikaffuchino.han1meviewer.logic.network.interceptor.UrlLoggingInterceptor
import io.github.daisukikaffuchino.han1meviewer.logic.network.interceptor.UserAgentInterceptor
import io.github.daisukikaffuchino.han1meviewer.logic.network.ech.echTransport
import io.github.daisukikaffuchino.utils.applicationContext
import okhttp3.Cache
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Protocol
import retrofit2.Retrofit
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * @project Hanime1
 * @author Yenaly Liew
 * @time 2022/06/08 008 22:35
 */
object ServiceCreator {

    private val cache = Cache(
        directory = File(applicationContext.cacheDir, "http_cache"),
        maxSize = 10 * 1024 * 1024
    )

    private val downloadSpeedLimitInterceptor = SpeedLimitInterceptor {
        SettingsRepository.downloadSpeedLimit
    }

    private val dns = HDns()

    inline fun <reified T> create(baseUrl: String): T = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(hClient)
        .build()
        .create(T::class.java)

    inline fun <reified T> createGetchu(baseUrl: String): T = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(getchuClient)
        .build()
        .create(T::class.java)

    /**
     * OkHttpClient
     */
    @Volatile
    var hClient: OkHttpClient = buildHClient()
        private set

    @Volatile
    var downloadClient: OkHttpClient = buildDownloadClient()
        private set

    @Volatile
    var getchuClient: OkHttpClient = buildGetchuClient()
        private set

    /**
     * Rebuild OkHttpClient
     */
    fun rebuildOkHttpClient() {
        hClient = buildHClient()
        downloadClient = buildDownloadClient()
        getchuClient = buildGetchuClient()
    }

    private fun OkHttpClient.Builder.applyHTransport(): OkHttpClient.Builder =
        if (SettingsRepository.useEch) echTransport(dns) else dns(dns)

    private fun buildGetchuClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(UrlLoggingInterceptor())
            .addInterceptor(GetchuInterceptor())
            .cookieJar(CookieJar.NO_COOKIES)
            .proxySelector(HProxySelector())
            .dns(dns)
            .build()
    }

    private fun buildDownloadClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .protocols(listOf(Protocol.HTTP_1_1))
            .addInterceptor(UserAgentInterceptor)
            // 影片 CDN 防盗链校验 Referer
            .addInterceptor(MediaRefererInterceptor)
            .addNetworkInterceptor(MediaCdnRefererInterceptor())
            .addInterceptor(downloadSpeedLimitInterceptor)
            .applyHTransport()
            .build()
    }

    /**
     * Build OkHttpClient
     */
    private fun buildHClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(UserAgentInterceptor)
            .addInterceptor(MediaCdnRefererInterceptor())
            .addInterceptor(UrlLoggingInterceptor())
            .addInterceptor(CloudflareInterceptor(applicationContext))
            .addInterceptor(SiteRotationMonitor)
            .cache(cache)
            .cookieJar(HCookieJar())
            .proxySelector(HProxySelector())
            .applyHTransport()
            .build()
    }

}
