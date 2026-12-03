package toolkit.ui.host

/**
 * A key and its modifiers, as a program binds them: [key] an AWT key code, [control] Ctrl, or Cmd on macOS, [alt] Alt,
 * or Option on macOS.
 */
data class SystemChord(val key: Int, val control: Boolean = false, val shift: Boolean = false, val alt: Boolean = false)

/**
 * The chords the system keeps for itself, which never reach a program's window: a desktop's window menu, its search,
 * an input method's switch. A program can show them for what they are, and offer the key the system leaves free,
 * rather than one that does nothing (UX-05). Each system's is one implementation ([system]): Windows' input methods'
 * own keys ([Win32Keys]); on Linux the X server's grabs and GNOME's settings ([X11Keys]); macOS's system shortcuts
 * ([MacKeys]). Windows' window menu on Alt+Space is not among them: a window keeps it shut while Alt+Space
 * runs a command ([toolkit.ui.CustomTitleBar.keepsWindowMenuKey]).
 *
 * Asking may take some milliseconds (a round trip to the X server for each chord, or reading the desktop's settings):
 * it is done off the interface's thread.
 */
interface SystemKeys {
    /** Of [chords], those the system keeps, each with what it does with it, in a few words ("the window menu"). */
    fun held(chords: Collection<SystemChord>): Map<SystemChord, String>

    companion object {
        /** This system's, where it is one the toolkit knows; none keeps any chord otherwise. */
        val system: SystemKeys by lazy {
            val os = System.getProperty("os.name").orEmpty()
            when {
                os.startsWith("Windows") -> Win32Keys
                os.startsWith("Linux") -> X11Keys
                os.startsWith("Mac") -> MacKeys
                else -> NONE
            }
        }

        /** Keeps no chord. */
        val NONE = object : SystemKeys {
            override fun held(chords: Collection<SystemChord>): Map<SystemChord, String> = emptyMap()
        }
    }
}
