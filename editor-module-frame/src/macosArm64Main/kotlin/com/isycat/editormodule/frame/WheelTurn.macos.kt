@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.geometry.Offset
import platform.AppKit.NSEvent
import platform.CoreFoundation.CFRelease
import platform.CoreGraphics.CGEventCreateScrollWheelEvent
import platform.CoreGraphics.kCGScrollEventUnitLine
import kotlin.math.roundToInt

/** Compose reads the turn from AppKit's own event: one is made for it, which no window is sent. Up and left are positive there. */
internal actual fun wheelTurn(steps: Offset): WheelTurn {
    val made = CGEventCreateScrollWheelEvent(null, kCGScrollEventUnitLine, 2u, -steps.y.roundToInt(), -steps.x.roundToInt())
    val event = made?.let { NSEvent.eventWithCGEvent(it) }
    made?.let { CFRelease(it) }
    return WheelTurn(-steps, event)
}
