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
import platform.AppKit.NSLayoutConstraint
import platform.AppKit.NSView
import platform.AppKit.NSViewFrameDidChangeNotification
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowCloseButton
import platform.AppKit.NSWindowDidExitFullScreenNotification
import platform.AppKit.NSWindowMiniaturizeButton
import platform.AppKit.NSWindowStyleMaskFullSizeContentView
import platform.AppKit.NSWindowTitleHidden
import platform.AppKit.NSWindowTitleVisible
import platform.AppKit.NSWindowWillEnterFullScreenNotification
import platform.AppKit.NSWindowZoomButton
import platform.AppKit.bottomAnchor
import platform.AppKit.centerXAnchor
import platform.AppKit.centerYAnchor
import platform.AppKit.currentEvent
import platform.AppKit.heightAnchor
import platform.AppKit.leftAnchor
import platform.AppKit.rightAnchor
import platform.AppKit.topAnchor
import platform.AppKit.translatesAutoresizingMaskIntoConstraints
import platform.AppKit.widthAnchor
import platform.Foundation.NSNotificationCenter
import platform.darwin.NSObjectProtocol
import toolkit.ui.WindowControls

/**
 * A window's title bar on macOS: the system's, or the program's [own], which the window's content then draws up to the
 * window's top, with the system's three buttons left on it, in the middle of its height. AppKit lays those out for a bar of
 * its own height each time it lays the window's frame out, so constraints hold them there ([hold]).
 */
internal class MacCaption(val window: NSWindow) : WindowControls {
    var own = false
        private set

    private var tall = 40.0
    private var fullScreen by mutableStateOf(false)

    private val heard: List<NSObjectProtocol> = listOf(
        // There the bar is the system's own, which comes down with the menu bar.
        on(NSWindowWillEnterFullScreenNotification) {
            fullScreen = true
            letGo()
        },
        on(NSWindowDidExitFullScreenNotification) {
            fullScreen = false
            hold()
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
        letGo()
        hold()
        redrawnInPlace()
    }

    /**
     * Has what the window draws in take the content's place again once this turn is over: in the middle of a frame, as the
     * window opens, a changed bar leaves it as far below the window's top as the system's bar was tall.
     */
    private fun redrawnInPlace() {
        CoroutineScope(Dispatchers.Main).launch {
            window.contentView?.let { NSNotificationCenter.defaultCenter.postNotificationName(NSViewFrameDidChangeNotification, it) }
        }
    }

    /** What holds the system's bar at the height of the program's, and its buttons in the middle of it. */
    private var held: List<NSLayoutConstraint> = emptyList()
    private var height: NSLayoutConstraint? = null
    private var holding: List<NSView> = emptyList()

    /** Holds the system's buttons in the middle of the program's own bar. */
    private fun hold() {
        if (!own || fullScreen || held.isNotEmpty()) return
        val buttons = listOf(NSWindowCloseButton, NSWindowMiniaturizeButton, NSWindowZoomButton).mapNotNull { window.standardWindowButton(it) }
        val bar = buttons.firstOrNull()?.superview ?: return
        val container = bar.superview ?: return
        val frame = container.superview ?: return
        val apart = buttons.map { button -> button.frame.useContents { origin.x } }.let { it.last() - it.first() } / (buttons.size - 1).coerceAtLeast(1)
        val tallAs = container.heightAnchor.constraintEqualToConstant(tall)
        held = listOf(
            tallAs,
            container.topAnchor.constraintEqualToAnchor(frame.topAnchor),
            container.leftAnchor.constraintEqualToAnchor(frame.leftAnchor),
            container.widthAnchor.constraintEqualToAnchor(frame.widthAnchor),
            bar.topAnchor.constraintEqualToAnchor(container.topAnchor),
            bar.bottomAnchor.constraintEqualToAnchor(container.bottomAnchor),
            bar.leftAnchor.constraintEqualToAnchor(container.leftAnchor),
            bar.rightAnchor.constraintEqualToAnchor(container.rightAnchor),
        ) + buttons.flatMapIndexed { index, button ->
            listOf(
                button.centerYAnchor.constraintEqualToAnchor(container.centerYAnchor),
                button.centerXAnchor.constraintEqualToAnchor(container.leftAnchor, constant = FIRST + index * apart),
            )
        }
        height = tallAs
        holding = listOf(container, bar) + buttons
        holding.forEach { it.translatesAutoresizingMaskIntoConstraints = false }
        NSLayoutConstraint.activateConstraints(held)
    }

    /** Leaves the bar and its buttons to the system's own layout. */
    private fun letGo() {
        NSLayoutConstraint.deactivateConstraints(held)
        holding.forEach { it.translatesAutoresizingMaskIntoConstraints = true }
        held = emptyList()
        holding = emptyList()
        height = null
    }

    override val maximised: Boolean get() = window.zoomed

    /** In full screen the system has its buttons in the menu bar: a hair, as with no room at all the bar would draw some. */
    override val systemButtons: Dp get() = if (fullScreen) 0.01.dp else ROOM

    override fun barIs(tall: Dp) {
        this.tall = tall.value.toDouble()
        height?.constant = this.tall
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
        /** From the window's edge to the close button's middle, as far as that is from its top, and to where the program's part of the bar begins. */
        const val FIRST = 20.0
        val ROOM = 74.dp
    }
}

/** Has the system draw what it draws of the window, its bar, buttons and edge, light or dark as [caption] is. */
internal fun NSWindow.dress(caption: Color) {
    appearance = NSAppearance.appearanceNamed(if (caption.luminance() < 0.5f) NSAppearanceNameDarkAqua else NSAppearanceNameAqua)
}
