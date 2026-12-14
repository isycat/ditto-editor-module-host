package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.Theme
import kotlin.test.Test
import kotlin.test.assertEquals

/** A program's own dialogs open as its frame opens its own ([LocalFrameWindows]): windows on the desktop, layers on a page. */
@OptIn(ExperimentalTestApi::class)
class ProgramDialogsTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private val state = HostDocuments(
        "Notes", HostExtensions.of(emptyList()), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
        platform = DesktopHost(Dispatchers.Unconfined),
    )

    /** The frame's windows, counting the dialogs opened through them. */
    private val windows = object : FrameWindows by LayerWindows {
        val titles = ArrayList<String>()

        @androidx.compose.runtime.Composable
        override fun Dialog(
            title: String, size: DpSize, titleColor: androidx.compose.ui.graphics.Color, resizable: Boolean, onClose: () -> Unit,
            onPreviewKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean, content: @androidx.compose.runtime.Composable (Modifier) -> Unit,
        ) {
            androidx.compose.runtime.SideEffect { if (title !in titles) titles += title }
            LayerWindows.Dialog(title, size, titleColor, resizable, onClose, onPreviewKey, content)
        }
    }

    @Test
    fun aProgramsOwnDialogOpensAsItsFrameOpensItsOwn() = runComposeUiTest {
        val program = EditorProgram("notes", "Notes") {
            LocalFrameWindows.current.Dialog("Export the notes", DpSize(300.dp, 200.dp), Theme.colors.panel, resizable = true, onClose = {}, onPreviewKey = { false }) {
                toolkit.ui.Label("Where to?")
            }
        }
        setContent {
            EditorTheme {
                Box(Modifier.size(900.dp, 600.dp)) {
                    EditorWindow(state, program, windows, InputRouter(state, toolkit.ui.TextFocus(), {}), composeKeys = true, search = {}, searching = false, onSearched = {})
                }
            }
        }
        waitForIdle()
        onNodeWithText("Where to?").assertExists()
        assertEquals(listOf("Export the notes"), windows.titles)
    }
}
