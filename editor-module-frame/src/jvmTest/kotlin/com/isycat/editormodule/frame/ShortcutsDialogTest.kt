package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.ShortcutLine
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.host.ShortcutGroup
import com.isycat.editormodule.host.ShortcutRow
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.ui.EditorTheme
import toolkit.ui.Label
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Help's keyboard shortcuts: a dialog over the window, of the program's own groups where it has them, else the host's. */
@OptIn(ExperimentalTestApi::class)
class ShortcutsDialogTest {
    private val module = object : EditorExtension {
        override val id = "ruler"
        override val name = "Ruler"
        override val apiVersion = EditorModuleApi.VERSION
        override fun install(host: EditorExtensionHost) = host.shortcuts("The page", listOf(ShortcutLine.Gesture("Wheel", "Turn the ruler")))
    }

    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule(), module)), Log(), WindowDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )

    private fun shows(shortcuts: List<ShortcutGroup>?, check: androidx.compose.ui.test.ComposeUiTest.() -> Unit) = runComposeUiTest {
        val program = EditorProgram("notes", "Notes", shortcuts = shortcuts) { Label("Start a note") }
        val keys = InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1000.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        state.shortcutsOpen = true
        waitForIdle()
        check()
    }

    @Test
    fun aProgramsOwnStandInPlaceOfTheHostsWithItsModulesAmongThem() = shows(
        listOf(ShortcutGroup("The page", listOf(ShortcutRow.Gesture("Drag", "Rule a line"), ShortcutRow.Given)), ShortcutGroup("Notes", listOf(ShortcutRow.Of(Command.SAVE)))),
    ) {
        val line = onNodeWithText("Rule a line").getUnclippedBoundsInRoot()
        assertTrue(onNodeWithText("Turn the ruler").getUnclippedBoundsInRoot().top > line.top, "a module's where the group marks it")
        onNodeWithText(state.settings.keymap.label(Command.SAVE)!!).assertExists()
        onNodeWithText("Select all").assertDoesNotExist()
    }

    @Test
    fun theHostsShowForAProgramWithNone() = shows(null) {
        onNodeWithText("Select all").assertExists()
        onNodeWithText("Turn the ruler").assertExists()
    }

    @Test
    fun theSearchIsInTheHeadingAndTheDialogStaysAsLargeWhateverItFinds() = shows(null) {
        // The command that opens it is among its lines.
        val title = onAllNodesWithText("Keyboard shortcuts").onFirst()
        val field = onNode(hasSetTextAction())
        val before = title.getUnclippedBoundsInRoot()
        val search = field.getUnclippedBoundsInRoot()
        assertTrue(search.top < before.bottom && search.bottom > before.top && search.left > before.right, "$search beside $before")
        // Its cross and lens take the rest of 300.
        assertTrue(search.right - search.left > 220.dp, "$search")
        field.performTextReplacement("select all")
        waitForIdle()
        onNodeWithText("Turn the ruler").assertDoesNotExist()
        onNodeWithText("Select all").assertExists()
        assertTrue(title.getUnclippedBoundsInRoot() == before)
    }

    @Test
    fun escapeClosesIt() = shows(null) {
        // The first empties a search, where there is one.
        onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertFalse(state.shortcutsOpen)
        onNodeWithText("Select all").assertDoesNotExist()
    }
}
