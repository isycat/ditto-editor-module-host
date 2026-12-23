@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.host

import androidx.compose.ui.window.WindowGraphics
import kotlinx.cinterop.COpaquePointer
import org.jetbrains.skia.DirectContext

/** An OpenGL context as a thread has it current: with [surface], what it draws on, by the system's name for it. */
internal data class GlCurrent(val display: COpaquePointer?, val surface: ULong, val context: COpaquePointer?)

/** What is current on this thread; its context null where none is. */
internal expect fun currentGl(): GlCurrent

/** Makes [to] this thread's, or none where its context is null; whether the system did. */
internal expect fun makeCurrent(to: GlCurrent): Boolean

/**
 * The OpenGL context of one window, whose names (textures, semaphores) mean other objects in another window's: what was
 * made in it is let go of in it ([free]). On the main thread.
 */
internal class WindowGl private constructor(private val skia: DirectContext, private val current: GlCurrent) {
    /**
     * Runs [action], which lets go of what was made in this context, with it current: as the frame of this window drawing now ends,
     * else at once, as when the window closes with what it shows, or what it shows goes between two frames. The next
     * frame may be another window's, and this one's may never come.
     */
    fun free(action: () -> Unit) {
        if (WindowGraphics.context === skia) return WindowGraphics.afterFrame(action)
        val before = currentGl()
        // Its window closed already, and what was made in it with that.
        if (!makeCurrent(current)) return
        try {
            action()
        } finally {
            makeCurrent(before)
        }
    }

    companion object {
        /** The window's that draws its frame now; null outside a frame, and in one the CPU draws. */
        fun drawing(): WindowGl? = WindowGraphics.context?.let { WindowGl(it, currentGl()) }
    }
}
