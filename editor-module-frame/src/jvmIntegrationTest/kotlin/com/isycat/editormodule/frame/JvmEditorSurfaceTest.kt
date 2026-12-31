package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.unix.X11
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import java.awt.image.BufferedImage
import java.awt.Canvas
import java.awt.EventQueue
import java.awt.Frame
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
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
            assertChildPlaced(parent.handle, child, 42, 30, 360, 240)
            awt {
                editor.place(null)
                assertFalse(child.window.isVisible)
                editor.place(area.copy(x = 120, y = 44, width = 450))
                assertTrue(child.window.isVisible)
                assertTrue(child === editor.window)
            }
            val resized = drawn(child)
            assertTrue(resized.width > picture.width)
            assertChildPlaced(parent.handle, child, 120, 44, 450, 240)
        } finally {
            awt { try { editor.close() } finally { parent.close() } }
        }
    }

    /** An editor whose content fails as it is first composed leaves no window over what the host says of it, wherever it is placed after. */
    @Test fun anEditorThatFailsLeavesNoWindow() {
        val parent = HostWindow.make()
        var composed = 0
        val editor = JvmEditorSurface { composed++; error("no such method") }
        try {
            val area = EditorBounds(parent.handle, 42, 30, 360, 240, 1f)
            assertFailsWith<IllegalStateException> { awtThrowing { editor.place(area) } }
            awt {
                assertNull(editor.window, "its window is gone")
                editor.focus()
                editor.place(area.copy(width = 400))
                editor.place(null)
                editor.place(area)
                assertNull(editor.window, "it is not opened again")
            }
            assertEquals(1, composed)
        } finally {
            awt { try { editor.close() } finally { parent.close() } }
        }
    }

    /** [awt], with what [block] throws as it is. */
    private fun <T> awtThrowing(block: () -> T): T =
        try { awt(block) } catch (failed: java.util.concurrent.ExecutionException) { throw checkNotNull(failed.cause) }

    /**
     * Resized, as while the person drags the window's edge, the editor is never anywhere but its place: AWT's own resize of
     * an embedded frame on Windows puts it in the parent's corner, over the host's tabs, until it is placed again.
     */
    @Test fun aResizeNeverTakesItToTheParentsCorner() {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return
        val parent = HostWindow.make()
        val editor = JvmEditorSurface { Box(Modifier.fillMaxSize().background(Color.Red)) }
        try {
            val area = EditorBounds(parent.handle, 42, 30, 360, 240, 1f)
            val child = awt { editor.place(area); checkNotNull(editor.window) }
            drawn(child)
            val childHwnd = WinDef.HWND(Pointer(awt { Native.getComponentID(child.window) }))
            val parentHwnd = WinDef.HWND(Pointer(parent.handle))
            val done = java.util.concurrent.atomic.AtomicBoolean()
            val strayed = FutureTask {
                val inside = WinDef.RECT()
                val outside = WinDef.RECT()
                val places = mutableSetOf<Pair<Int, Int>>()
                while (!done.get()) {
                    User32.INSTANCE.GetWindowRect(parentHwnd, outside)
                    User32.INSTANCE.GetWindowRect(childHwnd, inside)
                    // Windows writes a child's place as it stands in its parent and only then, an axis at a time, adds
                    // where the parent stands on the screen. Read between the two, such an axis is right all the same.
                    places += (if (inside.left == area.x) area.x else inside.left - outside.left) to
                        (if (inside.top == area.y) area.y else inside.top - outside.top)
                }
                places
            }.also { Thread(it, "where the editor stands").start() }
            repeat(RESIZES) { step -> awt { editor.place(area.copy(width = 360 + step % 40, height = 240 + step % 30)) } }
            done.set(true)
            assertEquals(setOf(42 to 30), strayed.get(15, TimeUnit.SECONDS))
            // And its interface is laid out at the size it was last given.
            val last = area.copy(width = 500, height = 300)
            awt { editor.place(last) }
            val until = System.nanoTime() + DRAWS_NS
            while (awt { child.laidOut } != IntSize(last.width, last.height) && System.nanoTime() < until) drawn(child)
            assertEquals(IntSize(last.width, last.height), awt { child.laidOut })
        } finally {
            awt { try { editor.close() } finally { parent.close() } }
        }
    }

    /** Verifies the child window's native position inside the parent client area (not stripped to 0,0) and parent clipping. */
    private fun assertChildPlaced(parentHandle: Long, child: SceneWindow, x: Int, y: Int, width: Int, height: Int) {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return
        awt {
            val parentHwnd = WinDef.HWND(Pointer(parentHandle))
            val childHwnd = WinDef.HWND(Pointer(Native.getComponentID(child.window)))
            val parentRect = WinDef.RECT()
            val childRect = WinDef.RECT()
            assertTrue(User32.INSTANCE.GetWindowRect(parentHwnd, parentRect))
            assertTrue(User32.INSTANCE.GetWindowRect(childHwnd, childRect))
            assertEquals(x, childRect.left - parentRect.left, "child x inside parent")
            assertEquals(y, childRect.top - parentRect.top, "child y inside parent")
            assertEquals(width, childRect.right - childRect.left, "child width")
            assertEquals(height, childRect.bottom - childRect.top, "child height")
            val parentStyle = User32.INSTANCE.GetWindowLong(parentHwnd, WinUser.GWL_STYLE)
            assertTrue(parentStyle and WinUser.WS_CLIPCHILDREN != 0, "parent HWND must have WS_CLIPCHILDREN")
        }
    }

    /** The editor's picture once its content has drawn: the first frames come before its content, on a busy machine many of them. */
    private fun drawn(child: SceneWindow): BufferedImage {
        val until = System.nanoTime() + DRAWS_NS
        while (System.nanoTime() < until) {
            val picture = awt { child.capture() }.get(15, TimeUnit.SECONDS)
            // Smaller until the system has given it its size.
            if (picture.width > 20 && picture.height > 20 && picture.getRGB(20, 20) != 0) return picture
            Thread.sleep(10)
        }
        error("the editor drew nothing in ${TimeUnit.NANOSECONDS.toSeconds(DRAWS_NS)} s")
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
                val mac = System.getProperty("os.name").orEmpty().startsWith("Mac")
                HostWindow(if (mac) view(frame) else Native.getComponentID(frame.getComponent(0))) { frame.dispose() }
            }

            /** [frame]'s NSView, which a Mac's embedded frame goes into: AWT has it, and gives no component's by an id. */
            private fun view(frame: Frame): Long {
                val accessor = Class.forName("sun.awt.AWTAccessor").getMethod("getComponentAccessor").invoke(null)
                val peer = Class.forName("sun.awt.AWTAccessor\$ComponentAccessor").getMethod("getPeer", java.awt.Component::class.java).invoke(accessor, frame)
                val window = Class.forName("sun.lwawt.LWWindowPeer").getMethod("getPlatformWindow").invoke(peer)
                val content = Class.forName("sun.lwawt.macosx.CPlatformWindow").getMethod("getContentView").invoke(window)
                return Class.forName("sun.lwawt.macosx.CPlatformView").getMethod("getAWTView").invoke(content) as Long
            }
        }
    }

    private companion object {
        val DRAWS_NS = TimeUnit.SECONDS.toNanos(15)
        const val RESIZES = 200
    }
}
