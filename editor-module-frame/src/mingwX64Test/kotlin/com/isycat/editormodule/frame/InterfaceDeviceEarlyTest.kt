package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.DesktopNativeMainThread
import androidx.compose.ui.window.WindowGraphics
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.ui.host.InterfaceDevice
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The interface's device asked for as a window opens, while the CPU still draws its frames (its OpenGL is set up on a
 * thread of its own): answered from a frame OpenGL drew, never from one before, which knows no device.
 */
class InterfaceDeviceEarlyTest {
    @Test
    fun aDeviceAskedForBeforeOpenGlIsReadyIsAnsweredOnceItIs() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        val sharing = InterfaceDevice.sharing
        // Asked before the window's first frame, which it draws as it opens, ahead of what the main thread has queued.
        DesktopNativeMainThread.runs()
        var byCpu = 0
        var byOpenGl = 0
        var answeredTooSoon = false
        var answered = false
        ComposeNativeFrames().window("Device", DpSize(320.dp, 240.dp), null, {}, {}) { quit ->
            var frame by remember { mutableIntStateOf(0) }
            Box(
                Modifier.fillMaxSize().drawBehind {
                    // Read here, so that each frame draws.
                    check(frame >= 0)
                    if (sharing.isCompleted && byOpenGl == 0) answeredTooSoon = true
                    if (WindowGraphics.context != null) byOpenGl++ else byCpu++
                },
            )
            LaunchedEffect(Unit) {
                answered = withTimeoutOrNull(30_000) {
                    while (!sharing.isCompleted || byOpenGl == 0) withFrameNanos { frame++ }
                } != null
                endWindow(quit)
            }
        }
        println("frames drawn by the CPU: $byCpu, by OpenGL: $byOpenGl")
        assertTrue(!answeredTooSoon, "the device was answered while only the CPU had drawn, in $byCpu frames")
        assertTrue(answered, "no answer in 30 s, with $byOpenGl frames drawn by OpenGL")
    }
}
