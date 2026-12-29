@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.unit.IntOffset
import kotlinx.cinterop.useContents
import platform.CoreFoundation.CFRelease
import platform.CoreGraphics.CGAssociateMouseAndMouseCursorPosition
import platform.CoreGraphics.CGCursorIsVisible
import platform.CoreGraphics.CGEventCreate
import platform.CoreGraphics.CGEventCreateMouseEvent
import platform.CoreGraphics.CGEventGetLocation
import platform.CoreGraphics.CGEventPost
import platform.CoreGraphics.CGEventSetIntegerValueField
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGWarpMouseCursorPosition
import platform.CoreGraphics.kCGEventMouseMoved
import platform.CoreGraphics.kCGEventLeftMouseDown
import platform.CoreGraphics.kCGEventLeftMouseDragged
import platform.CoreGraphics.kCGEventLeftMouseUp
import platform.CoreGraphics.kCGEventRightMouseDown
import platform.CoreGraphics.kCGEventRightMouseDragged
import platform.CoreGraphics.kCGEventRightMouseUp
import platform.CoreGraphics.kCGHIDEventTap
import platform.CoreGraphics.kCGMouseButtonLeft
import platform.CoreGraphics.kCGMouseButtonRight
import platform.CoreGraphics.kCGMouseEventDeltaX
import platform.CoreGraphics.kCGMouseEventDeltaY
import kotlin.math.roundToInt

internal actual object TestMouse {
    private var down = false

    /** Where the pointer was last sent: on a busy machine the system says for a while yet that it is short of there. */
    private var sent: IntOffset? = null

    private fun post(type: UInt, dx: Int, dy: Int) {
        val at = pointer()
        val event = checkNotNull(CGEventCreateMouseEvent(null, type, CGPointMake(at.x.toDouble(), at.y.toDouble()), kCGMouseButtonRight))
        CGEventSetIntegerValueField(event, kCGMouseEventDeltaX, dx.toLong())
        CGEventSetIntegerValueField(event, kCGMouseEventDeltaY, dy.toLong())
        CGEventPost(kCGHIDEventTap, event)
        CFRelease(event)
    }

    /** An event says where the pointer goes, too: it is left where it is, and only the way it went is told. */
    actual fun move(dx: Int, dy: Int) = post(if (down) kCGEventRightMouseDragged else kCGEventMouseMoved, dx, dy)

    actual fun right(down: Boolean) {
        this.down = down
        post(if (down) kCGEventRightMouseDown else kCGEventRightMouseUp, 0, 0)
    }

    actual fun left(down: Boolean) = left(if (down) kCGEventLeftMouseDown else kCGEventLeftMouseUp, sent ?: pointer())

    actual fun drag(to: IntOffset) {
        sent = to
        left(kCGEventLeftMouseDragged, to)
    }

    private fun left(type: UInt, at: IntOffset) {
        val event = checkNotNull(CGEventCreateMouseEvent(null, type, CGPointMake(at.x.toDouble(), at.y.toDouble()), kCGMouseButtonLeft))
        CGEventPost(kCGHIDEventTap, event)
        CFRelease(event)
    }

    actual fun put(at: IntOffset) {
        sent = at
        CGWarpMouseCursorPosition(CGPointMake(at.x.toDouble(), at.y.toDouble()))
        CGAssociateMouseAndMouseCursorPosition(1)
        // Put there, it tells no window that it is there, as it does where a hand brought it: said here, the mouse not moved.
        val event = checkNotNull(CGEventCreateMouseEvent(null, kCGEventMouseMoved, CGPointMake(at.x.toDouble(), at.y.toDouble()), kCGMouseButtonLeft))
        CGEventSetIntegerValueField(event, kCGMouseEventDeltaX, 0)
        CGEventSetIntegerValueField(event, kCGMouseEventDeltaY, 0)
        CGEventPost(kCGHIDEventTap, event)
        CFRelease(event)
    }

    actual fun pointer(): IntOffset {
        val event = CGEventCreate(null)
        try {
            return CGEventGetLocation(event).useContents { IntOffset(x.roundToInt(), y.roundToInt()) }
        } finally {
            CFRelease(event)
        }
    }

    actual fun overOthers(at: IntOffset): String? = null

    actual fun sizes(): PointerSizes? = null

    @Suppress("DEPRECATION")
    actual fun seen(): Boolean? = CGCursorIsVisible() != 0

    actual fun keyboardAway(): Boolean = false
}
