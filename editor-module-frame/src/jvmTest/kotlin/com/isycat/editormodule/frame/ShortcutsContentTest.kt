package com.isycat.editormodule.frame

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.isycat.editormodule.Command
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext
import toolkit.appshell.keys.KeyDeclaration
import toolkit.appshell.keys.Keymap
import toolkit.text.Catalog
import toolkit.text.English
import toolkit.text.Languages
import toolkit.text.messageId
import toolkit.ui.EditorTheme
import kotlin.test.AfterTest
import kotlin.test.Test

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
    fun aMacsKeysAreItsOwn() = shows(mac = true, "Cmd+S", "Cmd+Space")
}
