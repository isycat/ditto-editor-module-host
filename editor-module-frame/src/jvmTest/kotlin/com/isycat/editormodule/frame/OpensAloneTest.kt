package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What opens over a program's window composes itself alone: neither the document in front nor a panel is composed again (EDITOR-41). */
@OptIn(ExperimentalTestApi::class)
class OpensAloneTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private var composed = 0

    private val document = object : EditorDocument {
        override val file: FilePath? = null
        override val title = "Counted"
        override val dirty = false
        override val undo = null

        @Composable
        override fun Content(modifier: Modifier) = Counted()
    }

    private val panel = object : EditorPanel<PanelPlace> {
        override val id = "COUNTED"
        override val title = "Counted"
        override val icon = toolkit.ui.Icons.File

        @Composable
        override fun Content(place: PanelPlace, modifier: Modifier) = Counted()
    }

    @Composable
    private fun Counted() {
        SideEffect { composed++ }
        toolkit.ui.Label("counted")
    }

    private val module = object : EditorExtension {
        override val id = "counted"
        override val name = "Counted"
        override val apiVersion = EditorModuleApi.VERSION
        override fun install(host: EditorExtensionHost) = host.panel(panel)
    }

    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule(), module)), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }

    @Test
    fun whatOpensOverTheWindowComposesNothingUnderIt() = runComposeUiTest {
        var searching by mutableStateOf(false)
        val search = { searching = true }
        val keys = InputRouter(state, toolkit.ui.TextFocus(), search)
        setContent {
            EditorTheme {
                Box(Modifier.size(1100.dp, 700.dp)) {
                    EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = search, searching = searching, onSearched = { searching = false })
                }
            }
        }
        state.show(document)
        waitForIdle()
        assertTrue(composed >= 2, "the document and the panel show")
        fun opens(what: String, shown: () -> Boolean, open: (Boolean) -> Unit) {
            composed = 0
            open(true)
            waitForIdle()
            assertTrue(shown(), "$what shows")
            assertEquals(0, composed, "composed again as $what opens")
            open(false)
            waitForIdle()
            assertEquals(0, composed, "composed again as $what closes")
        }
        fun tagged(tag: String) = onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
        opens("the menu", { tagged("$HOST_MENU_TAG:0") }) { state.menuOpen = it }
        opens("quick search", { tagged(toolkit.ui.QUICK_SEARCH_FIELD_TAG) }) { searching = it }
        opens("Preferences", { state.preferencesOpen }) { state.preferencesOpen = it }
        opens("the shortcuts", { state.shortcutsOpen }) { state.shortcutsOpen = it }
    }
}
