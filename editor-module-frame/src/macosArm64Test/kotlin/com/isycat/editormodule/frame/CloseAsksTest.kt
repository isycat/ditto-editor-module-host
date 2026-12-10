@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowStyleMaskClosable
import platform.AppKit.NSWindowStyleMaskTitled
import platform.Foundation.NSMakeRect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The macOS window's close button (IDE-70b): it asks the program, as Quit does, and the window stays. */
class CloseAsksTest {
    @Test
    fun theCloseButtonAsksTheProgramAndTheWindowStays() {
        var asked = 0
        val asks = CloseAsks { asked++ }
        val window = NSWindow(NSMakeRect(0.0, 0.0, 200.0, 100.0), NSWindowStyleMaskTitled or NSWindowStyleMaskClosable, NSBackingStoreBuffered, false)
        window.releasedWhenClosed = false
        window.delegate = asks
        // What the close button does: performClose asks the delegate, and closes only where it says yes.
        window.performClose(null)
        assertEquals(1, asked)
        assertFalse(asks.windowShouldClose(window))
        assertEquals(2, asked)
        window.delegate = null
        window.close()
    }
}
