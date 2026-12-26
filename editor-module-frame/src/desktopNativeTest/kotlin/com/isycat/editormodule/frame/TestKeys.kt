package com.isycat.editormodule.frame

/** The keyboard of a test's own screen ([mayOpenWindows]): each key goes down and up as a hand's does, to whichever window has the keyboard. */
internal expect object TestKeys {
    fun alt(down: Boolean)

    fun shift(down: Boolean)

    fun q(down: Boolean)

    /** AltGr; false where the keyboard has none. */
    fun altGraph(down: Boolean): Boolean

    /** Turns the wheel one step towards the hand. */
    fun wheel()

    /** Whether the mouse with Alt held is the program's, not a window manager's, whose it is to move windows and turn desktops. */
    val mouseWithAlt: Boolean

    /** Takes the keyboard as a window manager does for Alt+Tab, the window in use staying so, or gives it back; false where the system has no such thing. */
    fun grab(on: Boolean): Boolean

    /** Gives the keyboard to a window that is not the program's interface; false where a test cannot. */
    fun away(): Boolean
}
