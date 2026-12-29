@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.window.NativeWindow
import androidx.compose.ui.window.letGoOfPointer
import com.isycat.editormodule.frame.x11.toolkit_x11_frame
import com.isycat.editormodule.frame.x11.toolkit_x11_frame_close
import com.isycat.editormodule.frame.x11.toolkit_x11_frame_do
import com.isycat.editormodule.frame.x11.toolkit_x11_frame_open
import com.isycat.editormodule.frame.x11.toolkit_x11_frame_supported
import com.isycat.editormodule.frame.x11.toolkit_x11_made
import com.isycat.editormodule.frame.x11.toolkit_x11_scale
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.staticCFunction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import toolkit.ui.WindowControls
import kotlin.math.roundToInt

/**
 * A window without its window manager's frame, its tab bar standing in the title bar's place, as the JVM host's windows on
 * Linux (toolkit.ui.host.X11Frame): the window manager still moves it as the bar is dragged and resizes it from its edges,
 * snapping and tiling included, and minimises and maximises it (x11Frame.def). On the main thread.
 */
@OptIn(InternalComposeUiApi::class)
internal class X11TitleBar private constructor(private val window: NativeWindow) : WindowControls {
    private val id = window.id
    private var frame: CPointer<toolkit_x11_frame>? = null

    /** Whether the frame is off: the system's stands on a window only [of]. */
    val own: Boolean get() = frame != null

    override var maximised: Boolean by mutableStateOf(false)
        private set

    override fun minimise() = ask('m')

    override fun toggleMaximised() = ask('t')

    override fun move() {
        if (!own || !window.isOpen) return
        window.letGoOfPointer()
        ask('d')
    }

    private fun ask(what: Char) {
        frame?.let { toolkit_x11_frame_do(it, what.code.toByte()) }
    }

    /** Takes the frame off, [new] being a window made just now, which the server may not know; whether it is off. */
    fun takeOff(new: Boolean = false): Boolean {
        if (own) return true
        val scale = toolkit_x11_scale()
        if (!window.isOpen || new && toolkit_x11_made(window.id) == 0) return false
        frame = toolkit_x11_frame_open(window.id, (EDGE * scale).roundToInt(), (CORNER * scale).roundToInt(), staticCFunction(::heard))
        if (own) bars[id] = this
        return own
    }

    /** Gives the window its frame back. */
    fun giveBack() = end(giveBack = true)

    /** The window is about to close. */
    fun closing() {
        end(giveBack = false)
        bars.remove(id)
    }

    private fun end(giveBack: Boolean) {
        val had = frame ?: return
        frame = null
        maximised = false
        toolkit_x11_frame_close(had, if (giveBack) 1 else 0, if (LinuxSystemEnd.displayLost) 1 else 0)
    }

    companion object {
        /** How deep the edges are, and how long their corners, at 100%: as the JVM host's. */
        private const val EDGE = 5
        private const val CORNER = 12

        /** Whether the window manager moves and resizes windows for programs, as every desktop's does; without one a window keeps the frame it has. */
        val supported: Boolean get() = toolkit_x11_frame_supported() != 0

        private val bars = HashMap<ULong, X11TitleBar>()

        /** [window]'s, its frame still on until [takeOff]; null where the window manager can't do without. */
        fun of(window: NativeWindow): X11TitleBar? = if (!supported || !window.isOpen) null else bars.getOrPut(window.id) { X11TitleBar(window) }

        fun changed(window: ULong, maximised: Boolean) {
            CoroutineScope(NativeDesktop.mainThread).launch { bars[window]?.maximised = maximised }
        }
    }
}

/** On the frame's own thread. */
private fun heard(window: ULong, maximised: Int) = X11TitleBar.changed(window, maximised != 0)
