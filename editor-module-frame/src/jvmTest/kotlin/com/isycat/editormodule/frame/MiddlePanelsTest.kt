package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

    private inner class Views : EditorExtension {
        override val id = "views"
        override val name = "Views"
        override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

        override fun install(host: EditorExtensionHost) {
            host.panel(world)
            host.panel(game)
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
        setContent { EditorTheme { Box(Modifier.size(900.dp, 600.dp)) { HostScreen(state, program, null, {}) } } }
        waitForIdle()
        onNodeWithText("World drawn").assertExists()
        onNodeWithText("Start a note").assertDoesNotExist()

        onNodeWithText("Game").performClick()
        waitForIdle()
        onNodeWithText("Game drawn").assertExists()
        assertSame(game, state.middle?.panel)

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
}
