package toolkit.appshell.keys

import java.awt.event.KeyEvent
import toolkit.text.SourceText

/**
 * The commands every program with tabs has, defined once: the editor, its apps and the IDE bind them under the
 * same ids, so keys the person gives one in any of them hold in all.
 */
object WindowCommands {
    private fun Shared(id: String, title: SourceText, explains: SourceText, defaults: List<KeyChord>, macDefaults: List<KeyChord>? = null) =
        ProgramCommand(id, title, explains, HEADING, defaults, macDefaults)

    private fun ctrl(key: Int) = KeyChord(key, control = true)
    private fun ctrlShift(key: Int) = KeyChord(key, control = true, shift = true)
    private fun ctrlAlt(key: Int) = KeyChord(key, control = true, alt = true)

    /** The heading they stand under on the keys page. */
    const val HEADING: SourceText = "Window"

    /** On macOS Spotlight keeps Cmd+Space. */
    val QUICK_SEARCH: KeyCommand = Shared(
        "quick-search", "Quick search…", "Runs a command, or finds what is open, by name",
        listOf(ctrl(KeyEvent.VK_SPACE), KeyChord(KeyEvent.VK_SPACE, alt = true), ctrl(KeyEvent.VK_K)), listOf(ctrl(KeyEvent.VK_K)),
    )
    val NEXT_TAB: KeyCommand = Shared("next-tab", "Next tab", "Brings the next tab to the front, the first after the last", listOf(ctrl(KeyEvent.VK_TAB), ctrlAlt(KeyEvent.VK_RIGHT)))

    /** On macOS Cmd+W alone closes a tab, as the system's own programs do. */
    val CLOSE_TAB: KeyCommand = Shared(
        "close-tab", "Close tab", "Closes the tab in front, asking first where it is unsaved", listOf(ctrl(KeyEvent.VK_W), ctrl(KeyEvent.VK_F4)), listOf(ctrl(KeyEvent.VK_W)),
    )
    val PREVIOUS_TAB: KeyCommand = Shared("previous-tab", "Previous tab", "Brings the tab before to the front, the last before the first", listOf(ctrlShift(KeyEvent.VK_TAB), ctrlAlt(KeyEvent.VK_LEFT)))
    val PREFERENCES: KeyCommand = Shared("preferences", "Preferences…", "Opens what you prefer, across projects", listOf(ctrl(KeyEvent.VK_COMMA)))
    val LARGER_INTERFACE: KeyCommand = Shared("larger-interface", "Larger interface", "Draws the interface larger", listOf(ctrl(KeyEvent.VK_EQUALS), ctrlShift(KeyEvent.VK_EQUALS), ctrl(KeyEvent.VK_ADD)))
    val SMALLER_INTERFACE: KeyCommand = Shared("smaller-interface", "Smaller interface", "Draws the interface smaller", listOf(ctrl(KeyEvent.VK_MINUS), ctrl(KeyEvent.VK_SUBTRACT)))
    val INTERFACE_AS_SET: KeyCommand = Shared("interface-as-set", "Interface at its usual size", "Draws the interface as the system sets it", listOf(ctrl(KeyEvent.VK_0), ctrl(KeyEvent.VK_NUMPAD0)))
}
