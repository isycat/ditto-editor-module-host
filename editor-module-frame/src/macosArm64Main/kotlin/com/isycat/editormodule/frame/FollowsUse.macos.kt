package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import platform.AppKit.NSWindowDidBecomeKeyNotification
import platform.AppKit.NSWindowDidResignKeyNotification
import platform.Foundation.NSNotificationCenter

/** As AppKit tells whoever asks: the windows' delegates, which Compose hears of it through, are the frame's own. */
@Composable
internal actual fun FollowsUse(use: WindowUse, parent: () -> Long) {
    LaunchedEffect(use) {
        // Given just after its content is first composed.
        while (parent() == 0L) delay(1)
        val window = checkNotNull(MacPointer.window(parent()))
        val center = NSNotificationCenter.defaultCenter
        // With no queue, they are told as it happens, on the main thread.
        val came = center.addObserverForName(NSWindowDidBecomeKeyNotification, window, null) { use.turned(true) }
        val went = center.addObserverForName(NSWindowDidResignKeyNotification, window, null) { use.turned(false) }
        try {
            use.turned(window.keyWindow)
            awaitCancellation()
        } finally {
            center.removeObserver(came)
            center.removeObserver(went)
        }
    }
}
