package io.github.daisukikaffuchino.han1meviewer.util

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SafFileManagerNoMediaTest {

    @Test
    fun `matches provider-renamed duplicate nomedia files`() {
        assertTrue(SafFileManager.isDuplicateNoMediaName(" (1).nomedia"))
        assertTrue(SafFileManager.isDuplicateNoMediaName("(2).nomedia"))
        assertTrue(SafFileManager.isDuplicateNoMediaName(".nomedia (3)"))
        assertTrue(SafFileManager.isDuplicateNoMediaName(".nomedia(12)"))
    }

    @Test
    fun `does not match canonical nomedia or unrelated files`() {
        assertFalse(SafFileManager.isDuplicateNoMediaName(".nomedia"))
        assertFalse(SafFileManager.isDuplicateNoMediaName("video.mp4"))
        assertFalse(SafFileManager.isDuplicateNoMediaName("info.json"))
        assertFalse(SafFileManager.isDuplicateNoMediaName("foo (1).nomedia"))
    }
}
