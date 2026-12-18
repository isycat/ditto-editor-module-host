package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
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
    private var closed = false

    /** Call on the AWT thread. Hiding a tab retains its document and composition. */
    fun place(bounds: EditorBounds?) {
        check(EventQueue.isDispatchThread())
        check(!closed)
        if (bounds == null) {
            scene?.window?.isVisible = false
            return
        }
        if (parent != bounds.parent) {
            scene?.close()
            scene = null
            val frame = embeddedFrame(bounds.parent)
            try {
                scene = SceneWindow(frame, content = content)
                parent = bounds.parent
            } catch (failure: Throwable) {
                frame.dispose()
                throw failure
            }
        }
        val view = checkNotNull(scene)
        val scale = view.window.graphicsConfiguration.defaultTransform.scaleX
        fun logical(value: Int) = (value / scale).roundToInt()
        val at = Rectangle(logical(bounds.x), logical(bounds.y),
            logical(bounds.width).coerceAtLeast(1), logical(bounds.height).coerceAtLeast(1))
        if (!view.shown) view.show(at) else {
            if (view.window.bounds != at) view.window.bounds = at
            if (!view.window.isVisible) view.window.isVisible = true
        }
        view.window.validate()
    }

    /** The embedded frame handles its own keyboard, pointer, clipboard and text input. */
    fun focus() {
        check(EventQueue.isDispatchThread())
        scene?.canvas?.requestFocusInWindow()
    }

    internal val window get() = scene

    override fun close() {
        check(EventQueue.isDispatchThread())
        if (!closed) {
            closed = true
            scene?.close()
            scene = null
        }
    }

    private fun embeddedFrame(parent: Long): Frame {
        val name = System.getProperty("os.name").orEmpty()
        val type = when {
            name.startsWith("Windows") -> "sun.awt.windows.WEmbeddedFrame"
            name.startsWith("Linux") -> "sun.awt.X11.XEmbeddedFrame"
            name.startsWith("Mac") -> "sun.lwawt.macosx.CViewEmbeddedFrame"
            else -> error("No desktop embedding on $name")
        }
        val frame = Class.forName(type).asSubclass(Frame::class.java)
        return frame.getConstructor(java.lang.Long.TYPE).newInstance(parent)
    }
}
