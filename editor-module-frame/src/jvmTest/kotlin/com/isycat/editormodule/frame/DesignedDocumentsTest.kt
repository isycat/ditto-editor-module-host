package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.PanelPlace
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

/** A module's panel designing a document in the middle in its place, as an interface editor its interface's code. */
@OptIn(ExperimentalTestApi::class)
class DesignedDocumentsTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
        override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? = null
    }

    private val designer = object : EditorPanel<PanelPlace> {
        override val id = "DESIGNER"
        override val title = "Designer"
        override val icon = toolkit.ui.Icons.File
        override fun showsBeside(front: EditorDocument) = front is NoteModule.Note
        override fun designs(document: EditorDocument) = document is NoteModule.Note

        @Composable
        override fun Content(place: PanelPlace, modifier: Modifier) =
            toolkit.ui.Label(if (place.inMiddle) "Designing in the middle" else "Designer beside")
    }

    private inner class Designs : EditorExtension {
        override val id = "designs"
        override val name = "Designs"
        override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

        override fun install(host: EditorExtensionHost) = host.panel(designer)
    }

    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule(), Designs())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
        platform = DesktopHost(Dispatchers.Unconfined),
    )

    @Test
    fun aDocumentInDesignShowsItsDesignerInItsPlace() = runComposeUiTest {
        val note = NoteModule.NoteType.new(state.documentContext)
        state.show(note)
        setContent { EditorTheme { Box(Modifier.size(900.dp, 600.dp)) { HostScreen(state, EditorProgram("notes", "Notes") {}, null, {}) } } }
        waitForIdle()
        onNodeWithText("Designing in the middle").assertExists()
        onNodeWithText("Designer beside").assertDoesNotExist()
        onNodeWithText("note:").assertDoesNotExist()

        // Shown as itself, the designer docks beside it.
        state.panelPlace.design(note, false)
        waitForIdle()
        onNodeWithText("note:").assertExists()
        onNodeWithText("Designer beside").assertExists()
        onNodeWithText("Designing in the middle").assertDoesNotExist()
    }
}
