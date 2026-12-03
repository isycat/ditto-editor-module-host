package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.windows.WindowsLibrary
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.UINT
import java.awt.event.KeyEvent

/**
 * Windows' held chords ([SystemKeys]): the input methods' own keys, which the system's input method manager takes
 * before any window hears them (ImmGetHotKey, in imm32), such as Ctrl+Space where a Chinese input method switches
 * between its language and none with it. Alt+Space, the window menu's, is not held: a window keeps the menu
 * shut while Alt+Space runs a command ([toolkit.ui.CustomTitleBar.keepsWindowMenuKey]).
 */
internal object Win32Keys : SystemKeys {
    override fun held(chords: Collection<SystemChord>): Map<SystemChord, String> {
        val imm = runCatching { LwjglSetup.ensure(); WindowsLibrary("imm32").getFunctionAddress("ImmGetHotKey") }.getOrNull()?.takeIf { it != 0L }
            ?: return emptyMap()
        val get = NativeFunction(imm, INT, UINT, POINTER, POINTER, POINTER)
        val languages = languages()
        val keys = HashMap<SystemChord, String>()
        MemoryStack.stackPush().use { stack ->
            val modifiers = stack.mallocInt(1)
            val key = stack.mallocInt(1)
            val layout = stack.mallocPointer(1)
            for ((id, use) in HOT_KEYS) {
                // Windows keeps every input method's hot keys, an English system's too; they act only where one of
                // the language they are for is installed.
                if (languageOf(id) !in languages) continue
                val found = get.call(id.toLong(), MemoryUtil.memAddress(modifiers), MemoryUtil.memAddress(key), MemoryUtil.memAddress(layout)) != 0L
                if (!found) continue
                chordOf(modifiers.get(0), key.get(0))?.let { keys.putIfAbsent(it, use) }
            }
        }
        return chords.mapNotNull { chord -> keys[chord]?.let { chord to it } }.toMap()
    }

    /**
     * The chord of an input method's hot key, [modifiers] as RegisterHotKey's (MOD_ALT 1, MOD_CONTROL 2, MOD_SHIFT 4,
     * either side's or on release alike) and [key] a virtual key; null for one held with any modifiers, or a key whose
     * Windows code is not AWT's.
     */
    internal fun chordOf(modifiers: Int, key: Int): SystemChord? {
        if (modifiers and MOD_IGNORE_ALL_MODIFIER != 0) return null
        val shared = key == KeyEvent.VK_SPACE || key in KeyEvent.VK_0..KeyEvent.VK_9 || key in KeyEvent.VK_A..KeyEvent.VK_Z || key in KeyEvent.VK_F1..KeyEvent.VK_F12
        if (!shared) return null
        return SystemChord(key, control = modifiers and 2 != 0, shift = modifiers and 4 != 0, alt = modifiers and 1 != 0)
    }

    private const val MOD_IGNORE_ALL_MODIFIER = 0x400

    /** The primary languages of the keyboard layouts installed (GetKeyboardLayoutList), each a layout's LANGID's low 10 bits. */
    private fun languages(): Set<Int> {
        val list = NativeFunction(org.lwjgl.system.windows.User32.getLibrary().getFunctionAddress("GetKeyboardLayoutList"), INT, INT, POINTER)
        val count = list.call(0L, 0L).toInt().coerceAtLeast(0)
        if (count == 0) return emptySet()
        return MemoryStack.stackPush().use { stack ->
            val layouts = stack.mallocPointer(count)
            val got = list.call(count.toLong(), MemoryUtil.memAddress(layouts)).toInt()
            (0 until got).mapTo(HashSet()) { (layouts.get(it) and 0x3FF).toInt() }
        }
    }

    /** The primary language a hot key [id] is for: Chinese (0x04) for IME_CHOTKEY_* and IME_THOTKEY_*, Japanese (0x11), Korean (0x12). */
    internal fun languageOf(id: Int): Int = when (id) {
        in 0x30..0x4F -> 0x11
        in 0x50..0x6F -> 0x12
        else -> 0x04
    }

    /** The input methods' hot keys (IME_CHOTKEY_*, IME_JHOTKEY_*, IME_KHOTKEY_*, IME_THOTKEY_*), each with what it does. */
    private val HOT_KEYS = listOf(
        0x10 to "switching the input method on and off",
        0x11 to "the input method's full and half width",
        0x12 to "the input method's punctuation",
        0x30 to "switching the input method on and off",
        0x50 to "the input method's full and half width",
        0x51 to "the input method's Hanja",
        0x52 to "the input method's English",
        0x70 to "switching the input method on and off",
        0x71 to "the input method's full and half width",
        0x72 to "the input method's punctuation",
    )
}
