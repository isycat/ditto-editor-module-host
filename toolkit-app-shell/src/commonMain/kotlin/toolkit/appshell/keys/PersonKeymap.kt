package toolkit.appshell.keys

import toolkit.files.Preferences

/** The keymap of the person using a program: one file, `keymap`, in the preferences every program shares. */
object PersonKeymap {
    /** The key of the keymap file in the shared preferences ([Preferences.shared]). */
    const val KEY = "keymap"

    /**
     * The program's [commands], bound as the person chose in [store]'s keymap file and kept there as they change; with
     * no store, as in tests, the defaults for the session. With a store, the chords the system keeps on this machine are
     * asked off the interface's thread ([Keymap.learnHeld]), and Windows' window menu stays shut on Alt+Space while
     * Alt+Space runs one of the commands, as quick search's.
     */
    fun <C : KeyCommand> of(commands: List<C>, scopes: List<KeyScope>, store: Preferences?, presets: List<KeyPreset> = emptyList(), standard: Map<String, List<KeyChord>> = emptyMap()): Keymap<C> {
        val keymap = Keymap(commands, { store?.read(KEY) }, { store?.write(KEY, it) }, scopes = scopes, presets = presets, standard = standard)
        if (store != null) learnSystemKeys(keymap)
        return keymap
    }
}

/** Asks the system which chords it keeps, off the interface's thread, and keeps the window menu shut on chords [keymap] runs. */
internal expect fun learnSystemKeys(keymap: Keymap<*>)
