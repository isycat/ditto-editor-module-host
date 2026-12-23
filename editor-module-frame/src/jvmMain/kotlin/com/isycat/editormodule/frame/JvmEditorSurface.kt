package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.unix.X11
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import java.awt.Canvas
import java.awt.EventQueue
import java.awt.Frame
import java.awt.Rectangle
import kotlin.math.roundToInt
import toolkit.ui.host.SceneWindow

/**
 * A Compose editor hosted by an existing desktop window. The JDK's embedded frame is a child of the
 * supplied client area. It has no title bar, application loop, or taskbar entry of its own.
 * The bundled desktop runtime must export its embedded-frame package to the application.
 */
class JvmEditorSurface(private val content: @Composable () -> Unit) : AutoCloseable {
    private var parent = 0L
    private var scene: SceneWindow? = null
    private var lastBounds: EditorBounds? = null
    private var focusPending = false
    private var closed = false

    /** Its content failed as it was first shown, which the caller of [place] heard: it has no window from then on. */
    private var failed = false
    private var x11Display: X11.Display? = null

    /**
     * Call on the AWT thread. Hiding a tab retains its document and composition. An editor that fails as it is first shown
     * throws here once and leaves no window: an empty one would cover what the host says of it wherever it is placed next.
     */
    fun place(bounds: EditorBounds?) {
        check(EventQueue.isDispatchThread())
        check(!closed)
        if (failed) return
        if (bounds == null) {
            focusPending = false
            lastBounds = null
            scene?.window?.isVisible = false
            return
        }
        if (parent != bounds.parent) {
            scene?.close()
            scene = null
            lastBounds = null
            val frame = embeddedFrame(bounds.parent)
            try {
                // WEmbeddedFrame(long) calls addNotify() and show() in its constructor at (0, 0).
                // Hide immediately so it never flashes over the host's file tree or tab bar before placement.
                frame.isVisible = false
                scene = SceneWindow(frame, content = content)
                parent = bounds.parent
            } catch (failure: Throwable) {
                frame.dispose()
                throw failure
            }
        }
        val view = checkNotNull(scene)
        val frame = view.window as Frame
        val scale = frame.graphicsConfiguration?.defaultTransform?.scaleX ?: bounds.density.toDouble()
        fun logical(value: Int) = (value / scale).roundToInt()
        val logicalWidth = logical(bounds.width).coerceAtLeast(1)
        val logicalHeight = logical(bounds.height).coerceAtLeast(1)
        val logicalBounds = Rectangle(logical(bounds.x), logical(bounds.y), logicalWidth, logicalHeight)
        val sizeChanged = lastBounds == null || lastBounds?.width != bounds.width || lastBounds?.height != bounds.height
        val moved = lastBounds != bounds
        if (!view.shown) {
            if (isMac) {
                frame.bounds = logicalBounds
            } else {
                frame.setSize(logicalWidth, logicalHeight)
                frame.validate()
                placeNative(frame, view.canvas, bounds)
            }
            try {
                view.show()
            } catch (failure: Throwable) {
                failed = true
                focusPending = false
                scene = null
                try {
                    view.close()
                } catch (closing: Throwable) {
                    failure.addSuppressed(closing)
                }
                throw failure
            }
            if (!isMac) placeNative(frame, view.canvas, bounds)
        } else {
            if (isMac) {
                if (frame.bounds != logicalBounds) frame.bounds = logicalBounds
            } else {
                // Windows' peer moves an embedded frame to its parent's corner on every setSize (WM_AWT_RESHAPE_COMPONENT,
                // CHECK_EMBEDDED), over the host's tabs until it is placed again: there the size goes with the place, and
                // AWT takes it from the window, as it does where a person resizes one.
                if (sizeChanged && !isWindows) {
                    frame.setSize(logicalWidth, logicalHeight)
                    frame.validate()
                }
                if (moved || !frame.isVisible) placeNative(frame, view.canvas, bounds)
            }
            if (!frame.isVisible) {
                frame.isVisible = true
                if (!isMac) placeNative(frame, view.canvas, bounds)
            }
        }
        lastBounds = bounds
        if (focusPending) focus()
    }

    /** The embedded frame handles its own keyboard, pointer, clipboard and text input. */
    fun focus() {
        check(EventQueue.isDispatchThread())
        if (failed) return
        val view = scene
        if (view == null || !view.window.isVisible) {
            focusPending = true
            return
        }
        focusPending = false
        activateEmbedded(view.window)
        view.canvas.requestFocusInWindow()
    }

