package io.github.daisukikaffuchino.han1meviewer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HanimeResolutionTest {

    @Test
    fun `parses heights from numeric, P-suffixed, and 4K or 8K labels`() {
        assertEquals(2160, HanimeResolution.parseHeight("2160"))
        assertEquals(2160, HanimeResolution.parseHeight("2160P"))
        assertEquals(2160, HanimeResolution.parseHeight("4K"))
        assertEquals(2160, HanimeResolution.parseHeight("uhd"))
        assertEquals(4320, HanimeResolution.parseHeight("8k"))
        assertEquals(1440, HanimeResolution.parseHeight("1440"))
        assertEquals(1080, HanimeResolution.parseHeight("1080p"))
        assertNull(HanimeResolution.parseHeight(null))
        assertNull(HanimeResolution.parseHeight("Unknown"))
    }

    @Test
    fun `maps 2160 to 4K and orders resolutions from highest to lowest with unknown last`() {
        val resolution = HanimeResolution()
        resolution.parseResolution("720", "https://example.com/720.mp4", "video/mp4")
        resolution.parseResolution(null, "https://example.com/unknown.mp4", "video/mp4")
        resolution.parseResolution("2160", "https://example.com/4k.mp4", "video/mp4")
        resolution.parseResolution("1080P", "https://example.com/1080.mp4", "video/mp4")
        resolution.parseResolution("1440", "https://example.com/1440.mp4", "video/mp4")

        val map = resolution.toResolutionLinkMap()
        assertEquals(
            listOf("4K", "1440P", "1080P", "720P", "Unknown"),
            map.keys.toList(),
        )
        assertEquals("https://example.com/4k.mp4", map["4K"]?.link)
    }
}
