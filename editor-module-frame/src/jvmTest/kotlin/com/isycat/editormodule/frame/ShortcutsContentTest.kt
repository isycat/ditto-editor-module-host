package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.isycat.editormodule.Command
import com.isycat.editormodule.host.ShortcutRow
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext
import toolkit.appshell.keys.KeyDeclaration
import toolkit.appshell.keys.Keymap
import toolkit.appshell.keys.MacKeySigns
import toolkit.text.Catalog
import toolkit.text.English
import toolkit.text.Languages
import toolkit.text.messageId
import toolkit.ui.EditorTheme

/** The shortcuts window names keys as menus do: in the language in use, and as the system's keyboard labels them. */
@OptIn(ExperimentalTestApi::class)
class ShortcutsContentTest {
    private val key = KeyDeclaration("stamp", "Stamp", "Stamps the note", KeyContext("notes", "Notes"), listOf(KeyChord(KeyCodes.SPACE, control = true)))

    @AfterTest
    fun english() {
        Languages.current = English
    }

    private fun shows(mac: Boolean, vararg keys: String) = runComposeUiTest {
        val keymap = Keymap(listOf(Command.SAVE), mac = mac)
        val groups = listOf(ShortcutGroup("Files", listOf(ShortcutRow.Of(Command.SAVE), ShortcutRow.Declared(key))))
        setContent { EditorTheme { ShortcutsContent(keymap, groups) } }
        for (text in keys) onNodeWithText(text).assertExists()
    }

    @Test
    fun keysReadInTheLanguageInUse() {
        Languages.current = Catalog.of("de", listOf("${messageId("Ctrl", "a key")} = Strg\n${messageId("Space", "a key")} = Leertaste"))
        shows(mac = false, "Strg+S", "Strg+Leertaste")
    }

    @Test
    fun keysTooLongForOneLineTakeMore() = runComposeUiTest {
        val long = listOf(KeyChord(KeyCodes.PAGE_DOWN, control = true, shift = true, alt = true), KeyChord(KeyCodes.PAGE_UP, control = true, shift = true, alt = true))
        val keys = listOf(key, KeyDeclaration("turn", "Turn", "Turns the page", key.context, long))
        val groups = listOf(ShortcutGroup("Files", keys.map(ShortcutRow::Declared)))
        setContent { EditorTheme { ShortcutsContent(Keymap(listOf(Command.SAVE), mac = false), groups) } }
        fun height(text: String) = onNodeWithText(text).getUnclippedBoundsInRoot().height
        assertTrue(height("Ctrl+Shift+Alt+Page Down  Ctrl+Shift+Alt+Page Up") > height("Ctrl+Space") * 1.5f)
    }

    @Test
    fun aMacsKeysAreItsOwn() {
        MacKeySigns.shown = true
        shows(mac = true, "⌘S", "⌘Space")
        MacKeySigns.shown = false
        shows(mac = true, "Cmd+S", "Cmd+Space")
    }

    @Test
    fun aSearchFindsByWhatItDoesAndByKeys() = runComposeUiTest {
        val groups = listOf(ShortcutGroup("Files", listOf(ShortcutRow.Of(Command.SAVE), ShortcutRow.Declared(key), ShortcutRow.Gesture("Drop a file", "Opens it"))))
        setContent { EditorTheme { ShortcutsContent(Keymap(listOf(Command.SAVE), mac = false), groups) } }
        fun search(text: String) = onNode(hasSetTextAction()).performTextReplacement(text)
        search("ctrl+s")
        onNodeWithText("Ctrl+S").assertExists()
        onNodeWithText("Opens it").assertDoesNotExist()
        search("opens")
        onNodeWithText("Drop a file").assertExists()
        onNodeWithText("Ctrl+S").assertDoesNotExist()
    }

    @Test
    fun aWideWindowHasTwoColumns() = runComposeUiTest {
        setContent { EditorTheme { ShortcutsContent(Keymap(Command.STANDARD, mac = false), HOST_SHORTCUTS, Modifier.size(SHORTCUTS_SIZE)) } }
        val files = onNodeWithText("Files").getUnclippedBoundsInRoot()
        val window = onNodeWithText("Window").getUnclippedBoundsInRoot()
        assertTrue(window.left > files.left + 400.dp, "Files at ${files.left}, Window at ${window.left}")
    }
}
