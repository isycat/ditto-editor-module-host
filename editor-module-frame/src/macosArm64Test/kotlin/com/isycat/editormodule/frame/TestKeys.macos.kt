@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import platform.CoreFoundation.CFRelease
import platform.CoreGraphics.CGEventCreateKeyboardEvent
import platform.CoreGraphics.CGEventCreateScrollWheelEvent
import platform.CoreGraphics.CGEventPost
import platform.CoreGraphics.CGEventSetFlags
import platform.CoreGraphics.kCGEventFlagMaskAlternate
import platform.CoreGraphics.kCGEventFlagMaskShift
import platform.CoreGraphics.kCGHIDEventTap
import platform.CoreGraphics.kCGScrollEventUnitLine

internal actual object TestKeys {
    private var held = 0uL

    private fun press(key: Int, down: Boolean, flag: ULong = 0uL) {
        held = if (down) held or flag else held and flag.inv()
        val event = checkNotNull(CGEventCreateKeyboardEvent(null, key.toUShort(), down))
        CGEventSetFlags(event, held)
        CGEventPost(kCGHIDEventTap, event)
        CFRelease(event)
    }

    // The keys' places on Apple's keyboards (kVK_Option, kVK_Shift, kVK_ANSI_Q, kVK_Escape).
    actual fun alt(down: Boolean) = press(0x3A, down, kCGEventFlagMaskAlternate)

    actual fun shift(down: Boolean) = press(0x38, down, kCGEventFlagMaskShift)

    actual fun q(down: Boolean) = press(0x0C, down)

    actual fun escape(down: Boolean) = press(0x35, down)

    actual fun altGraph(down: Boolean): Boolean = false

    actual fun wheel() {
        val event = checkNotNull(CGEventCreateScrollWheelEvent(null, kCGScrollEventUnitLine, 1u, -1))
        CGEventPost(kCGHIDEventTap, event)
        CFRelease(event)
    }

    actual val wheelWithAlt: Boolean get() = true

    actual fun grab(on: Boolean): Boolean = false

    actual fun away(): Boolean = false
}
