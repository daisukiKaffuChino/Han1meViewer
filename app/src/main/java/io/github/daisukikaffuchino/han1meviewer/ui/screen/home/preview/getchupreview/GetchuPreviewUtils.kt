package io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.getchupreview

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ImageRequest
import io.github.daisukikaffuchino.han1meviewer.DESKTOP_USER_AGENT
import io.github.daisukikaffuchino.han1meviewer.logic.network.HDns
import io.github.daisukikaffuchino.han1meviewer.logic.network.HProxySelector
import okhttp3.OkHttpClient
import java.time.LocalDate
import java.util.concurrent.TimeUnit

internal fun currentGetchuDateCode(): String {
    val now = LocalDate.now()
    return "%04d%02d".format(now.year, now.monthValue)
}

internal fun shiftGetchuMonthCode(code: String, delta: Int): String {
    var year = code.substring(0, 4).toInt()
    var month = code.substring(4, 6).toInt() + delta
    while (month < 1) {
        month += 12
        year -= 1
    }
    while (month > 12) {
        month -= 12
        year += 1
    }
    return "%04d%02d".format(year, month)
}

internal fun getchuDateLabel(code: String): String {
    return "${code.substring(0, 4)}/${code.substring(4, 6).toInt()}"
}

internal fun getchuMonthOptions(centerCode: String): List<String> {
    return (-12..12).map { delta -> shiftGetchuMonthCode(centerCode, delta) }
}

@Composable
internal fun getchuImageRequest(url: String?): ImageRequest {
    val context = LocalContext.current
    return ImageRequest.Builder(context)
        .data(url)
        .build()
}

@Composable
internal fun rememberGetchuImageLoader(): ImageLoader {
    val context = LocalContext.current
    val isInspectionMode = LocalInspectionMode.current
    return remember(context, isInspectionMode) {
        if (isInspectionMode) {
            ImageLoader.Builder(context).build()
        } else {
            createGetchuImageLoader(context)
        }
    }
}

private val getchuImageClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .dns(HDns())
        .proxySelector(HProxySelector())
        .addInterceptor { chain ->
            val request = chain.request()
            val url = request.url
            val builder = request.newBuilder()
            if (url.host == "www.getchu.com" && url.encodedPath.startsWith("/brandnew/")) {
                builder
                    .header("User-Agent", DESKTOP_USER_AGENT)
                    .header("Referer", "https://www.getchu.com/")
                    .header("Cookie", "getchu_adalt_flag=getchu.com; gc=gc")
            }
            chain.proceed(builder.build())
        }
        .build()
}

internal fun createGetchuImageLoader(context: Context): ImageLoader {
    val appContext = context.applicationContext
    // 复用全局 ImageLoader 的内存/磁盘缓存，受统一上限与 onTrimMemory 管控，避免额外再占一份堆内存。
    return ImageLoader.Builder(appContext)
        .memoryCache { SingletonImageLoader.get(appContext).memoryCache }
        .diskCache { SingletonImageLoader.get(appContext).diskCache }
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { getchuImageClient }))
        }
        .build()
}
