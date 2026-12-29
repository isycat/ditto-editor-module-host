package toolkit.appshell.keys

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

    /**
     * On macOS by the Control key with the space bar, since Spotlight keeps Cmd+Space. The system takes that one too, for
     * the next input source, where the person has several and left its shortcut on.
     */
    val QUICK_SEARCH: KeyCommand = Shared(
        "quick-search", "Quick search…", "Runs a command, or finds what is open, by name",
        listOf(ctrl(KeyCodes.SPACE), KeyChord(KeyCodes.SPACE, alt = true), ctrl(KeyCodes.K)),
        listOf(ctrl(KeyCodes.K), KeyChord(KeyCodes.SPACE, macControl = true)),
    )
    /**
     * The tabs by last use, each press of Tab while Ctrl is held one further back. On macOS by the Control key, as the
     * system's own programs switch tabs (Cmd+Tab switches programs).
     */
    val LAST_USED_TAB: KeyCommand = Shared(
        "last-used-tab", "Last used tab", "Brings back the tab used before this one; while Ctrl is held, each press goes one further back",
        listOf(ctrl(KeyCodes.TAB)), listOf(KeyChord(KeyCodes.TAB, macControl = true)),
    )

    /** [LAST_USED_TAB] the other way round. */
    val LONGEST_UNUSED_TAB: KeyCommand = Shared(
        "longest-unused-tab", "Longest unused tab", "Goes through the tabs by last use the other way, from the one used longest ago",
        listOf(ctrlShift(KeyCodes.TAB)), listOf(KeyChord(KeyCodes.TAB, shift = true, macControl = true)),
    )
    val REOPEN_TAB: KeyCommand = Shared("reopen-tab", "Reopen closed tab", "Brings back the tab closed last, then the one closed before it", listOf(ctrlShift(KeyCodes.T)))

    /** The parts of the window in turn: its title bar, what is at the left, the view, what is at the right, the bottom, the status bar. */
    val NEXT_AREA: KeyCommand = Shared("next-area", "Next part of the window", "Moves the keyboard to the next part of the window: title bar, left, view, right, bottom, status bar", listOf(KeyChord(KeyCodes.F6)))
    val PREVIOUS_AREA: KeyCommand = Shared("previous-area", "Previous part of the window", "Moves the keyboard to the part of the window before", listOf(KeyChord(KeyCodes.F6, shift = true)))

    val NEXT_TAB: KeyCommand = Shared(
        "next-tab", "Next tab", "Brings the next tab to the front, the first after the last", listOf(ctrlAlt(KeyCodes.RIGHT)),
    )

    /** On macOS Cmd+W alone closes a tab, as the system's own programs do. */
    val CLOSE_TAB: KeyCommand = Shared(
        "close-tab", "Close tab", "Closes the tab in front, asking first where it is unsaved", listOf(ctrl(KeyCodes.W), ctrl(KeyCodes.F4)), listOf(ctrl(KeyCodes.W)),
    )
    val PREVIOUS_TAB: KeyCommand = Shared(
        "previous-tab", "Previous tab", "Brings the tab before to the front, the last before the first", listOf(ctrlAlt(KeyCodes.LEFT)),
    )
    val PREFERENCES: KeyCommand = Shared("preferences", "Preferences", "Opens what you prefer, across projects", listOf(ctrl(KeyCodes.COMMA)))
    val LARGER_INTERFACE: KeyCommand = Shared("larger-interface", "Larger interface", "Draws the interface larger", listOf(ctrl(KeyCodes.EQUALS), ctrlShift(KeyCodes.EQUALS), ctrl(KeyCodes.ADD)))
    val SMALLER_INTERFACE: KeyCommand = Shared("smaller-interface", "Smaller interface", "Draws the interface smaller", listOf(ctrl(KeyCodes.MINUS), ctrl(KeyCodes.SUBTRACT)))
    val INTERFACE_AS_SET: KeyCommand = Shared("interface-as-set", "Interface at its usual size", "Draws the interface as the system sets it", listOf(ctrl(KeyCodes.DIGIT_0), ctrl(KeyCodes.NUMPAD_0)))
}
