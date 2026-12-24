@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import kotlinx.cinterop.readValue
import kotlinx.cinterop.toKString
import platform.AppKit.NSApplication
import platform.AppKit.NSEvent
import platform.AppKit.NSEventTypeApplicationDefined
import platform.AppKit.NSWindow
import platform.AppKit.postEvent
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSZeroPoint
import platform.posix.getenv

internal actual fun mayOpenWindows() = getenv("TOOLKIT_PRIVATE_DISPLAY")?.toKString() == "1"

/** Quitting ends the process here, the tests' own: the event loop alone is stopped, by its next event, and the window put away. */
internal actual fun endWindow(quit: () -> Unit) {
    val application = NSApplication.sharedApplication
    // Its delegate ends the program as the last window goes, which here is the tests'.
    application.delegate = null
    // As quitting does first: a dialog still open would be the next test's.
    NativeDialogs.end()
    for (window in application.windows) (window as NSWindow).orderOut(null)
    application.stop(null)
    NSEvent.otherEventWithType(NSEventTypeApplicationDefined, NSZeroPoint.readValue(), 0u, 0.0, 0, null, 0, 0, 0)
        ?.let { application.postEvent(it, atStart = true) }
}

internal actual fun maximises() = true

internal actual fun onScreen() = NativeDesktop.onScreen

/**
 * The application, there before any test, as it is in a program before it composes anything: AppKit has no cursors before
 * it, and Compose keeps the first it gets, so what gives an element another cursor later would end the process.
 */
@Suppress("unused", "DEPRECATION")
@OptIn(kotlin.ExperimentalStdlibApi::class)
@kotlin.native.EagerInitialization
private val application = NSApplication.sharedApplication

internal actual fun drawsAhead() = false

internal actual fun uncover(window: Long) {
    // From the screen's bottom, as AppKit counts, and clear of the Dock.
    MacPointer.window(window)?.setFrame(CGRectMake(120.0, 80.0, 600.0, 180.0), display = true)
}

internal actual fun takesKeyboard(): Boolean {
    val window = MacPointer.window(NativeDesktop.mainParent()) ?: return false
    if (window.keyWindow) return true
    NSApplication.sharedApplication.activateIgnoringOtherApps(true)
    window.makeKeyAndOrderFront(null)
    return false
}
