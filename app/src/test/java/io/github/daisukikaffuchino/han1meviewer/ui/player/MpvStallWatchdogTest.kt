package io.github.daisukikaffuchino.han1meviewer.ui.player

import kotlin.test.Test
import kotlin.test.assertEquals

class MpvStallWatchdogTest {

    @Test
    fun `normal progress never triggers stall`() {
        val watchdog = MpvStallWatchdog()
        watchdog.reset(nowMs = 0L, positionSec = 10.0)

        for (sec in 1..10) {
            val now = sec * 1_000L
            val pos = 10.0 + sec
            watchdog.onPositionEvent(now, pos)
            assertEquals(
                MpvStallAction.None,
                watchdog.evaluate(now, pos, cacheDurationSec = 0.2, isPaused = false),
            )
        }
    }

    @Test
    fun `frozen time with sufficient cache does not false positive`() {
        val watchdog = MpvStallWatchdog()
        watchdog.reset(nowMs = 0L, positionSec = 5.0)

        assertEquals(
            MpvStallAction.None,
            watchdog.evaluate(nowMs = 5_000L, positionSec = 5.0, cacheDurationSec = 4.0, isPaused = false),
        )
        assertEquals(
            MpvStallAction.None,
            watchdog.evaluate(nowMs = 25_000L, positionSec = 5.0, cacheDurationSec = 4.0, isPaused = false),
        )
    }

    @Test
    fun `empty cache stall reports buffering then recovers when advancing`() {
        val watchdog = MpvStallWatchdog()
        watchdog.reset(nowMs = 0L, positionSec = 12.0)

        assertEquals(
            MpvStallAction.None,
            watchdog.evaluate(nowMs = 3_000L, positionSec = 12.0, cacheDurationSec = 0.1, isPaused = false),
        )
        assertEquals(
            MpvStallAction.Buffering,
            watchdog.evaluate(nowMs = 3_500L, positionSec = 12.0, cacheDurationSec = 0.1, isPaused = false),
        )
        assertEquals(
            MpvStallAction.None,
            watchdog.evaluate(nowMs = 5_000L, positionSec = 12.0, cacheDurationSec = 0.1, isPaused = false),
        )

        watchdog.onPositionEvent(nowMs = 6_000L, positionSec = 13.0)
        assertEquals(
            MpvStallAction.Recovered,
            watchdog.evaluate(nowMs = 6_000L, positionSec = 13.0, cacheDurationSec = 3.0, isPaused = false),
        )
    }

    @Test
    fun `paused playback never errors and clears existing stall`() {
        val watchdog = MpvStallWatchdog()
        watchdog.reset(nowMs = 0L, positionSec = 20.0)

        assertEquals(
            MpvStallAction.Buffering,
            watchdog.evaluate(nowMs = 4_000L, positionSec = 20.0, cacheDurationSec = 0.0, isPaused = false),
        )
        assertEquals(
            MpvStallAction.Recovered,
            watchdog.evaluate(nowMs = 5_000L, positionSec = 20.0, cacheDurationSec = 0.0, isPaused = true),
        )
        assertEquals(
            MpvStallAction.None,
            watchdog.evaluate(nowMs = 30_000L, positionSec = 20.0, cacheDurationSec = 0.0, isPaused = true),
        )
    }

    @Test
    fun `dead stream with tiny reconnect jitter triggers stalled error after window`() {
        val watchdog = MpvStallWatchdog()
        watchdog.reset(nowMs = 0L, positionSec = 30.0)

        // 模拟重连期间每隔 2 秒微动 0.05s，20 秒窗口内净前进 < 0.5s
        var pos = 30.0
        for (step in 1..9) {
            pos += 0.04
            val now = step * 2_000L
            watchdog.onPositionEvent(now, pos)
            assertEquals(
                MpvStallAction.None,
                watchdog.evaluate(now, pos, cacheDurationSec = 0.0, isPaused = false),
            )
        }

        assertEquals(
            MpvStallAction.StalledError,
            watchdog.evaluate(nowMs = 20_000L, positionSec = pos, cacheDurationSec = 0.0, isPaused = false),
        )
    }
}
