package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import toolkit.ui.LocalTabWindowPlace
import toolkit.ui.RootOnScreen
import toolkit.ui.TabWindowPlace
import androidx.compose.ui.unit.IntRect
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import toolkit.ui.LocalWindowPointer
import toolkit.ui.PointerHold
import toolkit.ui.WindowPointer
import kotlin.math.roundToInt

/** A window's pointer as its system holds it. On the main thread. */
internal interface SystemPointer {
    /** As [WindowPointer.contentOnScreen]. */
    fun contentOnScreen(window: Long): IntRect?

    /** Where the pointer is on the screen, in the screen's units; null where the system does not say. */
    fun pointer(): IntOffset?

    /** How many of the interface's pixels in [window] make one of the screen's units. */
    fun pixels(window: Long): Double

    /** Holds the pointer in [window], resting [at] a place of its content, telling [hold] of the mouse and of the window losing it; null where it cannot. */
    fun hold(window: Long, at: Offset?, hold: SystemHold): (() -> Unit)?
}

/** This system's: [window] is what its [LocalEditorParent] gives, an X11 window, an HWND or an NSView. */
internal expect val systemPointer: SystemPointer

/** What the program's views and tabs know of the pointer: the system's, or the staged hand's where that drives the program. */
private val windowPointer: SystemPointer get() = if (StagedHand.on) StagedHand.Pointer else systemPointer

/** One holding of the pointer: what its system tells of it, on any thread, brought to the main one. */
internal class SystemHold(private val onLetGo: () -> Unit, private val onMove: (Float, Float) -> Unit) : PointerHold {
    private val main = CoroutineScope(NativeDesktop.mainThread)
    private val lock = SynchronizedObject()
    private var dx = 0.0
    private var dy = 0.0
    private var asked = false

    /** Gives the pointer back to the system; null once done. On the main thread. */
    private var release: (() -> Unit)? = null

    override val held: Boolean get() = release != null

    fun begin(release: () -> Unit) {
        this.release = release
    }

    /** The mouse moved. What comes before the main thread is free is told as one move. */
    fun moved(x: Double, y: Double) {
        if (x == 0.0 && y == 0.0) return
        val ask = synchronized(lock) {
            dx += x
            dy += y
            !asked.also { asked = true }
        }
        if (ask) main.launch { tell() }
    }

    private fun tell() {
        val (x, y) = synchronized(lock) {
            (dx to dy).also {
                dx = 0.0
                dy = 0.0
                asked = false
            }
        }
        if (held && (x != 0.0 || y != 0.0)) onMove(x.toFloat(), y.toFloat())
    }

    override fun letGo() {
        val release = release ?: return
        this.release = null
        release()
    }

    /** The window lost the pointer: given back at once, the view told of it outside whatever the system is doing. On the main thread. */
    fun lost() {
        if (!held) return
        letGo()
        main.launch { onLetGo() }
    }
}

/** Where the pointer rests, held by a window whose content is this on the screen: [at] a place in it, in the screen's units, or where it is ([home]), or in the middle. */
internal fun IntRect.rest(at: Offset?, home: IntOffset): IntOffset = when {
    at != null -> IntOffset((left + at.x.roundToInt()).coerceIn(left, right - 1), (top + at.y.roundToInt()).coerceIn(top, bottom - 1))
    contains(home) -> home
    else -> center
}

/** The pointer of the window that [parent] gives, 0 while it has none. */
internal class NativeWindowPointer(private val parent: () -> Long) : WindowPointer {
    private var hold: SystemHold? = null

    override fun contentOnScreen(): IntRect? = parent().takeIf { it != 0L }?.let(systemPointer::contentOnScreen)

    override fun hold(at: Offset?, onLetGo: () -> Unit, onMove: (dx: Float, dy: Float) -> Unit): PointerHold? {
        val window = parent()
        if (window == 0L) return null
        end()
        val next = SystemHold(onLetGo, onMove)
        val release = windowPointer.hold(window, at, next) ?: return null
        next.begin {
            // Not kept once let go of, as the view's callbacks may keep all it showed.
            if (hold === next) hold = null
            if (last === next) last = null
            release()
        }
        hold = next
        last = next
        return next
    }

