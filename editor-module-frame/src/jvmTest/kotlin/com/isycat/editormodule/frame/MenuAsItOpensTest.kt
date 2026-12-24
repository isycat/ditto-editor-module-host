package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.MenuItem
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack
import kotlin.test.Test
import kotlin.test.assertEquals

/** The program's menu says how things stand as it opens, also what tells no one of its changes: an undo stack, a document's or program's own entries (EDITOR-84). */
@OptIn(ExperimentalTestApi::class)
class MenuAsItOpensTest {
    private class Page : EditorDocument {
        override val file: FilePath? = null
        override val title = "Page"
        override var dirty by mutableStateOf(false)
        override val undo = UndoStack()

        /** Plain, as a module may keep it: nothing drawn hears of it. */
        var words = 0

        fun type() = undo.perform(
            object : Edit {
                override val name = "Type abc"
                override fun apply() { words++; dirty = true }
                override fun revert() { words--; dirty = false }
            },
        )

        override fun commands() = listOf(MenuItem("Export $words words") {})

        @Composable
        override fun Content(modifier: Modifier) = Unit
    }

    @Test
    fun theMenusEntriesAreMadeAsItOpens() = runComposeUiTest {
        val state = HostDocuments(
            "Notes", HostExtensions.of(listOf(NoteModule())), Log(), SystemDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
        )
        val page = Page()
        val program = EditorProgram("notes", "Notes", menu = { listOf(MenuItem("Count ${page.words}") {}) }) { toolkit.ui.Label("Start a note") }
        val keys = InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            EditorTheme {
                Box(Modifier.size(1100.dp, 900.dp)) {
                    EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {})
                }
            }
        }
        state.show(page)
        waitForIdle()
        /** Presses the menu's row [label], the menu opened by its button; what it says runs only where the row is lit. */
        fun choose(label: String) {
            onNodeWithContentDescription("The menu: new, open, save and close").performClick()
            waitForIdle()
            onNodeWithText(label).performClick()
            waitForIdle()
            state.menuOpen = false
            waitForIdle()
        }
        page.type()
        waitForIdle()
        choose("Undo type abc")
        assertEquals(0, page.words, "Undo in the menu takes the step back")
        choose("Redo type abc")
        assertEquals(1, page.words, "Redo in the menu takes it again")
        choose("Export 1 words")
        choose("Count 1")
    }
}
