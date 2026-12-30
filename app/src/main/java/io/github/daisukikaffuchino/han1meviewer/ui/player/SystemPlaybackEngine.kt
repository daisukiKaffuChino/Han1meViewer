package io.github.daisukikaffuchino.han1meviewer.ui.player

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.view.Surface
import androidx.core.net.toUri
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

class SystemPlaybackEngine(
    private val context: Context,
) : PlaybackEngine,
    MediaPlayer.OnPreparedListener,
    MediaPlayer.OnCompletionListener,
    MediaPlayer.OnBufferingUpdateListener,
    MediaPlayer.OnVideoSizeChangedListener,
    MediaPlayer.OnErrorListener {
    private val mutableState = MutableStateFlow(PlaybackEngineState())
    private val mutableProgress = MutableStateFlow(PlaybackProgress())
    private var mediaPlayer: MediaPlayer? = null
    private var currentSurface: Surface? = null
    private var pendingRequest: PlaybackRequest? = null
    private var sourceIsLocal = false
    private var released = false
    private var requestedSpeed = PlayerDefaults.DEFAULT_SPEED
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null

    override val state: StateFlow<PlaybackEngineState> = mutableState.asStateFlow()
    override val progress: StateFlow<PlaybackProgress> = mutableProgress.asStateFlow()

    override fun load(request: PlaybackRequest) {
        check(!released) { "Playback engine has already been released" }
        pendingRequest = request
        sourceIsLocal = request.uri.isLocalMediaSource()
        progressJob?.cancel()
        progressJob = null
        mediaPlayer?.apply {
            setSurface(null)
            reset()
            release()
        }
        mediaPlayer = null
        if (request.uri.isBlank()) {
            mutableState.value = PlaybackEngineState(
                phase = PlaybackPhase.Error,
                playbackSpeed = requestedSpeed,
                errorMessage = "Empty media URI",
                errorReason = PlayerErrorReason.SOURCE_UNAVAILABLE,
            )
            return
        }
        val player = MediaPlayer()
        try {
            player.apply {
                setOnPreparedListener(this@SystemPlaybackEngine)
                setOnCompletionListener(this@SystemPlaybackEngine)
                setOnBufferingUpdateListener(this@SystemPlaybackEngine)
                setOnVideoSizeChangedListener(this@SystemPlaybackEngine)
                setOnErrorListener(this@SystemPlaybackEngine)
                currentSurface?.let(::setSurface)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(context, request.uri.toUri(), request.headers)
                isLooping = request.looping
                prepareAsync()
            }
            mediaPlayer = player
        } catch (e: Exception) {
            player.release()
            val reason = classifyPlayerError(e, sourceIsLocal)
            LogUtil.e(TAG, "Failed to prepare MediaPlayer ($reason)", e)
            mutableState.value = PlaybackEngineState(
                phase = PlaybackPhase.Error,
                playbackSpeed = requestedSpeed,
                errorMessage = e.localizedMessage,
                errorReason = reason,
            )
            return
        }
        mutableState.value = PlaybackEngineState(
            phase = PlaybackPhase.Preparing,
            isBuffering = true,
            playbackSpeed = requestedSpeed,
        )
        mutableProgress.value = PlaybackProgress(positionMs = request.startPositionMs.coerceAtLeast(0L))
    }

    override fun play() {
        if (released) return
        mediaPlayer?.start()
        publishPlaybackState()
        publishProgress()
    }

    override fun pause() {
        if (released) return
        mediaPlayer?.pause()
        publishPlaybackState()
        publishProgress()
    }

    override fun setLooping(looping: Boolean) {
        if (released) return
        mediaPlayer?.isLooping = looping
    }

    override fun seekTo(positionMs: Long) {
        if (released) return
        val target = positionMs.coerceIn(0L, Int.MAX_VALUE.toLong())
        mediaPlayer?.seekTo(target.toInt())
        mutableProgress.value = mutableProgress.value.copy(positionMs = target)
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (released) return
        requestedSpeed = speed.coerceIn(0.25f, 5f)
        if (mutableState.value.phase == PlaybackPhase.Ready) {
            val wasPlaying = mediaPlayer?.isPlaying == true
            mediaPlayer?.playbackParams = PlaybackParams().setSpeed(requestedSpeed)
            if (!wasPlaying) {
                mediaPlayer?.pause()
            }
        }
        mutableState.value = mutableState.value.copy(playbackSpeed = requestedSpeed)
    }

    override fun setVolume(volume: Float) {
        if (released) return
        val safe = volume.coerceIn(0f, 1f)
        mediaPlayer?.setVolume(safe, safe)
    }

    override fun attachSurface(surface: Surface) {
        if (released) return
        currentSurface = surface
        mediaPlayer?.setSurface(surface)
    }

    override fun detachSurface(surface: Surface) {
        if (released) return
        if (currentSurface == surface) {
            currentSurface = null
            mediaPlayer?.setSurface(null)
        }
    }

    override fun release() {
        if (released) return
        released = true
        mediaPlayer?.setSurface(null)
        mediaPlayer?.release()
        mediaPlayer = null
        currentSurface = null
        pendingRequest = null
        progressJob?.cancel()
        scope.cancel()
        mutableState.value = PlaybackEngineState()
        mutableProgress.value = PlaybackProgress()
    }

    override fun onPrepared(player: MediaPlayer) {
        if (released) return
        val request = pendingRequest ?: return
        val duration = player.duration.toLong().coerceAtLeast(0L)
        if (request.startPositionMs > 0L) {
            val maxPos = if (duration > 0L) duration else Long.MAX_VALUE
            player.seekTo(
                request.startPositionMs
                    .coerceIn(0L, maxPos)
                    .coerceAtMost(Int.MAX_VALUE.toLong())
                    .toInt()
            )
        }
        player.playbackParams = PlaybackParams().setSpeed(requestedSpeed)
        if (request.playWhenReady) {
            player.start()
        } else if (player.isPlaying) {
            player.pause()
        }
        mutableState.value = mutableState.value.copy(
            phase = PlaybackPhase.Ready,
            isPlaying = request.playWhenReady,
            isBuffering = false,
            playbackSpeed = requestedSpeed,
            hasRenderedFirstFrame = false,
        )
        mutableProgress.value = mutableProgress.value.copy(
            positionMs = player.currentPosition.toLong().coerceAtLeast(0L),
            durationMs = duration,
        )
        startProgressUpdates()
    }

    override fun onCompletion(player: MediaPlayer) {
        if (released) return
        if (player.isLooping) {
            mutableState.value = mutableState.value.copy(
                phase = PlaybackPhase.Ready,
                isPlaying = true,
                isBuffering = false,
            )
            mutableProgress.value = mutableProgress.value.copy(positionMs = 0L)
            return
        }
        progressJob?.cancel()
        progressJob = null
        val duration = player.duration.toLong().coerceAtLeast(0L)
        mutableState.value = mutableState.value.copy(
            phase = PlaybackPhase.Ended,
            isPlaying = false,
            isBuffering = false,
        )
        mutableProgress.value = mutableProgress.value.copy(
            positionMs = duration,
            durationMs = duration,
        )
    }

    override fun onBufferingUpdate(player: MediaPlayer, percent: Int) {
        if (released) return
        val duration = player.duration.takeIf { it > 0 } ?: return
        val buffered = duration.toLong() * percent.coerceIn(0, 100) / 100L
        mutableProgress.value = mutableProgress.value.copy(
            durationMs = duration.toLong(),
            bufferedPositionMs = buffered,
        )
        if (mutableState.value.phase == PlaybackPhase.Preparing) {
            mutableState.value = mutableState.value.copy(isBuffering = percent < 100)
        }
    }

    override fun onVideoSizeChanged(player: MediaPlayer, width: Int, height: Int) {
        if (released) return
        mutableState.value = mutableState.value.copy(
            videoWidth = width,
            videoHeight = height,
            hasRenderedFirstFrame = width > 0 && height > 0,
        )
    }

    override fun onError(player: MediaPlayer, what: Int, extra: Int): Boolean {
        if (released) return true
        progressJob?.cancel()
        progressJob = null
        val reason = classifyMediaPlayerError(what, extra, sourceIsLocal)
        LogUtil.e(TAG, "Playback failed ($reason): what=$what extra=$extra")
        mutableState.value = mutableState.value.copy(
            phase = PlaybackPhase.Error,
            isPlaying = false,
            isBuffering = false,
            errorMessage = "MediaPlayer error $what/$extra",
            errorReason = reason,
        )
        return true
    }

    private fun publishPlaybackState() {
        val player = mediaPlayer ?: return
        if (released) return
        mutableState.value = mutableState.value.copy(isPlaying = player.isPlaying)
    }

    private fun publishProgress() {
        val player = mediaPlayer ?: return
        if (released) return
        mutableProgress.value = mutableProgress.value.copy(
            positionMs = player.currentPosition.toLong().coerceAtLeast(0L),
            durationMs = player.duration.toLong().coerceAtLeast(0L),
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

    private companion object {
        const val TAG = "SystemPlaybackEngine"
        const val PROGRESS_UPDATE_INTERVAL_MS = 200L
    }
}
