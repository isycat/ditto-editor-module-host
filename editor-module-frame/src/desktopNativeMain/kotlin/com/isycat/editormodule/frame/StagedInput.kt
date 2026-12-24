package com.isycat.editormodule.frame

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * A hand that is nobody's, on one of a native program's windows: what a check of the program's own drives it by
 * ([OwnWindow.stagedInput], [WindowBeside.stagedInput]). What it does goes to that window's content alone, hidden or
 * not, in front or not. The system's own pointer and keyboard are never moved, held, pressed or read for it.
 *
 * From the first one asked for until the program's window closes, the program has this hand's pointer in place of the
 * system's: a view that holds the pointer (`LocalWindowPointer`) holds and hears of this one's, a tab goes where this
 * one drags it, the window that this one pressed last is the one in use, and none is moved by its title bar. It is one
 * hand over all the windows: a button pressed on one keeps its moves until let go, on whichever window they are told.
 *
 * Places are in the pixels of the window's content, as [ShownText.bounds] are. What is told is done in turn on the main
 * thread, a moment later, between two frames; any thread may tell it. Of a window that closed, nothing is done.
 *
 * It does not reach what the system draws or runs itself: its title bars and own dialogs, and the windows of embedded
 * views. What the program does by it is real: Ctrl+C takes the system's clipboard.
 * A window on the screen still hears the person's own pointer and keys.
 */
class StagedInput internal constructor(private val window: () -> StagedWindow?) {
    private fun tell(what: (StagedWindow) -> Unit) {
        // An error in what the content does by it ends the program, as by the person's own hand.
        val ends = CoroutineExceptionHandler { _, failure -> InterfaceFailure.ended(failure) }
        CoroutineScope(NativeDesktop.mainThread + ends).launch { window()?.let(what) }
    }

    init {
        CoroutineScope(NativeDesktop.mainThread).launch { StagedHand.stage() }
    }

    /** Moves the pointer to [to], which may lie outside the window. A view that holds the pointer hears how far it went from where it was. */
    fun move(to: Offset) = tell { StagedHand.move(it, to) }

    /** Presses [button] at [at], the pointer going there first. */
    fun press(at: Offset, button: PointerButton = PointerButton.Primary) = tell { StagedHand.press(it, at, button) }

    /** Lets go of [button] at [at], the pointer going there first. */
    fun release(at: Offset, button: PointerButton = PointerButton.Primary) = tell { StagedHand.release(it, at, button) }

    /** Presses [button] at [at] and lets go of it. */
    fun click(at: Offset, button: PointerButton = PointerButton.Primary) {
        press(at, button)
        release(at, button)
    }

    /** Turns the wheel over [at] by [steps]: positive is down, and right. */
    fun wheel(at: Offset, steps: Offset) = tell { StagedHand.wheel(it, at, steps) }

    /**
     * Presses [key], or lets go of it. A key held down as Ctrl, Shift, Alt or Meta counts with what comes after, the
     * pointer's presses too, until let go of. [character] is what the press types, "" for nothing, whatever the keyboard's layout.
     */
    fun key(key: Key, down: Boolean, character: String = "") = tell { StagedHand.key(it, key, down, character.codePoints().firstOrNull() ?: 0) }

    /** Types [text], character by character, as an input method gives it: no keys are pressed for it. */
    fun type(text: String) = tell { window ->
        for (character in text.codePoints()) {
            StagedHand.key(window, Key.Unknown, down = true, character)
            StagedHand.key(window, Key.Unknown, down = false, 0)
        }
    }
}

private fun String.codePoints(): List<Int> = buildList {
    var at = 0
    while (at < length) {
        val high = this@codePoints[at++]
        val low = this@codePoints.getOrNull(at)
        if (high.isHighSurrogate() && low?.isLowSurrogate() == true) {
            add(0x10000 + ((high.code - 0xd800) shl 10) + (low.code - 0xdc00))
            at++
        } else {
            add(high.code)
        }
    }
}
