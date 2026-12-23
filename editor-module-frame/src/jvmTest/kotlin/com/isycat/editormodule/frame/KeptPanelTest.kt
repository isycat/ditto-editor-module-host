package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.layout
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.LocalDocumentShown
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.PanelSide
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.Dock
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostPanel
import com.isycat.editormodule.host.Pane
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A panel that keeps itself composed ([EditorPanel.keptComposed]) stays as it was left while its dock shows another or
 * none, neither laid out nor drawn, until nothing it shows beside is open (EDITOR-42).
 */
@OptIn(ExperimentalTestApi::class)
class KeptPanelTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private open class Listed(
        override val id: String, override val side: PanelSide = PanelSide.LEFT, override val keptComposed: Boolean = true,
        override val showsAlone: Boolean = true, val beside: (EditorDocument) -> Boolean = { true },
    ) : EditorPanel<PanelPlace> {
        var made = 0
        var live = 0
        var composed = 0
        var laidOut = 0
        var drawn = 0
        var shown: Boolean? = null
        lateinit var list: LazyListState

        /** Read as it is laid out and as it is drawn: changed, both are due again. */
        var inset by mutableIntStateOf(0)
        override val title get() = id
        override val icon = toolkit.ui.Icons.File
        override fun showsBeside(front: EditorDocument) = beside(front)

        @Composable
        override fun Content(place: PanelPlace, modifier: Modifier) {
            remember { made++ }
            DisposableEffect(Unit) {
                live++
                onDispose { live-- }
            }
            shown = LocalDocumentShown.current
            list = rememberLazyListState()
            val counted = Modifier
                .layout { measurable, constraints ->
                    laidOut += inset + 1 - inset
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
                .drawBehind { drawn += inset + 1 - inset }
            LazyColumn(modifier.then(counted).fillMaxSize(), list) { items(200) { Row(it) } }
        }

        @Composable
        private fun Row(at: Int) {
            SideEffect { composed++ }
            Box(Modifier.height(20.dp)) { toolkit.ui.Label("$id $at") }
        }
    }

    private class Page(override val title: String) : EditorDocument {
        override val file: FilePath? = null
        override val dirty = false
        override val undo = null

        /** Both in one editor, so in one layout of the panels. */
        override val editor = "pages"

        @Composable
        override fun Content(modifier: Modifier) = toolkit.ui.Label("$title page")
    }

    private fun window(vararg panels: Listed, test: ComposeUiTest.(HostDocuments, List<HostPanel>) -> Unit) = runComposeUiTest {
        val module = object : EditorExtension {
            override val id = "lists"
            override val name = "Lists"
            override val apiVersion = EditorModuleApi.VERSION
            override fun install(host: EditorExtensionHost) = panels.forEach(host::panel)
        }
        val state = HostDocuments(
            "Notes", HostExtensions.of(listOf(NoteModule(), module)), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
        )
        val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }
        setContent { EditorTheme { Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, program, null, {}) } } }
        waitForIdle()
        test(state, panels.map { panel -> state.docks.panels.first { it.panel === panel } })
    }

    /** Hides [panel] by [hide], looks at it hidden, and brings it back by [show]: as it was left, nothing of it made or composed anew. */
    private fun ComposeUiTest.staysAsLeft(panel: Listed, how: String, hide: () -> Unit, show: () -> Unit) {
        runOnIdle { runBlocking { panel.list.scrollToItem(50) } }
        waitForIdle()
        onNodeWithText("${panel.id} 50").assertExists()
        panel.composed = 0
        hide()
        waitForIdle()
        onNodeWithText("${panel.id} 50").assertDoesNotExist()
        assertEquals(false, panel.shown, "told it is hidden, $how")
        assertEquals(1, panel.live, "still composed, $how")
        panel.laidOut = 0
        panel.drawn = 0
        panel.inset++
        waitForIdle()
        assertEquals(0, panel.laidOut, "laid out while hidden, $how")
        assertEquals(0, panel.drawn, "drawn while hidden, $how")
        show()
        waitForIdle()
        onNodeWithText("${panel.id} 50").assertExists()
        assertEquals(true, panel.shown, "told it shows, $how")
        assertEquals(1, panel.made, "made once, $how")
        assertEquals(0, panel.composed, "rows composed again, $how")
        assertTrue(panel.drawn > 0, "drawn as it shows, $how")
    }

    @Test
    fun staysAsLeftBehindAnotherPanelAndWithItsPaneHidden() {
        val outline = Listed("OUTLINE")
        val other = Listed("OTHER", keptComposed = false)
        window(outline, other) { state, (first, second) ->
            staysAsLeft(outline, "behind another", { state.docks.show(second) }, { state.docks.show(first) })
            staysAsLeft(outline, "its pane hidden", { state.docks.showPane(Pane.LEFT, false) }, { state.docks.showPane(Pane.LEFT, true) })
            assertEquals(0, other.live, "one that does not ask for it is not kept")
        }
    }

    @Test
    fun staysAsLeftAsItsPaneSplitsAndItMoves() {
        val outline = Listed("OUTLINE")
        val other = Listed("OTHER")
        window(outline, other) { state, (first, second) ->
            state.docks.moveTo(second, Dock.LEFT_LOWER)
            waitForIdle()
            assertEquals(1, outline.made, "made once as its pane splits")
            state.docks.moveTo(first, Dock.RIGHT)
            waitForIdle()
            assertEquals(1, outline.made, "made once as it moves to another pane")
            state.docks.moveTo(first, Dock.LEFT)
            waitForIdle()
            staysAsLeft(outline, "in half a pane", { state.docks.showPane(Pane.LEFT, false) }, { state.docks.showPane(Pane.LEFT, true) })
        }
    }

    @Test
    fun staysAsLeftBehindADocumentItDoesNotShowBesideUntilItsOwnClose() {
        val one = Page("One")
        val two = Page("Two")
        val outline = Listed("OUTLINE", showsAlone = false) { it === one }
        window(outline) { state, _ ->
            assertEquals(0, outline.made, "not made before it first shows")
            state.show(two)
            state.show(one)
            waitForIdle()
            staysAsLeft(outline, "beside another document", { state.show(two) }, { state.show(one) })
            state.show(two)
            waitForIdle()
            assertEquals(1, outline.live)
            state.close(one)
            waitForIdle()
            assertEquals(0, outline.live, "let go, as nothing it shows beside is open")
        }
    }

    @Test
    fun aPanelInTheMiddleStaysAsLeftBehindADocument() {
        val world = Listed("WORLD", PanelSide.MIDDLE)
        val page = Page("One")
        window(world) { state, (middle) ->
            staysAsLeft(world, "behind a document", { state.show(page) }, { state.showPanel(middle) })
        }
    }

    @Test
    fun isLetGoAsItFloatsInAWindowOfItsOwn() {
        val outline = Listed("OUTLINE")
        window(outline) { state, (panel) ->
            state.docks.detach(panel)
            waitForIdle()
            assertEquals(0, outline.live, "its own window composes it")
        }
    }

    @Test
    fun hasTheKeyboardOnlyWhileItShows() {
        val outline = Listed("OUTLINE")
        val other = Listed("OTHER")
        window(outline, other) { state, (first, second) ->
            state.docks.call(first)
            waitForIdle()
            assertEquals(first, state.docks.keyboardIn)
            state.docks.show(second)
            waitForIdle()
            assertNull(state.docks.keyboardIn, "nothing hidden has the keyboard")
            state.docks.call(first)
            waitForIdle()
            assertEquals(first, state.docks.keyboardIn, "asked for again, it takes it again")
        }
    }
}
