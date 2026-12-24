@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import kotlinx.cinterop.interpretObjCPointerOrNull
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.AppKit.NSApplication
import platform.AppKit.NSCursor
import platform.AppKit.NSEvent
import platform.AppKit.NSEventMaskLeftMouseDragged
import platform.AppKit.NSEventMaskMouseMoved
import platform.AppKit.NSEventMaskOtherMouseDragged
import platform.AppKit.NSEventMaskRightMouseDragged
import platform.AppKit.NSScreen
import platform.AppKit.NSView
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowDidMiniaturizeNotification
import platform.AppKit.NSWindowDidResignKeyNotification
import platform.AppKit.NSWindowWillCloseNotification
import platform.CoreGraphics.CGAssociateMouseAndMouseCursorPosition
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGWarpMouseCursorPosition
import platform.Foundation.NSNotificationCenter
import kotlin.math.roundToInt

internal actual val systemPointer: SystemPointer get() = MacPointer

/**
 * macOS': the pointer hidden and cut from the mouse, so it stands still (CGAssociateMouseAndMouseCursorPosition), and the
 * mouse's motion as AppKit's events tell it, which go on as the pointer stands, as toolkit.ui.host.MacPointer does for
 * the JVM. Places are in points down from the first screen's top, as Quartz has them.
 */
internal object MacPointer : SystemPointer {
    private var hold: SystemHold? = null

    /** The window that [view] is in. */
    fun window(view: Long): NSWindow? = interpretObjCPointerOrNull<NSView>(checkNotNull(view.toCPointer<kotlinx.cinterop.ByteVar>()).rawValue)?.window

    /** The first screen's height, which AppKit counts places up from the bottom of. */
    private fun top(): Double = (NSScreen.screens.firstOrNull() as NSScreen?)?.frame?.useContents { size.height } ?: 0.0

    override fun contentOnScreen(window: Long): IntRect? = window(window)?.let(::content)

    private fun content(window: NSWindow): IntRect = window.contentRectForFrameRect(window.frame).useContents {
        val x = origin.x.roundToInt()
        val y = (top() - origin.y - size.height).roundToInt()
        IntRect(x, y, x + size.width.roundToInt(), y + size.height.roundToInt())
    }

    override fun pointer(): IntOffset = NSEvent.mouseLocation.useContents { IntOffset(x.roundToInt(), (top() - y).roundToInt()) }

    override fun pixels(window: Long): Double = window(window)?.backingScaleFactor ?: 1.0

    override fun hold(window: Long, at: Offset?, hold: SystemHold): (() -> Unit)? {
        val own = window(window) ?: return null
        if (!own.keyWindow) {
            // A right button's press comes to a window without bringing it the keyboard: it is brought here.
            if (NSEvent.pressedMouseButtons == 0uL) return null
            NSApplication.sharedApplication.activateIgnoringOtherApps(true)
            own.makeKeyAndOrderFront(null)
            // The window may be the keyboard's a moment later only; one that never is lets go.
            CoroutineScope(NativeDesktop.mainThread).launch {
                delay(500)
                if (!own.keyWindow) hold.lost()
            }
        }
        this.hold?.lost()
        val (homeX, homeY) = NSEvent.mouseLocation.useContents { x to top() - y }
        val home = IntOffset(homeX.roundToInt(), homeY.roundToInt())
        // The interface's pixels, as the desktop's points.
        val rest = content(own).rest(at?.div(own.backingScaleFactor.toFloat()), home)
        val monitor = NSEvent.addLocalMonitorForEventsMatchingMask(
            NSEventMaskMouseMoved or NSEventMaskLeftMouseDragged or NSEventMaskRightMouseDragged or NSEventMaskOtherMouseDragged,
        ) { event ->
            event?.let { hold.moved(it.deltaX, it.deltaY) }
            event
        } ?: return null
        val center = NSNotificationCenter.defaultCenter
        // With no queue, they are told as they happen, on the main thread.
        val observers = listOf(NSWindowDidResignKeyNotification, NSWindowWillCloseNotification, NSWindowDidMiniaturizeNotification)
            .map { center.addObserverForName(it, own, null) { hold.lost() } }
        this.hold = hold
        NSCursor.hide()
        if (rest != home) CGWarpMouseCursorPosition(CGPointMake(rest.x.toDouble(), rest.y.toDouble()))
        CGAssociateMouseAndMouseCursorPosition(0)
        return {
            this.hold = null
            NSEvent.removeMonitor(monitor)
            for (observer in observers) center.removeObserver(observer)
            CGWarpMouseCursorPosition(CGPointMake(homeX, homeY))
            // After the warp, which leaves the pointer deaf to the mouse a while: joining them again ends that.
            CGAssociateMouseAndMouseCursorPosition(1)
            NSCursor.unhide()
        }
    }
}
