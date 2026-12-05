package io.github.daisukikaffuchino.han1meviewer.ui.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlaybackQuality(
    val label: String,
    val uri: String,
    val headers: Map<String, String> = emptyMap(),
    val mimeType: String? = null,
)

data class ComposePlaybackState(
    val title: String = "",
    val artworkUri: String? = null,
    val qualities: List<PlaybackQuality> = emptyList(),
    val selectedQualityIndex: Int = -1,
    val isLooping: Boolean = false,
    val engine: PlaybackEngineState = PlaybackEngineState(),
)

/**
 * UI-facing coordinator. It owns source switching, audio focus lifecycle, and splits
 * low-frequency playback UI state from high-frequency progress snapshots while delegating
 * decoding and rendering to a selected [PlaybackEngine].
 */
class ComposePlaybackController(
    private val playbackEngine: PlaybackEngine,
    private val audioFocusController: PlaybackAudioFocusController = NoOpAudioFocusController,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val mutableState = MutableStateFlow(ComposePlaybackState())
    private var requestedPlaybackSpeed = PlayerDefaults.DEFAULT_SPEED
    private var requestedLooping = false
    private var userVolume = 1f
    private var pausedByAudioFocusLoss = false
    private var duckedByAudioFocus = false
    private var released = false

    private var engineCollectionJob: Job = scope.launch {
        playbackEngine.state.collect { engineState ->
            val previous = mutableState.value.engine
            mutableState.update { it.copy(engine = engineState) }
            syncAudioFocusWithEngineState(previous, engineState)
        }
    }

    val state: StateFlow<ComposePlaybackState> = mutableState.asStateFlow()
    val progress: StateFlow<PlaybackProgress> = playbackEngine.progress

    val currentPositionMs: Long
        get() = progress.value.positionMs

    val currentDurationMs: Long
        get() = progress.value.durationMs

    fun load(
        title: String,
        qualities: List<PlaybackQuality>,
        preferredQuality: String? = null,
        artworkUri: String? = null,
        startPositionMs: Long = 0L,
        playWhenReady: Boolean = true,
        looping: Boolean = false,
    ) {
        if (released) return
        requestedLooping = looping
        pausedByAudioFocusLoss = false
        restoreDuckIfNeeded()
        val selectedIndex = qualities.indexOfFirst { it.label == preferredQuality }
            .takeIf { it >= 0 }
            ?: qualities.lastIndex
        val currentEngine = mutableState.value.engine
        mutableState.value = ComposePlaybackState(
            title = title,
            artworkUri = artworkUri,
            qualities = qualities,
            selectedQualityIndex = selectedIndex,
            isLooping = looping,
            engine = currentEngine,
        )
        if (selectedIndex >= 0) {
            loadQuality(selectedIndex, startPositionMs, playWhenReady, artworkUri)
        }
    }

    fun selectQuality(index: Int) {
        if (released) return
        if (index !in mutableState.value.qualities.indices || index == mutableState.value.selectedQualityIndex) {
            return
        }
        val engineState = mutableState.value.engine
        loadQuality(index, currentPositionMs, engineState.isPlaying)
    }

    fun play() {
        if (released) return
        pausedByAudioFocusLoss = false
        if (!mutableState.value.engine.isCasting) {
            if (!audioFocusController.requestFocus(::handleAudioFocusChange)) {
                return
            }
            restoreDuckIfNeeded()
        }
        playbackEngine.play()
    }

    fun pause() {
        if (released) return
        pausedByAudioFocusLoss = false
        restoreDuckIfNeeded()
        audioFocusController.abandonFocus()
        playbackEngine.pause()
    }

    fun setLooping(looping: Boolean) {
        if (released) return
        requestedLooping = looping
        mutableState.update { it.copy(isLooping = looping) }
        playbackEngine.setLooping(looping)
    }

    fun togglePlayPause() {
        if (mutableState.value.engine.isPlaying) pause() else play()
    }

    fun replay() {
        if (released) return
        val selectedIndex = mutableState.value.selectedQualityIndex
        if (selectedIndex in mutableState.value.qualities.indices) {
            loadQuality(selectedIndex, positionMs = 0L, playWhenReady = true)
        }
    }

    fun seekTo(positionMs: Long) {
        if (released) return
        playbackEngine.seekTo(positionMs)
    }

    fun seekBy(deltaMs: Long) {
        seekTo((currentPositionMs + deltaMs).coerceAtLeast(0L))
    }

    fun setPlaybackSpeed(speed: Float) {
        if (released) return
        requestedPlaybackSpeed = speed.coerceIn(0.25f, 5f)
        playbackEngine.setPlaybackSpeed(requestedPlaybackSpeed)
    }

    fun setVolume(volume: Float) {
        if (released) return
        userVolume = volume.coerceIn(0f, 1f)
        playbackEngine.setVolume(effectiveVolume())
    }

    fun setSuperResolution(index: Int) {
        if (released) return
        playbackEngine.setSuperResolution(index)
    }

    fun release() {
        if (released) return
        released = true
        pausedByAudioFocusLoss = false
        duckedByAudioFocus = false
        audioFocusController.abandonFocus()
        engineCollectionJob.cancel()
        playbackEngine.release()
        scope.coroutineContext.cancel()
    }

    private fun loadQuality(
        index: Int,
        positionMs: Long,
        playWhenReady: Boolean,
        artworkUri: String? = mutableState.value.artworkUri,
    ) {
        val quality = mutableState.value.qualities[index]
        mutableState.update { it.copy(selectedQualityIndex = index) }
        val isCasting = mutableState.value.engine.isCasting
        val effectivePlayWhenReady = if (playWhenReady && !isCasting) {
            audioFocusController.requestFocus(::handleAudioFocusChange)
        } else {
            if (!playWhenReady) {
                audioFocusController.abandonFocus()
            }
            playWhenReady
        }
        playbackEngine.load(
            PlaybackRequest(
                uri = quality.uri,
                headers = quality.headers,
                title = mutableState.value.title,
                artworkUri = artworkUri,
                mimeType = quality.mimeType,
                startPositionMs = positionMs,
                playWhenReady = effectivePlayWhenReady,
                looping = requestedLooping,
            )
        )
        playbackEngine.setPlaybackSpeed(requestedPlaybackSpeed)
    }

    private fun handleAudioFocusChange(change: AudioFocusChange) {
        if (released || mutableState.value.engine.isCasting) return
        val engineState = mutableState.value.engine
        when (change) {
            AudioFocusChange.Loss -> {
                pausedByAudioFocusLoss = false
                restoreDuckIfNeeded()
                audioFocusController.abandonFocus()
                if (engineState.isPlaying || engineState.phase == PlaybackPhase.Preparing) {
                    playbackEngine.pause()
                }
            }

            AudioFocusChange.LossTransient -> {
                if (engineState.isPlaying) {
                    pausedByAudioFocusLoss = true
                    playbackEngine.pause()
                }
            }

            AudioFocusChange.LossTransientCanDuck -> {
                if (engineState.isPlaying) {
                    duckedByAudioFocus = true
                    playbackEngine.setVolume(effectiveVolume())
                }
            }

            AudioFocusChange.Gain -> {
                restoreDuckIfNeeded()
                if (pausedByAudioFocusLoss) {
                    pausedByAudioFocusLoss = false
                    playbackEngine.play()
                }
            }
        }
    }

    private fun syncAudioFocusWithEngineState(
        previous: PlaybackEngineState,
        current: PlaybackEngineState,
    ) {
        if (released) return
        when {
            current.isCasting ||
                current.phase == PlaybackPhase.Ended ||
                current.phase == PlaybackPhase.Error -> {
                pausedByAudioFocusLoss = false
                if (duckedByAudioFocus) {
                    duckedByAudioFocus = false
                    if (!current.isCasting) {
                        playbackEngine.setVolume(userVolume)
                    }
                }
                audioFocusController.abandonFocus()
            }

            // 投屏切回本地并自动续播时补申请音频焦点
            previous.isCasting && !current.isCasting && current.isPlaying -> {
                if (!audioFocusController.requestFocus(::handleAudioFocusChange)) {
                    playbackEngine.pause()
                }
            }
        }
    }

    private fun restoreDuckIfNeeded() {
        if (duckedByAudioFocus) {
            duckedByAudioFocus = false
            playbackEngine.setVolume(userVolume)
        }
    }

    private fun effectiveVolume(): Float =
        if (duckedByAudioFocus) (userVolume * DUCK_VOLUME_FACTOR).coerceIn(0f, 1f) else userVolume

    private companion object {
        const val DUCK_VOLUME_FACTOR = 0.2f
    }
}
