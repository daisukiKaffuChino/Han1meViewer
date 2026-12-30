package io.github.daisukikaffuchino.han1meviewer.ui.player

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class ExoPlaybackEngine(
    context: Context,
) : PlaybackEngine, Player.Listener {
    private val appContext = context.applicationContext
    private val playerThread = HandlerThread(PLAYER_THREAD_NAME).apply { start() }
    private val playerHandler = Handler(playerThread.looper)
    private val mutableState = MutableStateFlow(PlaybackEngineState())
    private val mutableProgress = MutableStateFlow(PlaybackProgress())

    @Volatile
    private var exoPlayer: ExoPlayer? = null

    @Volatile
    private var pendingSurface: Surface? = null

    @Volatile
    private var released = false

    @Volatile
    private var sourceIsLocal = false

    private var progressRunning = false
    private val progressRunnable = object : Runnable {
        override fun run() {
            if (released || !progressRunning) return
            exoPlayer?.let(::publishProgress)
            playerHandler.postDelayed(this, PROGRESS_UPDATE_INTERVAL_MS)
        }
    }

    init {
        playerHandler.post {
            if (released) {
                playerThread.quitSafely()
                return@post
            }
            val instance = ExoPlayer.Builder(appContext)
                .setLooper(playerThread.looper)
                .setLoadControl(createLoadControl(appContext))
                .build()
                .apply {
                    addListener(this@ExoPlaybackEngine)
                }
            if (released) {
                instance.removeListener(this)
                instance.release()
                playerThread.quitSafely()
                return@post
            }
            exoPlayer = instance
            pendingSurface?.let(instance::setVideoSurface)
        }
    }

    override val state: StateFlow<PlaybackEngineState> = mutableState.asStateFlow()
    override val progress: StateFlow<PlaybackProgress> = mutableProgress.asStateFlow()

    override fun load(request: PlaybackRequest) {
        check(!released) { "Playback engine has already been released" }
        sourceIsLocal = request.uri.isLocalMediaSource()
        mutableState.value = mutableState.value.copy(
            phase = PlaybackPhase.Preparing,
            isBuffering = true,
            errorMessage = null,
            errorReason = null,
            videoWidth = 0,
            videoHeight = 0,
            hasRenderedFirstFrame = false,
        )
        mutableProgress.value = PlaybackProgress(positionMs = request.startPositionMs.coerceAtLeast(0L))
        postOnPlayerThread { player ->
            player.repeatMode = if (request.looping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            player.setMediaSource(createMediaSource(request))
            player.prepare()
            if (request.startPositionMs > 0L) {
                player.seekTo(request.startPositionMs)
            }
            player.playWhenReady = request.playWhenReady
            startProgressUpdates()
            publishState(player)
            publishProgress(player)
        }
    }

    override fun play() {
        if (released) return
        postOnPlayerThread { player ->
            player.play()
            startProgressUpdates()
            publishState(player)
        }
    }

    override fun pause() {
        if (released) return
        postOnPlayerThread { player ->
            player.pause()
            publishState(player)
            publishProgress(player)
        }
    }

    override fun setLooping(looping: Boolean) {
        if (released) return
        postOnPlayerThread { player ->
            player.repeatMode = if (looping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        }
    }

    override fun seekTo(positionMs: Long) {
        if (released) return
        val safeTarget = positionMs.coerceAtLeast(0L)
        mutableProgress.value = mutableProgress.value.copy(positionMs = safeTarget)
        postOnPlayerThread { player ->
            val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
            val clamped = safeTarget.coerceIn(0L, duration ?: Long.MAX_VALUE)
            player.seekTo(clamped)
            publishProgress(player)
        }
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (released) return
        val safeSpeed = speed.coerceIn(0.25f, 5f)
        postOnPlayerThread { player ->
            player.playbackParameters = PlaybackParameters(safeSpeed)
            publishState(player)
        }
    }

    override fun setVolume(volume: Float) {
        if (released) return
        val safeVolume = volume.coerceIn(0f, 1f)
        postOnPlayerThread { player ->
            player.volume = safeVolume
        }
    }

    override fun attachSurface(surface: Surface) {
        if (released) return
        pendingSurface = surface
        postOnPlayerThread { player ->
            if (pendingSurface === surface) {
                player.setVideoSurface(surface)
            }
        }
    }

    override fun detachSurface(surface: Surface) {
        if (released) return
        if (pendingSurface === surface) {
            pendingSurface = null
        }
        if (Looper.myLooper() == playerThread.looper) {
            exoPlayer?.clearVideoSurface(surface)
            return
        }
        // SurfaceHolder.surfaceDestroyed 返回前同步解绑，防止 MediaCodec 向已销毁表面渲染
        val latch = CountDownLatch(1)
        val posted = playerHandler.post {
            try {
                if (!released) {
                    exoPlayer?.clearVideoSurface(surface)
                }
            } finally {
                latch.countDown()
            }
        }
        if (posted) {
            try {
                latch.await(SURFACE_DETACH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    override fun release() {
        if (released) return
        released = true
        pendingSurface = null
        mutableState.value = PlaybackEngineState()
        mutableProgress.value = PlaybackProgress()
        // 将 ExoPlayer.release() 放到专属后台 Looper 线程执行，避免退出视频页时阻塞主线程掉帧
        playerHandler.post {
            stopProgressUpdates()
            val instance = exoPlayer
            exoPlayer = null
            if (instance != null) {
                try {
                    instance.removeListener(this)
                    instance.clearVideoSurface()
                    instance.release()
                } catch (e: Exception) {
                    LogUtil.w(TAG, "Error releasing ExoPlayer: ${e.localizedMessage}")
                }
            }
            // Media3 release 可能会向当前 looper 投递收尾消息，延迟退出避免发送至已死线程
            playerHandler.postDelayed({
                playerHandler.removeCallbacksAndMessages(null)
                playerThread.quitSafely()
            }, RELEASE_LOOPER_QUIT_DELAY_MS)
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        val player = exoPlayer ?: return
        publishState(player)
        publishProgress(player)
        if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
            stopProgressUpdates()
        } else {
            startProgressUpdates()
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        val player = exoPlayer ?: return
        publishState(player)
        publishProgress(player)
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
        val player = exoPlayer ?: return
        publishState(player)
    }

    override fun onVideoSizeChanged(videoSize: VideoSize) {
        val player = exoPlayer ?: return
        publishState(player, videoSize)
    }

    override fun onRenderedFirstFrame() {
        if (released) return
        mutableState.value = mutableState.value.copy(hasRenderedFirstFrame = true)
    }

    override fun onPlayerError(error: PlaybackException) {
        stopProgressUpdates()
        val reason = classifyPlayerError(error, sourceIsLocal)
        LogUtil.e(TAG, "Playback failed ($reason)", error)
        if (released) return
        mutableState.value = mutableState.value.copy(
            phase = PlaybackPhase.Error,
            isPlaying = false,
            isBuffering = false,
            errorMessage = error.localizedMessage,
            errorReason = reason,
        )
    }

    private inline fun postOnPlayerThread(crossinline action: (ExoPlayer) -> Unit) {
        playerHandler.post {
            if (released) return@post
            val player = exoPlayer ?: return@post
            action(player)
        }
    }

    private fun startProgressUpdates() {
        if (released || progressRunning) return
        progressRunning = true
        playerHandler.removeCallbacks(progressRunnable)
        playerHandler.postDelayed(progressRunnable, PROGRESS_UPDATE_INTERVAL_MS)
    }

    private fun stopProgressUpdates() {
        progressRunning = false
        playerHandler.removeCallbacks(progressRunnable)
    }

    private fun publishState(player: ExoPlayer, videoSize: VideoSize = player.videoSize) {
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
            errorReason = null,
        )
    }

    private fun publishProgress(player: ExoPlayer) {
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
            .setAllowCrossProtocolRedirects(true)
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
        const val PLAYER_THREAD_NAME = "ExoPlaybackEngine"
        const val PROGRESS_UPDATE_INTERVAL_MS = 200L
        const val SURFACE_DETACH_TIMEOUT_MS = 200L
        const val RELEASE_LOOPER_QUIT_DELAY_MS = 500L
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
