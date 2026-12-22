package toolkit.ui.host

import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import java.awt.Canvas
import java.awt.EventQueue
import java.awt.event.MouseEvent

/** What a system says of its pen, in the order it said it. */
internal sealed interface PenMessage {
    /** The pen was read; [keys] are the keyboard's modifiers where the system tells them with the pen. */
    class Read(val readings: List<PenReading>, val keys: PointerKeyboardModifiers? = null) : PenMessage

    /** The pen left the window or the tablet's reach. */
    data object Left : PenMessage

    /** The system took the pen's touch from the window. */
    data object Lost : PenMessage
}

/**
 * A pen tablet's readings over one canvas, below what AWT offers, whose mouse events carry no pressure: each system's is
 * one implementation, Windows Ink's ([Win32Pens]), XInput 2's ([X11Pens]) and AppKit's ([MacPens]). What the pen does
 * comes to the function [open] is given, on AWT's event thread; every system also makes the mouse do as the pen does,
 * and those copies are told apart by [copied]. A mouse is never read here.
 */
internal interface PenReader : AutoCloseable {
    /**
     * Null where [e] is a mouse's own; else [e] is the system's copy of what a pen did, and is no news but for what is
     * returned: what the pen did, where the system's order of events is known only by its copies. On AWT's event thread.
     */
    fun copied(e: MouseEvent): List<PenMessage>?

    companion object {
        /** The pens over [canvas], which has its native window, told to [arrived]; null where the system offers none. */
        fun open(canvas: Canvas, arrived: (List<PenMessage>) -> Unit): PenReader? = runCatching {
            val os = System.getProperty("os.name").orEmpty()
            when {
                os.startsWith("Windows") -> Win32Pens.open(canvas, arrived)
                os.startsWith("Linux") -> X11Pens.open(canvas, arrived)
                os.startsWith("Mac") -> MacPens.open(canvas)
                else -> null
            }
        }.getOrNull()
    }
}

/**
 * Hands what the system's thread says of a pen to AWT's event thread: all that came since the last time at once, so a
 * tablet read a thousand times a second runs the interface no oftener than it can keep up.
 */
internal class PenMessages(private val arrived: (List<PenMessage>) -> Unit) {
    private var waiting = ArrayList<PenMessage>()

    @Volatile
    private var closed = false

    /** From any thread. */
    fun add(message: PenMessage) {
        if (closed) return
        val first = synchronized(this) {
            waiting += message
            waiting.size == 1
        }
        if (first) EventQueue.invokeLater(::hand)
    }

    private fun hand() {
        val said = synchronized(this) { waiting.also { waiting = ArrayList() } }
        if (said.isNotEmpty() && !closed) arrived(joined(said))
    }

    fun close() {
        closed = true
    }

    companion object {
        /** [said] with the readings that came one after another in one, so they make one move. */
        fun joined(said: List<PenMessage>): List<PenMessage> {
            if (said.size == 1) return said
            val out = ArrayList<PenMessage>()
            var run = ArrayList<PenReading>()
            var keys: PointerKeyboardModifiers? = null
            fun end() {
                if (run.isNotEmpty()) out += PenMessage.Read(run, keys)
                run = ArrayList()
            }
            for (message in said) {
                if (message is PenMessage.Read) {
                    if (message.keys != keys) end()
                    keys = message.keys
                    run += message.readings
                } else {
                    end()
                    out += message
                }
            }
            end()
            return out
        }
    }
}
