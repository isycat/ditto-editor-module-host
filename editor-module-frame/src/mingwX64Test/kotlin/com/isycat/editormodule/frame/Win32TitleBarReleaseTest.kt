package com.isycat.editormodule.frame

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The release the title bar gives its window after the system's move loop (the first double click after a drag). */
class Win32TitleBarReleaseTest {
    @Test
    fun theReleaseCarriesThePointersClientPosition() {
        assertEquals((20L shl 16) or 10L, Win32TitleBar.releaseAt(false, 10, 20))
    }

    @Test
    fun aPositionLeftOfOrAboveTheClientAreaKeepsItsSign() {
        // Negative halves are the 16-bit two's complement a mouse message holds.
        val at = Win32TitleBar.releaseAt(false, -5, -7)!!
        assertEquals(-5, at.toShort().toInt())
        assertEquals(-7, (at shr 16).toShort().toInt())
    }

    @Test
    fun noReleaseWhereTheButtonIsStillDown() {
        // The move was cancelled with Esc: the real release is still to come.
        assertNull(Win32TitleBar.releaseAt(true, 10, 20))
    }

    @Test
    fun noReleaseWhereThePointerIsUnknown() {
        assertNull(Win32TitleBar.releaseAt(false, null, null))
        assertNull(Win32TitleBar.releaseAt(false, 10, null))
    }
}
