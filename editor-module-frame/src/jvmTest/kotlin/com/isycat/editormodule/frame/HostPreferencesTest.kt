package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.appshell.PreferencesPage
import toolkit.ui.EditorTheme
import toolkit.ui.Icons
import toolkit.ui.Label
import kotlin.test.Test
import kotlin.test.assertFalse

/** A document opens the program's Preferences at a page of its choosing, and puts them away, in the window's own Preferences. */
@OptIn(ExperimentalTestApi::class)
class HostPreferencesTest {
    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), SystemDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val program = EditorProgram(
        "notes",
        "Notes",
        pages = { listOf(PreferencesPage("Paper", Icons.File, "How notes look") { Label("Ruled lines") }) },
    ) { Label("Start a note") }

    @Test
    fun aDocumentOpensPreferencesAtAPageAndPutsThemAway() = runComposeUiTest {
        val keys = InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        state.documentContext.openPreferences("keyboard")
        waitForIdle()
        onNodeWithText("Ruled lines").assertDoesNotExist()
        state.documentContext.openPreferences("paper")
        waitForIdle()
        onNodeWithText("Ruled lines").assertExists()
        state.documentContext.closePreferences()
        waitForIdle()
        assertFalse(state.preferencesOpen)
        onNodeWithText("Ruled lines").assertDoesNotExist()
    }
}
