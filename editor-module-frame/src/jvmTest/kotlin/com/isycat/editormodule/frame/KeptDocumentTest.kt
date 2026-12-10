package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.LocalDocumentShown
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
import kotlin.test.assertEquals

/**
 * A document that keeps itself composed ([EditorDocument.keptComposed]) stays composed while the start or another tab
 * shows, laid out and drawn only once it shows again: coming back to it composes nothing anew. It is told whether it
 * shows ([LocalDocumentShown]).
 */
@OptIn(ExperimentalTestApi::class)
class KeptDocumentTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }

    private class Kept : EditorDocument {
        var composed = 0
        var live = 0
        var shown: Boolean? = null
        override val file: FilePath? = null
        override val title = "Kept"
        override val dirty = false
        override val undo = null
        override val keptComposed = true

        @Composable
        override fun Content(modifier: Modifier) {
            remember { composed++ }
            androidx.compose.runtime.DisposableEffect(Unit) {
                live++
                onDispose { live-- }
            }
            shown = LocalDocumentShown.current
            toolkit.ui.Label("kept content")
        }
    }

    @Test
    fun aKeptDocumentIsNotComposedAgainAfterTheStartShows() = runComposeUiTest {
        val kept = Kept()
        setContent { EditorTheme { Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, program, null, WindowState(), {}) } } }
        state.show(kept)
        waitForIdle()
        assertEquals(true, kept.shown)
        state.showStart()
        waitForIdle()
        onNodeWithText("Start a note").assertExists()
        onNodeWithText("kept content").assertDoesNotExist()
        assertEquals(false, kept.shown, "told it no longer shows")
        state.show(kept)
        waitForIdle()
        onNodeWithText("kept content").assertExists()
        assertEquals(1, kept.composed, "shown again, composed once")
        assertEquals(true, kept.shown)
    }

    @Test
    fun aKeptDocumentTornOffIsComposedInItsOwnWindowAlone() = runComposeUiTest {
        val kept = Kept()
        setContent {
            EditorTheme {
                androidx.compose.foundation.layout.Column {
                    Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, program, null, WindowState(), {}) }
                    state.windows.windows.firstOrNull()?.let { torn ->
                        Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, program, null, {}, torn = torn) }
                    }
                }
            }
        }
        state.show(kept)
        waitForIdle()
        state.tearOff(kept, null)
        waitForIdle()
        assertEquals(1, kept.live, "composed in the window it was torn off to, and no longer in the main one")
    }
}
