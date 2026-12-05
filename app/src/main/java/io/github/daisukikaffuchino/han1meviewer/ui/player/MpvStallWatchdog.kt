package io.github.daisukikaffuchino.han1meviewer.ui.player

import kotlin.math.abs

enum class MpvStallAction {
    None,
    Buffering,
    Recovered,
    StalledError,
}

/**
 * MPV 播放卡顿看门狗状态机（纯 Kotlin，可离线单测）。
 *
 * 在 `cache-pause=no` 配置下，缓存耗尽或断流时 mpv 不会置位 `paused-for-cache`，
 * 仅靠周期性评估位置前进与解复用缓存余量判定缓冲/恢复/流死亡。
 */
internal class MpvStallWatchdog(
    private val stallThresholdMs: Long = DEFAULT_STALL_THRESHOLD_MS,
    private val cacheEmptyThresholdSec: Double = DEFAULT_CACHE_EMPTY_SEC,
    private val errorWindowMs: Long = DEFAULT_ERROR_WINDOW_MS,
    private val minAdvanceSec: Double = DEFAULT_MIN_ADVANCE_SEC,
) {
    private var lastProgressAtMs: Long = 0L
    private var lastSeenPositionSec: Double = 0.0
    private var checkpointAtMs: Long = 0L
    private var checkpointPositionSec: Double = 0.0
    private var stalled: Boolean = false

    fun reset(nowMs: Long, positionSec: Double) {
        lastProgressAtMs = nowMs
        lastSeenPositionSec = positionSec
        checkpointAtMs = nowMs
        checkpointPositionSec = positionSec
        stalled = false
    }

    fun onPositionEvent(nowMs: Long, positionSec: Double) {
        if (abs(positionSec - lastSeenPositionSec) >= POSITION_EPSILON_SEC) {
            lastProgressAtMs = nowMs
            lastSeenPositionSec = positionSec
        }
        // 用户往回跳或正常推进达到阈值时同步更新窗口基线
        if (positionSec < checkpointPositionSec ||
            positionSec - checkpointPositionSec >= minAdvanceSec
        ) {
            checkpointAtMs = nowMs
            checkpointPositionSec = positionSec
        }
    }

    fun evaluate(
        nowMs: Long,
        positionSec: Double,
        cacheDurationSec: Double,
        isPaused: Boolean,
    ): MpvStallAction {
        if (isPaused) {
            lastProgressAtMs = nowMs
            lastSeenPositionSec = positionSec
            checkpointAtMs = nowMs
            checkpointPositionSec = positionSec
            if (stalled) {
                stalled = false
                return MpvStallAction.Recovered
            }
            return MpvStallAction.None
        }

        val cacheEmpty = cacheDurationSec < cacheEmptyThresholdSec
        val windowElapsed = nowMs - checkpointAtMs >= errorWindowMs
        val netAdvanced = positionSec - checkpointPositionSec

        // 兜底判死：整个窗口内净前进不足且缓存近空（防止重连微动骗过单次前进检测）
        if (cacheEmpty && windowElapsed && netAdvanced < minAdvanceSec) {
            stalled = false
            return MpvStallAction.StalledError
        }

        val stalledNow = (nowMs - lastProgressAtMs) > stallThresholdMs && cacheEmpty
        if (stalledNow) {
            if (!stalled) {
                stalled = true
                return MpvStallAction.Buffering
            }
            return MpvStallAction.None
        }

        if (stalled) {
            stalled = false
            checkpointAtMs = nowMs
            checkpointPositionSec = positionSec
            return MpvStallAction.Recovered
        }

        return MpvStallAction.None
    }

    companion object {
        const val DEFAULT_STALL_THRESHOLD_MS = 3_000L
        const val DEFAULT_CACHE_EMPTY_SEC = 1.0
        const val DEFAULT_ERROR_WINDOW_MS = 20_000L
        const val DEFAULT_MIN_ADVANCE_SEC = 0.5
        private const val POSITION_EPSILON_SEC = 0.01
    }
}
