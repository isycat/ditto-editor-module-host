package com.isycat.editormodule.frame

import androidx.compose.ui.unit.IntOffset

/** The mouse and the pointer of a test's own screen ([mayOpenWindows]), as the system has them, in the desktop's units. */
internal expect object TestMouse {
    /** Moves the mouse itself, as a hand does. */
    fun move(dx: Int, dy: Int)

    /** Presses or lets go of its right button. */
    fun right(down: Boolean)

    /** Presses or lets go of its left button. */
    fun left(down: Boolean)

    /** Moves the pointer to a place, as a hand does with the left button held. */
    fun drag(to: IntOffset)

    /** Puts the pointer somewhere, the mouse staying. */
    fun put(at: IntOffset)

    fun pointer(): IntOffset

    /** Whether the pointer shows the arrows of an edge dragged sideways, or up and down; null where the system does not say. */
    fun sizes(): PointerSizes?

    /** Puts the program's window over all others, which would take the mouse; says what lay over it [at] a place on the screen, or null. */
    fun overOthers(at: IntOffset): String?

    /** Whether the pointer is seen; null where the system does not say. */
    fun seen(): Boolean?

    /** Gives the keyboard to another program's window; false where a test cannot. */
    fun keyboardAway(): Boolean
}

/** What the pointer's shape says ([TestMouse.sizes]). */
internal enum class PointerSizes { ACROSS, UP_DOWN, OTHER }
