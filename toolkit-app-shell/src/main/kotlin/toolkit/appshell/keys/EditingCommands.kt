package toolkit.appshell.keys

import java.awt.event.KeyEvent
import toolkit.text.SourceText

/**
 * The editing commands every program has, defined once, as [WindowCommands] are: the editor's selection and
 * asset browser, the IDE's file pane and the rest bind them under the same ids, so keys the person gives Copy or Rename
 * in one hold in all. Each program says what they act on there.
 */
object EditingCommands {
    private fun Shared(id: String, title: SourceText, explains: SourceText, defaults: List<KeyChord>, macDefaults: List<KeyChord>? = null) =
        ProgramCommand(id, title, explains, HEADING, defaults, macDefaults)

    private fun ctrl(key: Int) = KeyChord(key, control = true)

    /** The heading they stand under on the keys page. */
    const val HEADING: SourceText = "Editing"

    val CUT: KeyCommand = Shared("cut", "Cut", "Copies what is chosen and deletes it", listOf(ctrl(KeyEvent.VK_X)))
    val COPY: KeyCommand = Shared("copy", "Copy", "Copies what is chosen", listOf(ctrl(KeyEvent.VK_C)))
    val PASTE: KeyCommand = Shared("paste", "Paste", "Pastes what was copied last", listOf(ctrl(KeyEvent.VK_V)))

    /** On macOS Cmd+Backspace too, as Finder deletes. */
    val DELETE: KeyCommand = Shared(
        "delete", "Delete", "Deletes what is chosen", listOf(KeyChord(KeyEvent.VK_DELETE)), listOf(KeyChord(KeyEvent.VK_DELETE), ctrl(KeyEvent.VK_BACK_SPACE)),
    )
    val RENAME: KeyCommand = Shared("rename", "Rename", "Renames what is chosen", listOf(KeyChord(KeyEvent.VK_F2)))
}