    /** The window goes, or another view takes the pointer. */
    fun end() {
        hold?.lost()
    }

    companion object {
        /** What held the pointer last, of any window. */
        private var last: SystemHold? = null

        /** Whatever view holds the pointer loses it. */
        fun letGo() {
            last?.lost()
            last = null
        }
    }
}

/** Whether the window that [parent] gives is in use, and where it lies, for a tab dragged between the program's windows. */
internal class WindowUse(private val parent: () -> Long) : TabWindowPlace {
    var inUse: Boolean by mutableStateOf(false)
        private set

    /** When it was last turned to, counted over the program's windows: the one in front of the others, as far as is known. */
    private var turn = 0

    /** The system says so: heard while no staged hand drives the program, which turns to its windows itself. */
    fun turned(to: Boolean) {
        if (!StagedHand.on) become(to)
    }

    fun become(to: Boolean) {
        inUse = to
        if (to) turn = ++turns
    }

    override fun rootOnScreen(): RootOnScreen? {
        val window = parent().takeIf { it != 0L } ?: return null
        val at = systemPointer.contentOnScreen(window) ?: return null
        return RootOnScreen(at.left.toDouble(), at.top.toDouble(), systemPointer.pixels(window))
    }

    override fun pointerOnScreen(): IntOffset? = windowPointer.pointer()

    override fun inFront(): Int = turn

    private companion object {
        var turns = 0
    }
}

/** The window a composition is in ([WindowUse]). */
internal val LocalWindowUse = staticCompositionLocalOf { WindowUse { 0L } }

/** Tells [use] whether its window, the one this is composed in, which [parent] gives, has the keyboard. */
@Composable
internal expect fun FollowsUse(use: WindowUse, parent: () -> Long)

/**
 * Has the window this is composed in, which [parent] gives, hear Shift, Ctrl, Alt and Cmd pressed by themselves, where
 * Compose's own window does not tell its content of them (macOS); nothing elsewhere.
 */
@Composable
internal expect fun TellsModifierKeys(parent: () -> Long)

/**
 * Has an Escape that nothing in the window this is composed in used, which [parent] gives, close the popup opened last,
 * where Compose's own window leaves that out (macOS); nothing elsewhere.
 */
@Composable
internal expect fun ClosesPopupsOnEscape(parent: () -> Long)

internal actual fun pointerOnScreen(): DpOffset? = windowPointer.pointer()?.let { DpOffset(it.x.dp, it.y.dp) }

/** [content] of the window that [parent] gives: what an embedded view's window goes in, its pointer, and whether it is in use. */
@Composable
internal fun OfWindow(parent: () -> Long, content: @Composable () -> Unit) {
    val pointer = remember { NativeWindowPointer(parent) }
    val use = remember { WindowUse(parent) }
    DisposableEffect(pointer) { onDispose { pointer.end() } }
    FollowsUse(use, parent)
    TellsModifierKeys(parent)
    ClosesPopupsOnEscape(parent)
    EndsWithItsFailure()
    CompositionLocalProvider(
        LocalEditorParent provides parent, LocalWindowPointer provides pointer, LocalWindowUse provides use, LocalTabWindowPlace provides use,
        LocalKeyboardHere provides remember(use) { { use.inUse } },
    ) { Staged(parent, use, content) }
}

/**
 * Ends the program with the error that ended the composition of the window this is in, as the JVM's frame does ([InterfaceFailure]). The
 * runtime only tells the hook for uncaught errors of a coroutine's, and goes on: the window would stay, answering nothing.
 */
@Composable
private fun EndsWithItsFailure() {
    val composition = rememberCompositionContext()
    remember(composition) {
        composition.effectCoroutineContext[Job]?.invokeOnCompletion { ended ->
            // Closed as its window closes, it is cancelled for no other reason.
            val failure = generateSequence(ended) { it.cause }.firstOrNull { it !is CancellationException } ?: return@invokeOnCompletion
            InterfaceFailure.ended(failure)
        }
    }
}
