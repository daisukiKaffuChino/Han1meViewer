package io.github.daisukikaffuchino.han1meviewer.ui.player

import kotlin.test.Test
import kotlin.test.assertEquals

class PipAspectRatioTest {

    @Test
    fun `invalid dimensions fall back to 16 by 9`() {
        assertEquals(16 to 9, computePipAspectRatio(0, 0))
        assertEquals(16 to 9, computePipAspectRatio(-1920, 1080))
        assertEquals(16 to 9, computePipAspectRatio(1920, 0))
    }

    @Test
    fun `standard landscape and portrait ratios pass through unchanged`() {
        assertEquals(1920 to 1080, computePipAspectRatio(1920, 1080))
        assertEquals(1080 to 1920, computePipAspectRatio(1080, 1920))
        assertEquals(1000 to 1000, computePipAspectRatio(1000, 1000))
    }

    @Test
    fun `extreme wide and tall ratios are clamped inside Android PiP bounds`() {
        assertEquals(238 to 100, computePipAspectRatio(3000, 1000))
        assertEquals(100 to 238, computePipAspectRatio(500, 2000))
    }
}
