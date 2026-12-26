@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import platform.AppKit.NSAppearance
import platform.AppKit.NSAppearanceNameAqua
import platform.AppKit.NSAppearanceNameDarkAqua
import platform.AppKit.NSApplication
import platform.AppKit.NSEvent
import platform.AppKit.NSEventTypeLeftMouseUp
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowCloseButton
import platform.AppKit.NSWindowDidBecomeKeyNotification
import platform.AppKit.NSWindowDidExitFullScreenNotification
import platform.AppKit.NSWindowDidResizeNotification
import platform.AppKit.NSWindowMiniaturizeButton
import platform.AppKit.NSWindowStyleMaskFullSizeContentView
import platform.AppKit.NSWindowTitleHidden
import platform.AppKit.NSWindowTitleVisible
import platform.AppKit.NSWindowWillEnterFullScreenNotification
import platform.AppKit.NSWindowZoomButton
import platform.AppKit.currentEvent
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSNotificationCenter
import platform.darwin.NSObjectProtocol
import toolkit.ui.WindowControls

/**
 * A window's title bar on macOS: the system's, or the program's [own], which the window's content then draws up to the
 * window's top, with the system's three buttons left on it, in the middle of its height. AppKit lays those out for a bar of
 * its own height each time it lays the window's frame out: they are put back after ([settle]).
 */
internal class MacCaption(val window: NSWindow) : WindowControls {
    var own = false
        private set

    private var tall = 40.0
    private var fullScreen by mutableStateOf(false)

    private val heard: List<NSObjectProtocol> = listOf(
        on(NSWindowDidResizeNotification) { settle() },
        on(NSWindowDidBecomeKeyNotification) { settle() },
        on(NSWindowWillEnterFullScreenNotification) { fullScreen = true },
        on(NSWindowDidExitFullScreenNotification) {
            fullScreen = false
            settle()
        },
    )

    private fun on(name: String?, then: () -> Unit) = NSNotificationCenter.defaultCenter.addObserverForName(name, window, null) { then() }

    /** Hears of the window no more. */
    fun end() = heard.forEach(NSNotificationCenter.defaultCenter::removeObserver)

    /** Makes the bar the program's [own], or the system's again. */
    fun own(own: Boolean) {
        this.own = own
        val mask = window.styleMask
        window.styleMask = if (own) mask or NSWindowStyleMaskFullSizeContentView else mask and NSWindowStyleMaskFullSizeContentView.inv()
        window.titlebarAppearsTransparent = own
        window.titleVisibility = if (own) NSWindowTitleHidden else NSWindowTitleVisible
        // Else AppKit takes every press in its bar's height to move the window by, those on the program's tabs too.
        window.movable = !own
        settle()
    }

    /** Puts the system's buttons in the middle of the program's own bar. */
    fun settle() {
        if (!own || fullScreen) return
        val buttons = listOf(NSWindowCloseButton, NSWindowMiniaturizeButton, NSWindowZoomButton).mapNotNull { window.standardWindowButton(it) }
        val bar = buttons.firstOrNull()?.superview ?: return
        val (wide, high) = window.frame.useContents { size.width to size.height }
        bar.superview?.setFrame(CGRectMake(0.0, high - tall, wide, tall))
        bar.setFrame(CGRectMake(0.0, 0.0, wide, tall))
        val places = buttons.map { button -> button.frame.useContents { origin.x to size.height } }
        val shift = LEFT - places.first().first
        buttons.zip(places) { button, (x, height) -> button.setFrameOrigin(CGPointMake(x + shift, (tall - height) / 2)) }
    }

    override val maximised: Boolean get() = window.zoomed

    /** In full screen the system has its buttons in the menu bar: a hair, as with no room at all the bar would draw some. */
    override val systemButtons: Dp get() = if (fullScreen) 0.01.dp else ROOM

    override fun barIs(tall: Dp) {
        if (this.tall == tall.value.toDouble()) return
        this.tall = tall.value.toDouble()
        settle()
    }

    override fun minimise() = window.miniaturize(null)

    override fun toggleMaximised() = window.zoom(null)

    override fun move() {
        // The system's move follows its own pointer, which a staged press is not of.
        if (StagedHand.on) return
        val press = NSApplication.sharedApplication.currentEvent ?: return
        window.performWindowDragWithEvent(press)
        // The system takes the button's release with the move, and the interface would hold the button down for good.
        val release = NSEvent.mouseEventWithType(NSEventTypeLeftMouseUp, press.locationInWindow, 0u, press.timestamp, window.windowNumber, null, 0, 1, 0f) ?: return
        CoroutineScope(Dispatchers.Main).launch { window.contentView?.mouseUp(release) }
    }

    private companion object {
        /** From the window's edge to the close button, and to where the program's part of the bar begins. */
        const val LEFT = 12.0
        val ROOM = 70.dp
    }
}

/** Has the system draw what it draws of the window, its bar, buttons and edge, light or dark as [caption] is. */
internal fun NSWindow.dress(caption: Color) {
    appearance = NSAppearance.appearanceNamed(if (caption.luminance() < 0.5f) NSAppearanceNameDarkAqua else NSAppearanceNameAqua)
}
