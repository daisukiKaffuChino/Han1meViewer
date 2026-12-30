package io.github.daisukikaffuchino.han1meviewer.ui.player

import android.media.MediaPlayer
import androidx.annotation.StringRes
import androidx.media3.common.PlaybackException
import io.github.daisukikaffuchino.han1meviewer.R
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * 播放失败原因分类，用于播放器错误卡片展示原因。
 */
enum class PlayerErrorReason {

    /** 网络连接失败（断网、DNS 解析失败、连接被拒绝/重置等）。 */
    NETWORK,

    /** 连接或加载超时。 */
    TIMEOUT,

    /** 视频地址无效、已失效，或服务器拒绝访问（如 403/404/5xx、防盗链返回非媒体内容）。 */
    SOURCE_UNAVAILABLE,

    /** 本地文件不存在或已被删除。 */
    FILE_NOT_FOUND,

    /** 本地文件损坏、不完整，或远程媒体数据损坏。 */
    FILE_CORRUPTED,

    /** 视频格式/封装或 HLS 清单不受支持。 */
    FORMAT_UNSUPPORTED,

    /** 解码器初始化或解码失败（含设备能力不足、音频轨初始化失败）。 */
    DECODING_FAILED,

    /** 没有读取本地文件的权限。 */
    PERMISSION_DENIED,

    /** 视频受 DRM 版权保护，无法播放。 */
    DRM_PROTECTED,

    /** 无法归类的其他错误。 */
    UNKNOWN,
}

/** 该失败原因对用户展示的文案资源。 */
@get:StringRes
val PlayerErrorReason.messageRes: Int
    get() = when (this) {
        PlayerErrorReason.NETWORK -> R.string.player_error_reason_network
        PlayerErrorReason.TIMEOUT -> R.string.player_error_reason_timeout
        PlayerErrorReason.SOURCE_UNAVAILABLE -> R.string.player_error_reason_source_unavailable
        PlayerErrorReason.FILE_NOT_FOUND -> R.string.player_error_reason_file_not_found
        PlayerErrorReason.FILE_CORRUPTED -> R.string.player_error_reason_file_corrupted
        PlayerErrorReason.FORMAT_UNSUPPORTED -> R.string.player_error_reason_format_unsupported
        PlayerErrorReason.DECODING_FAILED -> R.string.player_error_reason_decoding_failed
        PlayerErrorReason.PERMISSION_DENIED -> R.string.player_error_reason_permission_denied
        PlayerErrorReason.DRM_PROTECTED -> R.string.player_error_reason_drm_protected
        PlayerErrorReason.UNKNOWN -> R.string.player_error_reason_unknown
    }

/**
 * 把内核异常归类为用户可理解的原因。
 *
 * ExoPlayer / CastPlayer 的 [PlaybackException] 自带错误码，优先按其错误码分类；
 * 其余异常沿 cause 链识别常见网络/文件异常。
 */
internal fun classifyPlayerError(error: Throwable?, isLocalSource: Boolean): PlayerErrorReason {
    val playbackError = error?.findCause<PlaybackException>()
    playbackError?.toPlayerErrorReason(isLocalSource)?.let { return it }
    return classifyCause(error, isLocalSource)
}

/**
 * 把系统 [MediaPlayer] 的 `(what, extra)` 错误码归类为用户可理解的原因。
 */
internal fun classifyMediaPlayerError(
    what: Int,
    extra: Int,
    isLocalSource: Boolean,
): PlayerErrorReason = when (extra) {
    MediaPlayer.MEDIA_ERROR_TIMED_OUT -> PlayerErrorReason.TIMEOUT
    MediaPlayer.MEDIA_ERROR_UNSUPPORTED -> PlayerErrorReason.FORMAT_UNSUPPORTED
    MediaPlayer.MEDIA_ERROR_MALFORMED -> PlayerErrorReason.FILE_CORRUPTED
    MediaPlayer.MEDIA_ERROR_IO ->
        if (isLocalSource) PlayerErrorReason.FILE_CORRUPTED else PlayerErrorReason.NETWORK
    else -> when (what) {
        MediaPlayer.MEDIA_ERROR_SERVER_DIED -> PlayerErrorReason.DECODING_FAILED
        else -> if (isLocalSource) PlayerErrorReason.FILE_CORRUPTED else PlayerErrorReason.UNKNOWN
    }
}

/**
 * 当前媒体地址是否指向本地文件（下载后播放的 `content://` / `file://` / `fd://`）。
 */
internal fun String?.isLocalMediaSource(): Boolean {
    val scheme = this?.substringBefore(':', missingDelimiterValue = "")
        .orEmpty()
        .lowercase()
    return scheme == "file" || scheme == "content" || scheme == "fd"
}

private fun PlaybackException.toPlayerErrorReason(isLocalSource: Boolean): PlayerErrorReason? =
    when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED -> PlayerErrorReason.NETWORK

        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_TIMEOUT -> PlayerErrorReason.TIMEOUT

        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
        PlaybackException.ERROR_CODE_REMOTE_ERROR -> PlayerErrorReason.SOURCE_UNAVAILABLE

        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> PlayerErrorReason.FILE_NOT_FOUND

        PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> PlayerErrorReason.PERMISSION_DENIED

        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ->
            if (isLocalSource) PlayerErrorReason.FILE_CORRUPTED
            else PlayerErrorReason.SOURCE_UNAVAILABLE

        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> PlayerErrorReason.FILE_CORRUPTED

        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> PlayerErrorReason.FORMAT_UNSUPPORTED

        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED -> PlayerErrorReason.DECODING_FAILED

        PlaybackException.ERROR_CODE_DRM_UNSPECIFIED,
        PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED,
        PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR,
        PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
        PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION,
        PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR,
        PlaybackException.ERROR_CODE_DRM_DEVICE_REVOKED,
        PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED -> PlayerErrorReason.DRM_PROTECTED

        else -> null
    }

private fun classifyCause(error: Throwable?, isLocalSource: Boolean): PlayerErrorReason {
    var current = error
    var ioFallback: PlayerErrorReason? = null
    while (current != null) {
        when (current) {
            is SocketTimeoutException -> return PlayerErrorReason.TIMEOUT

            is UnknownHostException,
            is ConnectException,
            is NoRouteToHostException,
            is SocketException,
            is SSLException -> return PlayerErrorReason.NETWORK

            is SecurityException -> return PlayerErrorReason.PERMISSION_DENIED

            is FileNotFoundException -> return PlayerErrorReason.FILE_NOT_FOUND

            // 泛化 IO 异常：本地文件读出问题多为文件损坏，远端则为网络问题
            is IOException -> if (ioFallback == null) {
                ioFallback = if (isLocalSource) PlayerErrorReason.FILE_CORRUPTED
                else PlayerErrorReason.NETWORK
            }
        }
        current = current.cause
    }
    return ioFallback ?: PlayerErrorReason.UNKNOWN
}

private inline fun <reified T : Throwable> Throwable.findCause(): T? {
    var current: Throwable? = this
    while (current != null) {
        if (current is T) return current
        current = current.cause
    }
    return null
}
