package com.isycat.editormodule

import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.EditingCommands
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCommand
import toolkit.appshell.keys.WindowCommands
import toolkit.text.SourceText

/**
 * What the keyboard, a menu or quick search asks a document or its program to do: its [id] in the keymap file, the
 * [title] every place calls it by, what it [explains], the [heading] it stands under on the keys page, and its
 * [defaults] (on macOS its [macDefaults] where the system's habits differ). Commands are equal by [id], so a program
 * that words one of the [STANDARD] ones its own way ([worded]) still has the command every module acts on.
 */
class Command(
    override val id: String,
    override val title: SourceText,
    override val explains: SourceText,
    override val heading: SourceText,
    override val defaults: List<KeyChord>,
    override val macDefaults: List<KeyChord>? = null,
) : KeyCommand {
    init {
        require(id.isNotEmpty() && id.none { it == '/' || it == '=' || it == ',' || it.isWhitespace() }) { "a command's id is one word: \"$id\"" }
    }

    /** This command as a program names it: the same id and keys, in its [title], [explains] and [heading]. */
    fun worded(title: SourceText = this.title, explains: SourceText = this.explains, heading: SourceText = this.heading): Command =
        Command(id, title, explains, heading, defaults, macDefaults)

    override fun equals(other: Any?): Boolean = other is Command && other.id == id
    override fun hashCode(): Int = id.hashCode()
    override fun toString(): String = id

    companion object {
        /** Where the editing, file and window commands stand on the keys page. */
        const val EDITING = EditingCommands.HEADING
        const val FILES: SourceText = "Files"
        const val WINDOW = WindowCommands.HEADING

        private fun key(key: Int) = KeyChord(key)
        private fun ctrl(key: Int) = KeyChord(key, control = true)
        private fun ctrlShift(key: Int) = KeyChord(key, control = true, shift = true)
        private fun of(shared: KeyCommand) = Command(shared.id, shared.title, shared.explains, shared.heading, shared.defaults, shared.macDefaults)

        val UNDO = Command("undo", "Undo", "Undoes the last change", EDITING, listOf(ctrl(KeyCodes.Z)))
        val REDO = Command("redo", "Redo", "Does again what was last undone", EDITING, listOf(ctrl(KeyCodes.Y), ctrlShift(KeyCodes.Z)), listOf(ctrlShift(KeyCodes.Z)))
        val CUT = of(EditingCommands.CUT)
        val COPY = of(EditingCommands.COPY)
        val PASTE = of(EditingCommands.PASTE)
        val DUPLICATE = Command("duplicate", "Duplicate", "Copies the selection in place, the copies selected", EDITING, listOf(ctrl(KeyCodes.D)))
        val DELETE = of(EditingCommands.DELETE)
        val SELECT_ALL = Command("select-all", "Select all", "Selects everything in the document", EDITING, listOf(ctrl(KeyCodes.A)))
        val RENAME = of(EditingCommands.RENAME)
        val FRAME = Command("frame", "Frame selection", "Fits the selection in the view in front, or everything when nothing is selected", EDITING, listOf(key(KeyCodes.F)))

        val NEW = Command("new", "New", "Opens a new document", FILES, listOf(ctrl(KeyCodes.N)))
        val OPEN = Command("open", "Open…", "Opens a document", FILES, listOf(ctrl(KeyCodes.O)))
        val SAVE = Command("save", "Save", "Saves the document in front", FILES, listOf(ctrl(KeyCodes.S)))
        val SAVE_AS = Command("save-as", "Save as…", "Saves the document in front under another name", FILES, listOf(ctrlShift(KeyCodes.S)))

        /**
         * Back and Forward, the keys' and the mouse's side buttons': a step through what the person works in (the
         * panel they work in, as a file browser, else the selection of the document in front), else through the tabs
         * as they were turned to; never opening anything.
         */
        val BACK = Command("back", "Back", "Steps back: the selection as it was, the directory before, else the tab turned to before", WINDOW, listOf(KeyChord(KeyCodes.LEFT, alt = true)), listOf(ctrl(KeyCodes.OPEN_BRACKET)))
        val FORWARD = Command("forward", "Forward", "Steps forward again where Back stepped", WINDOW, listOf(KeyChord(KeyCodes.RIGHT, alt = true)), listOf(ctrl(KeyCodes.CLOSE_BRACKET)))

        val QUICK_SEARCH = of(WindowCommands.QUICK_SEARCH)
        val LAST_USED_TAB = of(WindowCommands.LAST_USED_TAB)
        val LONGEST_UNUSED_TAB = of(WindowCommands.LONGEST_UNUSED_TAB)
        val REOPEN_TAB = of(WindowCommands.REOPEN_TAB)
        val NEXT_AREA = of(WindowCommands.NEXT_AREA)
        val PREVIOUS_AREA = of(WindowCommands.PREVIOUS_AREA)
        val NEXT_TAB = of(WindowCommands.NEXT_TAB)
        val CLOSE_TAB = of(WindowCommands.CLOSE_TAB)
        val PREVIOUS_TAB = of(WindowCommands.PREVIOUS_TAB)
        val PREFERENCES = of(WindowCommands.PREFERENCES)
        val SHORTCUTS = Command("shortcuts", "Keyboard shortcuts", "Lists what every key does", WINDOW, listOf(key(KeyCodes.F1)))
        val LARGER_INTERFACE = of(WindowCommands.LARGER_INTERFACE)
        val SMALLER_INTERFACE = of(WindowCommands.SMALLER_INTERFACE)
        val INTERFACE_AS_SET = of(WindowCommands.INTERFACE_AS_SET)

        /**
         * Ends the program, asking first about unsaved work. Cmd+Q on macOS, as every program there; elsewhere it has no key
         * of its own, since the system's closes the window, and a program that shows one binds it (Ctrl+Q).
         */
        val QUIT = Command("quit", "Quit", "Ends the program, asking first about unsaved work", WINDOW, emptyList(), listOf(ctrl(KeyCodes.Q)))

        /**
         * Shows or hides the panels docked at the left, as IntelliJ IDEA's Alt+1 its project view: a program whose
         * modules dock panels there (the IDE's files) adds it to its commands; [STANDARD] has it not.
         */
        val LEFT_PANELS = Command("left-panels", "Show or hide the left panels", "Shows the panels docked at the left, or hides them", WINDOW, listOf(KeyChord(KeyCodes.DIGIT_1, alt = true)))

        /**
         * Shows or hides the panels docked at the bottom, as a console: a program that has some adds it to its commands,
         * with a key of its own where it wants one; [STANDARD] has it not.
         */
        val BOTTOM_PANELS = Command("bottom-panels", "Show or hide the bottom panels", "Shows the panels docked at the bottom, or hides them", WINDOW, emptyList())

        /** Every command above, in the order the keys page lists them. */
        val STANDARD: List<Command> = listOf(
            UNDO, REDO, CUT, COPY, PASTE, DUPLICATE, DELETE, SELECT_ALL, RENAME, FRAME,
            NEW, OPEN, SAVE, SAVE_AS,
            QUICK_SEARCH, BACK, FORWARD, LAST_USED_TAB, LONGEST_UNUSED_TAB, NEXT_TAB, PREVIOUS_TAB, CLOSE_TAB, REOPEN_TAB, NEXT_AREA, PREVIOUS_AREA, PREFERENCES, SHORTCUTS, LARGER_INTERFACE, SMALLER_INTERFACE, INTERFACE_AS_SET, QUIT,
        )
    }
}
