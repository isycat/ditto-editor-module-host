@file:OptIn(ExperimentalStdlibApi::class)

package toolkit.ui

import platform.AppKit.NSApplication
import kotlin.native.EagerInitialization

/** AppKit started before any test, as in a program with windows: without it NSCursor has no cursors, and Compose fails comparing two that are null. */
@Suppress("unused", "DEPRECATION")
@EagerInitialization
private val application = NSApplication.sharedApplication
