package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.sun.jna.Native
import com.sun.jna.platform.unix.X11
import java.awt.image.BufferedImage
import java.awt.Canvas
import java.awt.EventQueue
import java.awt.Frame
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import toolkit.ui.OffScreen
import toolkit.ui.host.SceneWindow

class JvmEditorSurfaceTest {
    private fun <T> awt(block: () -> T): T = FutureTask<T>(block).also { EventQueue.invokeLater(it) }.get(15, TimeUnit.SECONDS)

    @Test fun childRendersInTheParentAndFollowsTheTab() {
        check(!java.awt.GraphicsEnvironment.isHeadless()) { "Embedding needs the integration display" }
        val parent = HostWindow.make()
        val editor = JvmEditorSurface { Box(Modifier.fillMaxSize().background(Color.Red)) }
        try {
            val area = EditorBounds(parent.handle, 42, 30, 360, 240, 1f)
            val child = awt { editor.place(area); checkNotNull(editor.window) }
            val picture = drawn(child)
            assertEquals(0xffff0000.toInt(), picture.getRGB(20, 20))
            awt {
                editor.place(null)
                assertFalse(child.window.isVisible)
                editor.place(area.copy(width = 450))
                assertTrue(child.window.isVisible)
                assertTrue(child === editor.window)
            }
            val resized = drawn(child)
            assertTrue(resized.width > picture.width)
        } finally {
            awt { try { editor.close() } finally { parent.close() } }
        }
    }

    /** The editor's picture once its content has drawn, counted in frames: the first frame comes before its content. */
    private fun drawn(child: SceneWindow): BufferedImage {
        repeat(FRAMES) {
            val picture = awt { child.capture() }.get(15, TimeUnit.SECONDS)
            if (picture.getRGB(20, 20) != 0) return picture
        }
        error("the editor drew nothing in $FRAMES frames")
    }

    /**
     * The window a desktop host gives the editor, as the native frame's is: on Linux an X11 window of a connection of
     * its own, never mapped, as AWT's X11 toolkit takes no drop site in an embedded frame whose parent is one of its own
     * windows (XDropTargetRegistry.registerEmbeddedDropSite); elsewhere an AWT window off the screen.
     */
    private class HostWindow(val handle: Long, val close: () -> Unit) {
        companion object {
            fun make(): HostWindow = if (System.getProperty("os.name").orEmpty().startsWith("Linux")) {
                val x11 = X11.INSTANCE
                val display = checkNotNull(x11.XOpenDisplay(null)) { "no X11 display" }
                val window = x11.XCreateSimpleWindow(display, x11.XDefaultRootWindow(display), 0, 0, 640, 480, 0, 0, 0)
                x11.XSync(display, false)
                HostWindow(window.toLong()) { x11.XDestroyWindow(display, window); x11.XCloseDisplay(display) }
            } else {
                val frame = FutureTask {
                    Frame().apply {
                        isUndecorated = true
                        add(Canvas())
                        setBounds(OffScreen.spot, OffScreen.spot, 640, 480)
                        isVisible = true
                    }
                }.also { EventQueue.invokeLater(it) }.get(15, TimeUnit.SECONDS)
                HostWindow(Native.getComponentID(frame.getComponent(0))) { frame.dispose() }
            }
        }
    }

    private companion object {
        const val FRAMES = 30
    }
}
