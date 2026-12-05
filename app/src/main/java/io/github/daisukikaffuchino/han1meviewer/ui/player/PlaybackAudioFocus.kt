package io.github.daisukikaffuchino.han1meviewer.ui.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

enum class AudioFocusChange {
    Loss,
    LossTransient,
    LossTransientCanDuck,
    Gain,
}

/**
 * 音频焦点控制抽象，便于控制器在纯 JVM 单测中验证焦点丢失与恢复状态机。
 */
interface PlaybackAudioFocusController {
    fun requestFocus(onFocusChange: (AudioFocusChange) -> Unit): Boolean
    fun abandonFocus()
}

object NoOpAudioFocusController : PlaybackAudioFocusController {
    override fun requestFocus(onFocusChange: (AudioFocusChange) -> Unit): Boolean = true
    override fun abandonFocus() = Unit
}

class SystemAudioFocusController(
    context: Context,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
) : PlaybackAudioFocusController {
    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var activeRequest: AudioFocusRequest? = null

    override fun requestFocus(onFocusChange: (AudioFocusChange) -> Unit): Boolean {
        val manager = audioManager ?: return true
        if (activeRequest != null) return true

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
            .build()

        val listener = AudioManager.OnAudioFocusChangeListener { focusChange ->
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS -> onFocusChange(AudioFocusChange.Loss)
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> onFocusChange(AudioFocusChange.LossTransient)
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                    onFocusChange(AudioFocusChange.LossTransientCanDuck)
                AudioManager.AUDIOFOCUS_GAIN -> onFocusChange(AudioFocusChange.Gain)
            }
        }

        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(listener, mainHandler)
            .build()

        val result = manager.requestAudioFocus(request)
        if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            activeRequest = request
            return true
        }
        return false
    }

    override fun abandonFocus() {
        val request = activeRequest ?: return
        activeRequest = null
        audioManager?.abandonAudioFocusRequest(request)
    }
}
