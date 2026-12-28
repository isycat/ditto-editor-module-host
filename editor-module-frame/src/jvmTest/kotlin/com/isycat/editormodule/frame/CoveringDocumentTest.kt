package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.host.perform
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.Label
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A program's own document over the whole window ([EditorDocument.coversWindow]): what it covers waits as it was, as under Preferences. */
@OptIn(ExperimentalTestApi::class)
class CoveringDocumentTest {
    private var panelLeft = false

    private val module = object : EditorExtension {
        override val id = "tray"
        override val name = "Tray"
        override val apiVersion = EditorModuleApi.VERSION
        override fun install(host: EditorExtensionHost) = host.panel(object : EditorPanel<PanelPlace> {
            override val id = "TRAY"
            override val title = "Tray"
            override val icon = toolkit.ui.Icons.File

            @Composable
            override fun Content(place: PanelPlace, modifier: Modifier) {
                DisposableEffect(Unit) { onDispose { panelLeft = true } }
                Label("in the tray")
            }
        })
    }

    private class Page(override val title: String) : EditorDocument {
        override val file: FilePath? = null
        override val dirty = false
        override val undo = null
        override val coversWindow = true

        @Composable
        override fun Content(modifier: Modifier) = Box(modifier.fillMaxSize().testTag(title)) { Label("page $title") }
    }

    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule(), module)), Log(), WindowDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val project = Page("Project")

    private fun androidx.compose.ui.test.ComposeUiTest.shows() {
        val program = EditorProgram("notes", "Notes", statusBar = { Label("all well") }) { Label("Start a note") }
        val keys = InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1000.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        waitForIdle()
    }

    @Test
    fun itCoversThePanelsAndTheStatusLineWhichStayAsTheyWere() = runComposeUiTest {
        shows()
        assertTrue(state.new(NoteModule.NoteType))
        val note = checkNotNull(state.front)
        waitForIdle()
        onNodeWithText("in the tray").assertIsDisplayed()
        state.show(project)
        waitForIdle()
        assertEquals(1000.dp, onNodeWithTag("Project").getUnclippedBoundsInRoot().width)
        assertEquals(700.dp, onNodeWithTag("Project").getUnclippedBoundsInRoot().bottom, "over the status line")
        onNodeWithText("in the tray").assertDoesNotExist()
        assertFalse(panelLeft, "the panel stays composed")
        assertSame(note, state.worksOn, "its panels stay beside the note")
        state.show(note)
        waitForIdle()
        onNodeWithText("in the tray").assertIsDisplayed()
        onNodeWithText("page Project").assertDoesNotExist()
    }

    @Test
    fun whatItCoveredIsInFrontAsItCloses() = runComposeUiTest {
        shows()
        assertTrue(state.new(NoteModule.NoteType))
        val first = checkNotNull(state.front)
        assertTrue(state.new(NoteModule.NoteType))
        state.show(first)
        state.show(project)
        assertSame(project, state.front)
        assertTrue(perform(state, Command.CLOSE_TAB))
        assertSame(first, state.front, "not the tab beside")
        // Over the program's start, the start; and one over another, what both cover.
        state.showStart()
        state.show(project)
        state.close(project)
        assertEquals(null, state.front)
        state.show(first)
        state.show(project)
        state.preferencesOpen = true
        state.preferencesOpen = false
        assertSame(first, state.front)
    }
}
