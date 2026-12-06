package io.github.daisukikaffuchino.han1meviewer.logic.network.interceptor

import okhttp3.Interceptor
import okhttp3.Response
import io.github.daisukikaffuchino.han1meviewer.logic.model.DOWNLOAD_SPEED_BYTES

class SpeedLimitInterceptor(
    private val maxSpeedProvider: () -> Long,
) : Interceptor {

    constructor(maxSpeed: Long) : this({ maxSpeed })

    companion object {
        const val NO_LIMIT_INDEX = 0

        @JvmField
        val SPEED_BYTES = DOWNLOAD_SPEED_BYTES
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val body = response.body
        return response.newBuilder()
            .body(SpeedLimitResponseBody(body, maxSpeedProvider()))
            .build()
    }
}
