package io.github.daisukikaffuchino.han1meviewer.util

import android.content.Context
import androidx.annotation.StringRes
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.state.HanimeErrorKind
import io.github.daisukikaffuchino.han1meviewer.logic.state.toHanimeError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Suspend extension that allows to suspend [Call] inside coroutine.
 */
suspend fun Call.await(): Response {
    return suspendCancellableCoroutine { continuation ->
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isCancelled) return
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                continuation.resume(response)
            }
        })
        continuation.invokeOnCancellation { cancel() }
    }
}

/**
 * Run suspend catching
 *
 * @param block suspend block
 */
inline fun <R> runSuspendCatching(block: () -> R): Result<R> {
    return try {
        Result.success(block())
    } catch (c: CancellationException) {
        throw c
    } catch (e: Throwable) {
        Result.failure(e)
    }
}

/**
 * 返回明确匹配的错误提示字符串资源 ID；无法归类时返回 `null`。
 *
 * 优先按结构化错误类型（[HanimeErrorKind]）判断，必要时回退到异常信息中的关键字匹配。
 */
internal fun Throwable.toKnownErrorMessageRes(): Int? {
    val rawMessage = message.orEmpty().lowercase()
    val kind = toHanimeError().kind
    return when {
        kind == HanimeErrorKind.Dns ||
                rawMessage.contains("unable to resolve host") ||
                rawMessage.contains("no address associated with hostname") -> {
            R.string.home_error_dns
        }

        kind == HanimeErrorKind.Timeout || rawMessage.contains("timeout") -> {
            R.string.home_error_timeout
        }

        kind == HanimeErrorKind.Tls ||
                rawMessage.contains("ssl") ||
                rawMessage.contains("certificate") -> {
            R.string.home_error_ssl
        }

        kind == HanimeErrorKind.Connect || rawMessage.contains("failed to connect") -> {
            R.string.home_error_connect
        }

        kind == HanimeErrorKind.ConnectionReset -> {
            R.string.home_error_connection_interrupted
        }

        kind == HanimeErrorKind.IpBlocked -> {
            R.string.cloudflare_ip_block_warning
        }

        kind == HanimeErrorKind.CloudflareChallenge -> {
            R.string.cloudflare_network_mismatch
        }

        kind == HanimeErrorKind.NotFound -> {
            R.string.video_might_not_exist
        }

        kind == HanimeErrorKind.NotLoggedIn -> {
            R.string.not_logged_in_currently
        }

        kind == HanimeErrorKind.InvalidCredentials -> {
            R.string.account_or_password_wrong
        }

        kind == HanimeErrorKind.SessionExpired -> {
            R.string.login_state_expired
        }

        kind == HanimeErrorKind.Parse -> {
            R.string.parse_error_msg
        }

        rawMessage.contains("connection reset") -> {
            R.string.home_error_connection_reset
        }

        rawMessage.contains("403") -> {
            R.string.home_error_forbidden
        }

        rawMessage.contains("404") -> {
            R.string.home_error_not_found
        }

        rawMessage.contains("500") || rawMessage.contains("502") ||
                rawMessage.contains("503") || rawMessage.contains("504") -> {
            R.string.home_error_server_unavailable
        }

        else -> null
    }
}

/**
 * 把异常映射为对应的错误提示字符串资源。
 *
 * 优先按结构化错误类型（[HanimeErrorKind]）判断，必要时回退到异常信息中的关键字匹配。
 * 逻辑层不再自带本地化文案，用户可见文案统一走这里（配合 [toUiMessage]）。
 *
 * @receiver 网络 / 解析 / 账号等流程抛出的异常
 * @return 错误提示的字符串资源 ID
 */
fun Throwable.toNetworkErrorMessageRes(): Int =
    toKnownErrorMessageRes() ?: R.string.home_error_generic

internal fun Throwable.resolveUiMessage(
    @StringRes fallbackResId: Int = R.string.home_error_generic,
    resolveString: (Int) -> String,
): String {
    val knownRes = toKnownErrorMessageRes()
    if (knownRes != null) {
        return resolveString(knownRes)
    }
    val raw = message
    return if (toHanimeError().kind == HanimeErrorKind.Unknown && !raw.isNullOrBlank()) {
        raw
    } else {
        resolveString(fallbackResId)
    }
}

/**
 * 用户可见的错误文案。
 *
 * 1. 能明确归类（结构化类型或常见网络/HTTP 关键字）的错误一律走本地化资源；
 * 2. 未分类且带有原始信息的错误原样显示（例如服务端返回的表单错误）；
 * 3. 其余未分类或无原始信息的错误回退到 [fallbackResId]。
 */
fun Throwable.toUiMessage(
    context: Context,
    @StringRes fallbackResId: Int = R.string.home_error_generic,
): String = resolveUiMessage(fallbackResId, context::getString)