    internal val window get() = scene

    override fun close() {
        check(EventQueue.isDispatchThread())
        if (!closed) {
            closed = true
            focusPending = false
            lastBounds = null
            scene?.close()
            scene = null
            x11Display?.let { X11.INSTANCE.XCloseDisplay(it) }
            x11Display = null
        }
    }

    /**
     * Positions the embedded frame at exact device-pixel [bounds] inside its parent window.
     * OpenJDK's WEmbeddedFrame and XEmbeddedFrame strip (x, y) to (0, 0) in Component.setBounds;
     * moving the native child window directly preserves exact placement and avoids DPI rounding gaps.
     */
    private fun placeNative(frame: Frame, canvas: Canvas, bounds: EditorBounds) {
        when {
            isWindows -> {
                val frameId = Native.getComponentID(frame)
                if (frameId == 0L) return
                val parentHwnd = WinDef.HWND(Pointer(bounds.parent))
                val parentStyle = User32.INSTANCE.GetWindowLong(parentHwnd, WinUser.GWL_STYLE)
                if (parentStyle and WinUser.WS_CLIPCHILDREN == 0) {
                    User32.INSTANCE.SetWindowLong(parentHwnd, WinUser.GWL_STYLE, parentStyle or WinUser.WS_CLIPCHILDREN)
                }
                val frameHwnd = WinDef.HWND(Pointer(frameId))
                val frameStyle = User32.INSTANCE.GetWindowLong(frameHwnd, WinUser.GWL_STYLE)
                val wantedStyle = WinUser.WS_CLIPSIBLINGS or WinUser.WS_CLIPCHILDREN
                if (frameStyle and wantedStyle != wantedStyle) {
                    User32.INSTANCE.SetWindowLong(frameHwnd, WinUser.GWL_STYLE, frameStyle or wantedStyle)
                }
                val flags = WinUser.SWP_NOZORDER or WinUser.SWP_NOACTIVATE
                User32.INSTANCE.SetWindowPos(frameHwnd, null, bounds.x, bounds.y, bounds.width, bounds.height, flags)
                val canvasId = Native.getComponentID(canvas)
                if (canvasId != 0L) {
                    User32.INSTANCE.SetWindowPos(WinDef.HWND(Pointer(canvasId)), null, 0, 0, bounds.width, bounds.height, flags)
                }
            }
            isLinux -> {
                val frameId = Native.getComponentID(frame)
                if (frameId == 0L) return
                val display = x11Display ?: X11.INSTANCE.XOpenDisplay(null)?.also { x11Display = it } ?: return
                x11Bounds.XMoveResizeWindow(display, X11.Window(frameId), bounds.x, bounds.y, bounds.width, bounds.height)
                val canvasId = Native.getComponentID(canvas)
                if (canvasId != 0L) {
                    x11Bounds.XMoveResizeWindow(display, X11.Window(canvasId), 0, 0, bounds.width, bounds.height)
                }
                X11.INSTANCE.XFlush(display)
            }
        }
    }

    private fun activateEmbedded(window: java.awt.Window) {
        runCatching {
            window.javaClass.getMethod("synthesizeWindowActivation", java.lang.Boolean.TYPE).invoke(window, true)
        }
    }

    private fun embeddedFrame(parent: Long): Frame {
        val type = when {
            isWindows -> "sun.awt.windows.WEmbeddedFrame"
            isLinux -> "sun.awt.X11.XEmbeddedFrame"
            isMac -> "sun.lwawt.macosx.CViewEmbeddedFrame"
            else -> error("No desktop embedding on $osName")
        }
        val frame = Class.forName(type).asSubclass(Frame::class.java)
        return frame.getConstructor(java.lang.Long.TYPE).newInstance(parent)
    }

    private interface X11Bounds : com.sun.jna.Library {
        fun XMoveResizeWindow(display: X11.Display, w: X11.Window, x: Int, y: Int, width: Int, height: Int): Int
    }

    private companion object {
        val osName: String = System.getProperty("os.name").orEmpty()
        val isWindows: Boolean = osName.startsWith("Windows")
        val isLinux: Boolean = osName.startsWith("Linux")
        val isMac: Boolean = osName.startsWith("Mac")
        val x11Bounds: X11Bounds by lazy { Native.load("X11", X11Bounds::class.java) }
    }
}
