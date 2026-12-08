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
    fun <C : KeyCommand> of(commands: List<C>, scopes: List<KeyScope>, store: Preferences?): Keymap<C> {
        val keymap = Keymap(commands, { store?.read(KEY) }, { store?.write(KEY, it) }, scopes = scopes)
        if (store != null) {
            Thread({ keymap.learnHeld(toolkit.ui.host.SystemKeys.system) }, "system keys").apply { isDaemon = true }.start()
            val altSpace = KeyChord(java.awt.event.KeyEvent.VK_SPACE, alt = true)
            toolkit.ui.CustomTitleBar.keepsWindowMenuKey = { keymap.runs(altSpace) }
        }
        return keymap
    }
}
