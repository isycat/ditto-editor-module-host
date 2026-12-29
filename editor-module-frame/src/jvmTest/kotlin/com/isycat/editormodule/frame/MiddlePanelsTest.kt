package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.PanelSide
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.Dock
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
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * A module's panels docked in the middle ([PanelSide.MIDDLE]), a program's own views beside its documents, as a game
 * editor's world and game views: each a tab of the tab bar before the documents, the first shown in the middle at first
 * in place of the start, a document in front taking its place until it closes, the start shown only when asked for.
 */
@OptIn(ExperimentalTestApi::class)
class MiddlePanelsTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private class View(override val id: String, override val title: String) : EditorPanel<PanelPlace> {
        override val icon = toolkit.ui.Icons.File
        override val side = PanelSide.MIDDLE

        @Composable
        override fun Content(place: PanelPlace, modifier: Modifier) = toolkit.ui.Label("$title drawn")
    }

    private val world = View("WORLD", "World")
    private val game = View("GAME", "Game")

    /** A panel on the right's lower half that works on the world, shown beside the world's view alone. */
    private val inspector = object : EditorPanel<PanelPlace> {
        override val id = "INSPECTOR"
        override val title = "Inspector"
        override val icon = toolkit.ui.Icons.File
        override val side = com.isycat.editormodule.extension.PanelSide.RIGHT_LOWER
        override fun showsBesidePanel(middle: EditorPanel<*>) = middle === world

        @Composable
        override fun Content(place: PanelPlace, modifier: Modifier) = toolkit.ui.Label("Inspector drawn")
    }

    private inner class Views : EditorExtension {
        override val id = "views"
        override val name = "Views"
        override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

        override fun install(host: EditorExtensionHost) {
            host.panel(world)
            host.panel(game)
            host.panel(inspector)
        }
    }

    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule(), Views())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
        platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }

    @Test
    fun middlePanelsAreTabsAndShowInPlaceOfTheStart() = runComposeUiTest {
        assertEquals(listOf("WORLD", "GAME"), state.docks.tabs.getValue(Dock.CENTER).map { it.name })
        assertEquals(listOf("INSPECTOR"), state.docks.tabs.getValue(Dock.RIGHT_LOWER).map { it.name })
        setContent { EditorTheme { Box(Modifier.size(900.dp, 600.dp)) { HostScreen(state, program, null, {}) } } }
        waitForIdle()
        onNodeWithText("World drawn").assertExists()
        onNodeWithText("Start a note").assertDoesNotExist()

        onNodeWithText("Inspector drawn").assertExists()
        onNodeWithText("Game").performClick()
        waitForIdle()
        onNodeWithText("Game drawn").assertExists()
        assertSame(game, state.middle?.panel)
        onNodeWithText("Inspector drawn").assertDoesNotExist()

        // A document in front takes the middle; closed, the panel shown before comes back.
        val note = NoteModule.NoteType.new(state.documentContext)
        state.show(note)
        waitForIdle()
        onNodeWithText("Game drawn").assertDoesNotExist()
        state.close(note)
        waitForIdle()
        onNodeWithText("Game drawn").assertExists()

        // The start shows only when asked for, the middle's panel then no longer in front.
        state.showStart()
        waitForIdle()
        onNodeWithText("Start a note").assertExists()
        assertNull(state.middle)
    }

    /**
     * A program whose middle always shows a view of its own has no start tab; what it wraps its work area in wraps the
     * docks and the middle, and its status bar runs under them, in the main window alone.
     */
    @Test
    fun aProgramWrapsItsWorkAreaAndHasItsStatusBarAndNoStartTab() = runComposeUiTest {
        val framed = EditorProgram(
            "notes", "Notes", startTab = false,
            body = { content -> Box(Modifier.testTag("work area")) { content() } },
            statusBar = { toolkit.ui.Label("All saved") },
            barStart = { toolkit.ui.Label("Built") },
            workingOn = { "Lantern Hollow" },
        ) { toolkit.ui.Label("Start a note") }
        setContent { EditorTheme { Box(Modifier.size(900.dp, 600.dp)) { HostScreen(state, framed, null, {}) } } }
        waitForIdle()
        onNodeWithText("All saved").assertExists()
        onNodeWithText("Built").assertExists()
        onNode(hasTestTag("work area") and hasAnyDescendant(hasText("World drawn"))).assertExists()
        onAllNodesWithContentDescription("Start", substring = true).assertCountEquals(0)
        // Its window's title names what it works on, after its name.
        kotlin.test.assertEquals(toolkit.appshell.windowTitle("Notes", "Lantern Hollow"), com.isycat.editormodule.host.hostTitle(framed, state))
    }

    /** A press outside the document in front, on the title bar or a panel, takes its editing keys; a press in it gives them back, and one on its tab too. */
    @Test
    fun aPressOutsideTheDocumentTakesItsEditingKeysAndAPressInItGivesThemBack() = runComposeUiTest {
        kotlin.test.assertTrue(state.new(NoteModule.NoteType))
        val note = state.front!!
        setContent { EditorTheme { Box(Modifier.size(900.dp, 600.dp)) { HostScreen(state, program, null, {}) } } }
        waitForIdle()
        kotlin.test.assertTrue(state.keysToFront, "come forward, it has the keys")
        onNodeWithText(note.title).performClick()
        waitForIdle()
        kotlin.test.assertTrue(state.keysToFront, "a press on its tab, which takes the document")
        onRoot().performTouchInput { click(Offset(right - 300f, 14f)) }
        waitForIdle()
        kotlin.test.assertFalse(state.keysToFront, "a press on the bar beside its tab")
        onRoot().performTouchInput { click(center) }
        waitForIdle()
        kotlin.test.assertTrue(state.keysToFront, "a press in it")
    }

    @Test
    fun aLonePanelsTabShowsAboveItWhereTheProgramAsks() = runComposeUiTest {
        var shown by androidx.compose.runtime.mutableStateOf(program)
        setContent { EditorTheme { Box(Modifier.size(900.dp, 600.dp)) { HostScreen(state, shown, null, {}) } } }
        waitForIdle()
        onNodeWithText("Inspector drawn").assertExists()
        onNodeWithText("Inspector").assertDoesNotExist()
        shown = EditorProgram("notes", "Notes", loneTabs = true) { toolkit.ui.Label("Start a note") }
        waitForIdle()
        onNodeWithText("Inspector").assertExists()
    }
}
