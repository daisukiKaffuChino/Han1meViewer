package io.github.daisukikaffuchino.han1meviewer.ui.player

import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ComposePlaybackControllerTest {

    @Test
    fun `play requests audio focus and blocks playback when denied`() {
        val engine = FakePlaybackEngine()
        val focus = FakeAudioFocusController(grantFocus = false)
        val controller = newController(engine, focus)

        controller.play()

        assertEquals(1, focus.requestCount)
        assertEquals(0, engine.playCount)
        controller.release()
    }

    @Test
    fun `transient focus loss pauses and auto resumes on gain`() {
        val engine = FakePlaybackEngine()
        val focus = FakeAudioFocusController()
        val controller = newController(engine, focus)

        controller.play()
        assertTrue(engine.state.value.isPlaying)
        assertEquals(1, focus.requestCount)
        assertEquals(0, focus.abandonCount)

        focus.emit(AudioFocusChange.LossTransient)
        assertFalse(engine.state.value.isPlaying)
        assertEquals(0, focus.abandonCount)

        focus.emit(AudioFocusChange.Gain)
        assertTrue(engine.state.value.isPlaying)
        assertEquals(2, engine.playCount)
        controller.release()
    }

    @Test
    fun `permanent focus loss pauses and abandons focus without auto resume`() {
        val engine = FakePlaybackEngine()
        val focus = FakeAudioFocusController()
        val controller = newController(engine, focus)

        controller.play()
        focus.emit(AudioFocusChange.Loss)

        assertFalse(engine.state.value.isPlaying)
        assertEquals(1, focus.abandonCount)

        focus.emit(AudioFocusChange.Gain)
        assertFalse(engine.state.value.isPlaying)
        assertEquals(1, engine.playCount)
        controller.release()
    }

    @Test
    fun `duck lowers volume and restores updated user volume on gain`() {
        val engine = FakePlaybackEngine()
        val focus = FakeAudioFocusController()
        val controller = newController(engine, focus)

        controller.setVolume(0.8f)
        controller.play()
        assertEquals(0.8f, engine.lastVolume)

        focus.emit(AudioFocusChange.LossTransientCanDuck)
        assertEquals(0.16f, engine.lastVolume, absoluteTolerance = 0.001f)

        controller.setVolume(0.5f)
        assertEquals(0.10f, engine.lastVolume, absoluteTolerance = 0.001f)

        focus.emit(AudioFocusChange.Gain)
        assertEquals(0.5f, engine.lastVolume, absoluteTolerance = 0.001f)
        controller.release()
    }

    @Test
    fun `explicit pause clears pending focus resume and abandons focus`() {
        val engine = FakePlaybackEngine()
        val focus = FakeAudioFocusController()
        val controller = newController(engine, focus)

        controller.play()
        focus.emit(AudioFocusChange.LossTransient)
        controller.pause()
        assertEquals(1, focus.abandonCount)

        focus.emit(AudioFocusChange.Gain)
        assertFalse(engine.state.value.isPlaying)
        controller.release()
    }

    @Test
    fun `casting abandons local focus and skips focus request on play`() {
        val engine = FakePlaybackEngine()
        val focus = FakeAudioFocusController()
        val controller = newController(engine, focus)

        controller.play()
        assertEquals(1, focus.requestCount)

        engine.emitState(engine.state.value.copy(isCasting = true, isPlaying = true))
        assertEquals(1, focus.abandonCount)

        controller.play()
        assertEquals(1, focus.requestCount)
        controller.release()
    }

    @Test
    fun `progress updates stay isolated from low frequency state`() {
        val engine = FakePlaybackEngine()
        val controller = newController(engine, FakeAudioFocusController())
        val stateBefore = controller.state.value

        engine.emitProgress(PlaybackProgress(positionMs = 12_345L, durationMs = 60_000L, bufferedPositionMs = 20_000L))

        assertEquals(stateBefore, controller.state.value)
        assertEquals(12_345L, controller.currentPositionMs)
        assertEquals(60_000L, controller.currentDurationMs)
        controller.release()
    }

    @Test
    fun `super resolution forwards to playback engine`() {
        val engine = FakePlaybackEngine()
        val controller = newController(engine, FakeAudioFocusController())

        controller.setSuperResolution(2)

        assertEquals(2, engine.lastSuperResolutionIndex)
        controller.release()
    }

    private fun newController(
        engine: FakePlaybackEngine,
        focus: FakeAudioFocusController,
    ) = ComposePlaybackController(
        playbackEngine = engine,
        audioFocusController = focus,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    )

    private class FakeAudioFocusController(
        var grantFocus: Boolean = true,
    ) : PlaybackAudioFocusController {
        var requestCount = 0
        var abandonCount = 0
        private var callback: ((AudioFocusChange) -> Unit)? = null

        override fun requestFocus(onFocusChange: (AudioFocusChange) -> Unit): Boolean {
            requestCount++
            if (!grantFocus) return false
            callback = onFocusChange
            return true
        }

        override fun abandonFocus() {
            abandonCount++
            callback = null
        }

        fun emit(change: AudioFocusChange) {
            callback?.invoke(change)
        }
    }

    private class FakePlaybackEngine : PlaybackEngine {
        private val mutableState = MutableStateFlow(PlaybackEngineState(phase = PlaybackPhase.Ready))
        private val mutableProgress = MutableStateFlow(PlaybackProgress())

        override val state: StateFlow<PlaybackEngineState> = mutableState.asStateFlow()
        override val progress: StateFlow<PlaybackProgress> = mutableProgress.asStateFlow()

        var playCount = 0
        var pauseCount = 0
        var lastVolume = 1f
        var lastSuperResolutionIndex = 0

        fun emitState(state: PlaybackEngineState) {
            mutableState.value = state
        }

        fun emitProgress(progress: PlaybackProgress) {
            mutableProgress.value = progress
        }

        override fun load(request: PlaybackRequest) {
            mutableState.value = mutableState.value.copy(
                phase = PlaybackPhase.Ready,
                isPlaying = request.playWhenReady,
            )
            mutableProgress.value = PlaybackProgress(positionMs = request.startPositionMs)
        }

        override fun play() {
            playCount++
            mutableState.value = mutableState.value.copy(isPlaying = true)
        }

        override fun pause() {
            pauseCount++
            mutableState.value = mutableState.value.copy(isPlaying = false)
        }

        override fun setLooping(looping: Boolean) = Unit
        override fun seekTo(positionMs: Long) {
            mutableProgress.value = mutableProgress.value.copy(positionMs = positionMs)
        }

        override fun setPlaybackSpeed(speed: Float) {
            mutableState.value = mutableState.value.copy(playbackSpeed = speed)
        }

        override fun setVolume(volume: Float) {
            lastVolume = volume
        }

        override fun attachSurface(surface: Surface) = Unit
        override fun detachSurface(surface: Surface) = Unit
        override fun setSuperResolution(index: Int) {
            lastSuperResolutionIndex = index
        }

        override fun release() = Unit
    }
}
