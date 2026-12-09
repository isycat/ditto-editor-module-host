package androidx.compose.ui.input.key

private const val STANDARD = 1
private const val LEFT = 2
private const val RIGHT = 3
private const val NUMPAD = 4

/**
 * The key an X11 key event names by its unshifted keysym (XLookupKeysym, index 0), as the JVM's desktop numbers it
 * (java.awt.event.KeyEvent's codes and locations, Key.desktopNative.kt), so code reads the same keys on both.
 */
internal fun keyOfKeysym(keysym: Long): Key {
    val s = keysym.toInt()
    when (s) {
        in 0x61..0x7a -> return Key(s - 0x61 + 0x41)
        in 0x41..0x5a, in 0x30..0x39 -> return Key(s)
        in 0xffbe..0xffc9 -> return Key(0x70 + s - 0xffbe) // F1..F12
        in 0xffca..0xffd5 -> return Key(0xf000 + s - 0xffca) // F13..F24
        in 0xffb0..0xffb9 -> return Key(0x60 + s - 0xffb0, NUMPAD)
    }
    val (code, location) = KEYSYMS[s] ?: return Key.Unknown
    return Key(code, location)
}

private val KEYSYMS: Map<Int, Pair<Int, Int>> = mapOf(
    0xff08 to (0x08 to STANDARD), // BackSpace
    0xff09 to (0x09 to STANDARD), // Tab
    0xfe20 to (0x09 to STANDARD), // ISO_Left_Tab (Shift+Tab)
    0xff0d to (0x0a to STANDARD), // Return
    0xff1b to (0x1b to STANDARD), // Escape
    0xffff to (0x7f to STANDARD), // Delete
    0xff50 to (0x24 to STANDARD), // Home
    0xff51 to (0x25 to STANDARD), // Left
    0xff52 to (0x26 to STANDARD), // Up
    0xff53 to (0x27 to STANDARD), // Right
    0xff54 to (0x28 to STANDARD), // Down
    0xff55 to (0x21 to STANDARD), // Prior
    0xff56 to (0x22 to STANDARD), // Next
    0xff57 to (0x23 to STANDARD), // End
    0xff63 to (0x9b to STANDARD), // Insert
    0xff67 to (0x20d to STANDARD), // Menu
    0xff61 to (0x9a to STANDARD), // Print
    0xff13 to (0x13 to STANDARD), // Pause
    0xff14 to (0x91 to STANDARD), // Scroll_Lock
    0xff7f to (0x90 to NUMPAD), // Num_Lock
    0xffe5 to (0x14 to STANDARD), // Caps_Lock
    0xffe1 to (0x10 to LEFT), 0xffe2 to (0x10 to RIGHT), // Shift
    0xffe3 to (0x11 to LEFT), 0xffe4 to (0x11 to RIGHT), // Control
    0xffe9 to (0x12 to LEFT), 0xffea to (0x12 to RIGHT), // Alt
    0xfe03 to (0xff7e to RIGHT), // ISO_Level3_Shift (AltGr)
    0xffeb to (0x20c to LEFT), 0xffec to (0x20c to RIGHT), // Super
    0xffe7 to (0x9d to LEFT), 0xffe8 to (0x9d to RIGHT), // Meta
    0x20 to (0x20 to STANDARD), // space
    0x2d to (0x2d to STANDARD), // minus
    0x3d to (0x3d to STANDARD), // equal
    0x5b to (0x5b to STANDARD), // bracketleft
    0x5d to (0x5d to STANDARD), // bracketright
    0x5c to (0x5c to STANDARD), // backslash
    0x3b to (0x3b to STANDARD), // semicolon
    0x27 to (0xde to STANDARD), // apostrophe
    0x60 to (0xc0 to STANDARD), // grave
    0x2c to (0x2c to STANDARD), // comma
    0x2e to (0x2e to STANDARD), // period
    0x2f to (0x2f to STANDARD), // slash
    0xffaa to (0x6a to NUMPAD), 0xffab to (0x6b to NUMPAD), 0xffad to (0x6d to NUMPAD),
    0xffae to (0x6e to NUMPAD), 0xffaf to (0x6f to NUMPAD), 0xff8d to (0x0a to NUMPAD),
    0xff95 to (0x24 to NUMPAD), 0xff96 to (0x25 to NUMPAD), 0xff97 to (0x26 to NUMPAD), 0xff98 to (0x27 to NUMPAD),
    0xff99 to (0x28 to NUMPAD), 0xff9a to (0x21 to NUMPAD), 0xff9b to (0x22 to NUMPAD), 0xff9c to (0x23 to NUMPAD),
    0xff9e to (0x9b to NUMPAD), 0xff9f to (0x7f to NUMPAD),
)
