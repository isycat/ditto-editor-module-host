package toolkit.ui.host

import toolkit.lwjgl.NativeFunction.Type
import java.awt.event.KeyEvent

/**
 * macOS's held chords ([SystemKeys]): its system shortcuts as Keyboard settings keep them, the symbolic hot keys of
 * com.apple.symbolichotkeys (read through NSUserDefaults), each `[character, key code, modifiers]` and whether it is on;
 * those never changed are not written there and hold as macOS ships them (Spotlight on Cmd+Space, the screenshots on
 * Cmd+Shift+3, 4 and 5). Chords with the Control key, which the toolkit never binds on a Mac (its Ctrl is Cmd), are left
 * out.
 */
internal object MacKeys : SystemKeys {
    override fun held(chords: Collection<SystemChord>): Map<SystemChord, String> {
        val keys = runCatching { shortcuts() }.getOrDefault(emptyMap())
        return chords.mapNotNull { chord -> keys[chord]?.let { chord to it } }.toMap()
    }

    private fun shortcuts(): Map<SystemChord, String> = Objc.pool {
        val defaults = Objc.obj(Objc.obj(Objc.cls("NSUserDefaults"), "alloc"), "initWithSuiteName:", Objc.id(Objc.string("com.apple.symbolichotkeys")))
        try {
            val all = Objc.obj(defaults, "dictionaryForKey:", Objc.id(Objc.string("AppleSymbolicHotKeys")))
            val found = HashMap<SystemChord, String>()
            val written = HashSet<Int>()
            if (all != 0L) {
                val ids = Objc.obj(all, "allKeys")
                for (index in 0 until Objc.integer(ids, "count")) {
                    val name = Objc.obj(ids, "objectAtIndex:", Objc.long(index))
                    val id = Objc.integer(name, "integerValue").toInt()
                    val entry = Objc.obj(all, "objectForKey:", Objc.id(name))
                    val enabled = Objc.obj(entry, "objectForKey:", Objc.id(Objc.string("enabled")))
                    if (enabled == 0L || Objc.send(Type.BYTE, enabled, "boolValue") == 0L) {
                        written += id
                        continue
                    }
                    // One switched on with no keys written keeps those it shipped with.
                    val parameters = Objc.obj(Objc.obj(entry, "objectForKey:", Objc.id(Objc.string("value"))), "objectForKey:", Objc.id(Objc.string("parameters")))
                    if (parameters == 0L || Objc.integer(parameters, "count") < 3) continue
                    written += id
                    fun parameter(at: Long) = Objc.integer(Objc.obj(parameters, "objectAtIndex:", Objc.long(at)), "integerValue")
                    chordOf(parameter(1).toInt(), parameter(2))?.let { found.putIfAbsent(it, USES[id] ?: "a system shortcut") }
                }
            }
            for ((id, chord) in SHIPPED) if (id !in written) found.putIfAbsent(chord, USES.getValue(id))
            found
        } finally {
            Objc.release(defaults)
        }
    }

    /** The chord of a hot key's macOS [code] and [modifiers] (NSEvent's flags); null for one with Control, or a key the toolkit does not bind. */
    internal fun chordOf(code: Int, modifiers: Long): SystemChord? {
        if (modifiers and CONTROL != 0L) return null
        val key = KEYS[code] ?: return null
        return SystemChord(key, control = modifiers and COMMAND != 0L, shift = modifiers and SHIFT != 0L, alt = modifiers and OPTION != 0L)
    }

    private const val SHIFT = 0x20000L
    private const val CONTROL = 0x40000L
    private const val OPTION = 0x80000L
    private const val COMMAND = 0x100000L

    /** AWT's keys by macOS's key codes (kVK_*): the ANSI keyboard's characters by position, then the named keys. */
    private val KEYS: Map<Int, Int> = buildMap {
        "asdfhgzxcv\u0000bqweryt123465=97-80]ou[ip\u0000lj'k;\\,/nm.".forEachIndexed { code, char ->
            if (char != '\u0000') put(code, KeyEvent.getExtendedKeyCodeForChar(char.code))
        }
        put(36, KeyEvent.VK_ENTER)
        put(48, KeyEvent.VK_TAB)
        put(49, KeyEvent.VK_SPACE)
        put(50, KeyEvent.VK_BACK_QUOTE)
        put(51, KeyEvent.VK_BACK_SPACE)
        put(53, KeyEvent.VK_ESCAPE)
        listOf(122, 120, 99, 118, 96, 97, 98, 100, 101, 109, 103, 111).forEachIndexed { n, code -> put(code, KeyEvent.VK_F1 + n) }
        put(123, KeyEvent.VK_LEFT)
        put(124, KeyEvent.VK_RIGHT)
        put(125, KeyEvent.VK_DOWN)
        put(126, KeyEvent.VK_UP)
    }

    /** What the symbolic hot keys a program might bind do, by id. */
    private val USES = mapOf(
        28 to "a screenshot",
        30 to "a screenshot of an area",
        184 to "the screenshot tools",
        64 to "Spotlight",
        65 to "Finder's search",
    )

    /** Those macOS holds from the start, until changed. */
    private val SHIPPED = mapOf(
        28 to SystemChord(KeyEvent.VK_3, control = true, shift = true),
        30 to SystemChord(KeyEvent.VK_4, control = true, shift = true),
        184 to SystemChord(KeyEvent.VK_5, control = true, shift = true),
        64 to SystemChord(KeyEvent.VK_SPACE, control = true),
        65 to SystemChord(KeyEvent.VK_SPACE, control = true, alt = true),
    )
}
