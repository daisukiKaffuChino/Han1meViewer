package io.github.daisukikaffuchino.han1meviewer.logic.network.ech

import io.github.daisukikaffuchino.utils.LogUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class EchLogLevel {
    Debug,
    Info,
    Warning,
    Error,
}

data class EchLogEntry(
    val timestampMillis: Long = System.currentTimeMillis(),
    val level: EchLogLevel,
    val tag: String,
    val message: String,
)

object EchLog {

    private const val MAX_ENTRIES = 500

    private val mutableEntries = MutableStateFlow<List<EchLogEntry>>(emptyList())
    val entries = mutableEntries.asStateFlow()

    fun d(tag: String, message: String) {
        append(EchLogLevel.Debug, tag, message)
        try {
            LogUtil.d(tag, message)
        } catch (_: Throwable) {
        }
    }

    fun i(tag: String, message: String) {
        append(EchLogLevel.Info, tag, message)
        try {
            LogUtil.i(tag, message)
        } catch (_: Throwable) {
        }
    }

    fun w(tag: String, message: String) {
        append(EchLogLevel.Warning, tag, message)
        try {
            LogUtil.w(tag, message)
        } catch (_: Throwable) {
        }
    }

    fun e(tag: String, message: String) {
        append(EchLogLevel.Error, tag, message)
        try {
            LogUtil.e(tag, message, null)
        } catch (_: Throwable) {
        }
    }

    fun clear() {
        mutableEntries.value = emptyList()
    }

    private fun append(level: EchLogLevel, tag: String, message: String) {
        val entry = EchLogEntry(
            level = level,
            tag = tag,
            message = message.replace('\n', ' ').take(2000),
        )
        mutableEntries.update { current ->
            (current + entry).takeLast(MAX_ENTRIES)
        }
    }
}
