package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A program drawn in one window or page (the browser's, a native program's) shows Preferences and the keyboard
 * shortcuts as layers of it, as the desktop frame shows them in windows: the menu's entries do what they say on every
 * target. Common code, checked here on the JVM.
 */
@OptIn(ExperimentalTestApi::class)
class LayerWindowsTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }

    @Test
    fun preferencesAndTheShortcutsShowAsLayersOfTheWindow() = runComposeUiTest {
        val keys = com.isycat.editormodule.host.InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        state.preferencesOpen = true
        waitForIdle()
        assertTrue(onAllNodesWithText("Preferences").fetchSemanticsNodes().isNotEmpty())
        onNodeWithText("Saved for you on this computer, not in any project.").assertExists()
        state.preferencesOpen = false
        state.shortcutsOpen = true
        waitForIdle()
        assertTrue(onAllNodesWithText("Keyboard shortcuts").fetchSemanticsNodes().isNotEmpty())
        onNodeWithText("Preferences ▸ Keyboard changes the keys of any command here.").assertExists()
        state.shortcutsOpen = false
        waitForIdle()
        onNodeWithText("Preferences ▸ Keyboard changes the keys of any command here.").assertDoesNotExist()
    }
}
