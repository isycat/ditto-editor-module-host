package androidx.compose.ui.input.key

private const val STANDARD = 1
private const val LEFT = 2
private const val RIGHT = 3
private const val NUMPAD = 4

/**
 * The key a Win32 key message names by its virtual-key code, its scan code and whether it is an extended key (the
 * message's lParam bits 16 to 23 and 24), as the JVM's desktop numbers it (java.awt.event.KeyEvent's codes and
 * locations, Key.desktopNative.kt), so code reads the same keys on every desktop.
 */
internal fun keyOfVirtualKey(vk: Int, scanCode: Int, extended: Boolean): Key {
    when (vk) {
        in 0x41..0x5a, in 0x30..0x39 -> return Key(vk)
        in 0x70..0x7b -> return Key(vk) // F1..F12
        in 0x7c..0x87 -> return Key(0xf000 + vk - 0x7c) // F13..F24
        in 0x60..0x69 -> return Key(vk, NUMPAD) // numpad digits
        in 0x6a..0x6f -> return Key(vk, NUMPAD) // * + separator - . /
        // Without Num Lock the numpad's keys send the navigation keys' codes; the keys beside them are extended.
        0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28 -> return Key(vk, if (extended) STANDARD else NUMPAD)
        0x2d -> return Key(0x9b, if (extended) STANDARD else NUMPAD) // Insert
        0x2e -> return Key(0x7f, if (extended) STANDARD else NUMPAD) // Delete
        0x0c -> return Key(0x0c, NUMPAD) // Clear (numpad 5 without Num Lock)
        0x0d -> return Key(0x0a, if (extended) NUMPAD else STANDARD) // Enter
        // Shift's two keys differ by scan code alone; Control's and Alt's right ones are extended.
        0x10 -> return Key(0x10, if (scanCode == RIGHT_SHIFT_SCAN_CODE) RIGHT else LEFT)
        0x11 -> return Key(0x11, if (extended) RIGHT else LEFT)
        0x12 -> return Key(0x12, if (extended) RIGHT else LEFT)
    }
    val (code, location) = VIRTUAL_KEYS[vk] ?: return Key.Unknown
    return Key(code, location)
}

/** Right Shift's scan code, on every keyboard Windows knows. */
private const val RIGHT_SHIFT_SCAN_CODE = 0x36

private val VIRTUAL_KEYS: Map<Int, Pair<Int, Int>> = mapOf(
    0x08 to (0x08 to STANDARD), // Backspace
    0x09 to (0x09 to STANDARD), // Tab
    0x13 to (0x13 to STANDARD), // Pause
    0x14 to (0x14 to STANDARD), // Caps Lock
    0x1b to (0x1b to STANDARD), // Escape
    0x20 to (0x20 to STANDARD), // Space
    0x2c to (0x9a to STANDARD), // Print Screen
    0x5b to (0x20c to LEFT), 0x5c to (0x20c to RIGHT), // Windows
    0x5d to (0x20d to STANDARD), // Applications (context menu)
    0x90 to (0x90 to NUMPAD), // Num Lock
    0x91 to (0x91 to STANDARD), // Scroll Lock
    0xba to (0x3b to STANDARD), // ; (OEM 1 on a US keyboard)
    0xbb to (0x3d to STANDARD), // =
    0xbc to (0x2c to STANDARD), // ,
    0xbd to (0x2d to STANDARD), // -
    0xbe to (0x2e to STANDARD), // .
    0xbf to (0x2f to STANDARD), // / (OEM 2)
    0xc0 to (0xc0 to STANDARD), // ` (OEM 3)
    0xdb to (0x5b to STANDARD), // [ (OEM 4)
    0xdc to (0x5c to STANDARD), // \ (OEM 5)
    0xdd to (0x5d to STANDARD), // ] (OEM 6)
    0xde to (0xde to STANDARD), // ' (OEM 7)
)
