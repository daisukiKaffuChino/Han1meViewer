package io.github.daisukikaffuchino.han1meviewer.ui.player

import android.app.ActivityManager
import android.content.Context
import android.view.Surface
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import io.github.daisukikaffuchino.han1meviewer.USER_AGENT
import io.github.daisukikaffuchino.utils.LogUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

@OptIn(UnstableApi::class)
class ExoPlaybackEngine(
    context: Context,
) : PlaybackEngine, Player.Listener {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val player = ExoPlayer.Builder(appContext)
        .setLoadControl(createLoadControl(appContext))
        .build()
        .apply {
            addListener(this@ExoPlaybackEngine)
        }
    private val mutableState = MutableStateFlow(PlaybackEngineState())
    private val mutableProgress = MutableStateFlow(PlaybackProgress())
    private var progressJob: Job? = null
    private var released = false

    override val state: StateFlow<PlaybackEngineState> = mutableState.asStateFlow()
    override val progress: StateFlow<PlaybackProgress> = mutableProgress.asStateFlow()

    override fun load(request: PlaybackRequest) {
        check(!released) { "Playback engine has already been released" }
        mutableState.value = mutableState.value.copy(
            phase = PlaybackPhase.Preparing,
            isBuffering = true,
            errorMessage = null,
            videoWidth = 0,
            videoHeight = 0,
            hasRenderedFirstFrame = false,
        )
        mutableProgress.value = PlaybackProgress(positionMs = request.startPositionMs.coerceAtLeast(0L))
        player.repeatMode = if (request.looping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        player.setMediaSource(createMediaSource(request))
        player.prepare()
        if (request.startPositionMs > 0L) {
            player.seekTo(request.startPositionMs)
        }
        player.playWhenReady = request.playWhenReady
        startProgressUpdates()
        publishState()
        publishProgress()
    }

    override fun play() {
        if (released) return
        player.play()
        startProgressUpdates()
        publishState()
    }

    override fun pause() {
        if (released) return
        player.pause()
        publishState()
        publishProgress()
    }

    override fun setLooping(looping: Boolean) {
        if (released) return
        player.repeatMode = if (looping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    override fun seekTo(positionMs: Long) {
        if (released) return
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
        val target = positionMs.coerceIn(0L, duration ?: Long.MAX_VALUE)
        player.seekTo(target)
        mutableProgress.value = mutableProgress.value.copy(positionMs = target)
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (released) return
        val safeSpeed = speed.coerceIn(0.25f, 5f)
        player.playbackParameters = PlaybackParameters(safeSpeed)
        publishState()
    }

    override fun setVolume(volume: Float) {
        if (released) return
        player.volume = volume.coerceIn(0f, 1f)
    }

    override fun attachSurface(surface: Surface) {
        if (released) return
        player.setVideoSurface(surface)
    }

    override fun detachSurface(surface: Surface) {
        if (released) return
        player.clearVideoSurface(surface)
    }

    override fun release() {
        if (released) return
        released = true
        progressJob?.cancel()
        player.removeListener(this)
        player.clearVideoSurface()
        player.release()
        scope.cancel()
        mutableState.value = PlaybackEngineState()
        mutableProgress.value = PlaybackProgress()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        publishState()
        publishProgress()
        if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
            progressJob?.cancel()
            progressJob = null
        } else {
            startProgressUpdates()
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        publishState()
        publishProgress()
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
        publishState()
    }

    override fun onVideoSizeChanged(videoSize: VideoSize) {
        publishState(videoSize)
    }

    override fun onRenderedFirstFrame() {
        mutableState.value = mutableState.value.copy(hasRenderedFirstFrame = true)
    }

    override fun onPlayerError(error: PlaybackException) {
        progressJob?.cancel()
        progressJob = null
        LogUtil.e(TAG, "Playback failed", error)
        mutableState.value = mutableState.value.copy(
            phase = PlaybackPhase.Error,
            isPlaying = false,
            isBuffering = false,
            errorMessage = error.localizedMessage,
        )
    }

    private fun startProgressUpdates() {
        if (released || progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                publishProgress()
                delay(PROGRESS_UPDATE_INTERVAL_MS.milliseconds)
            }
        }
    }

    private fun publishState(videoSize: VideoSize = player.videoSize) {
        if (released) return
        val buffering = player.playbackState == Player.STATE_BUFFERING
        mutableState.value = mutableState.value.copy(
            phase = when (player.playbackState) {
                Player.STATE_BUFFERING ->
                    if (mutableState.value.hasRenderedFirstFrame) PlaybackPhase.Ready else PlaybackPhase.Preparing
                Player.STATE_READY -> PlaybackPhase.Ready
                Player.STATE_ENDED -> PlaybackPhase.Ended
                else -> PlaybackPhase.Idle
            },
            isPlaying = player.isPlaying,
            isBuffering = buffering,
            playbackSpeed = player.playbackParameters.speed,
            videoWidth = (videoSize.width * videoSize.pixelWidthHeightRatio).toInt(),
            videoHeight = videoSize.height,
            errorMessage = null,
        )
    }

    private fun publishProgress() {
        if (released) return
        val duration = player.duration.takeUnless { it == C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L
        mutableProgress.value = PlaybackProgress(
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = duration,
            bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L),
        )
    }

    private fun createMediaSource(request: PlaybackRequest): MediaSource {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setDefaultRequestProperties(request.headers)
        val dataSourceFactory = DefaultDataSource.Factory(appContext, httpFactory)
        val item = MediaItem.fromUri(request.uri.toUri())
        return if (request.uri.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
            HlsMediaSource.Factory(dataSourceFactory).createMediaSource(item)
        } else {
            ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(item)
        }
    }

    private companion object {
        const val TAG = "ExoPlaybackEngine"
        const val PROGRESS_UPDATE_INTERVAL_MS = 200L
        const val MIB = 1024 * 1024

        /** 起播只需要 1 秒缓冲，卡顿后重新起播需要 2 秒。 */
        const val BUFFER_FOR_PLAYBACK_MS = 1_000
        const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 2_000

        /**
         * 按普通 Java 堆大小（memoryClass）分档限制 ExoPlayer 缓冲，避免低内存设备叠加图片缓存后 OOM。
         */
        @OptIn(UnstableApi::class)
        fun createLoadControl(context: Context): LoadControl {
            val memoryClassMb = context.getSystemService(ActivityManager::class.java)
                ?.memoryClass
                ?.takeIf { it > 0 }
                ?: 256

            // targetBufferBytes 是视频、音频、字幕等所有轨道的合计上限。
            val (targetBufferBytes, minBufferMs, maxBufferMs) = when {
                memoryClassMb <= 256 -> Triple(48 * MIB, 10_000, 20_000)
                memoryClassMb <= 384 -> Triple(64 * MIB, 15_000, 30_000)
                else -> Triple(96 * MIB, 20_000, 40_000)
            }
            LogUtil.i(
                TAG,
                "memoryClass=${memoryClassMb}MB, " +
                    "targetBuffer=${targetBufferBytes / MIB}MB, " +
                    "bufferRange=${minBufferMs / 1_000}s-${maxBufferMs / 1_000}s",
            )

            return DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    minBufferMs,
                    maxBufferMs,
                    BUFFER_FOR_PLAYBACK_MS,
                    BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
                )
                .setTargetBufferBytes(targetBufferBytes)
                // 优先按内存上限停止加载，避免低内存设备被缓冲撑爆。
                .setPrioritizeTimeOverSizeThresholds(false)
                .build()
        }
    }
}
