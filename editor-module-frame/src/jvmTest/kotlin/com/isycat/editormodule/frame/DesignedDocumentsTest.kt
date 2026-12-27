package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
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
import kotlin.test.assertTrue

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
        override fun showsBeside(front: EditorDocument) = designs(front)
        override fun designTop(place: PanelPlace) = 40.dp
        override fun designs(document: EditorDocument) = document is NoteModule.Note || document is Kept

        @Composable
        override fun Content(place: PanelPlace, modifier: Modifier) =
            toolkit.ui.Label(if (place.inMiddle) "Designing in the middle" else "Designer beside")
    }

    private val palette = object : EditorPanel<PanelPlace> {
        override val id = "PALETTE"
        override val title = "Palette"
        override val icon = toolkit.ui.Icons.File
        override val side = PanelSide.LEFT_LOWER
        override fun showsBeside(front: EditorDocument, place: PanelPlace) = place.inDesign(front)

        @Composable
        override fun Content(place: PanelPlace, modifier: Modifier) = toolkit.ui.Label("Elements here")
    }

    /** A document kept composed, as a code editor's is, that the designer designs too. */
    private class Kept(context: com.isycat.editormodule.extension.DocumentContext, file: FilePath) : EditorDocument by NoteModule.Note(context, file, "", false) {
        var composed = 0
        override val keptComposed = true

        @Composable
        override fun Content(modifier: Modifier) {
            androidx.compose.runtime.remember { composed++ }
            toolkit.ui.Label("Kept code", modifier)
        }
    }

    private inner class Designs : EditorExtension {
        override val id = "designs"
        override val name = "Designs"
        override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

        override fun install(host: EditorExtensionHost) = listOf(designer, palette).forEach(host::panel)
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

    private fun androidx.compose.ui.test.ComposeUiTest.show(document: EditorDocument) {
        state.show(document)
        setContent { EditorTheme { Box(Modifier.size(900.dp, 600.dp)) { HostScreen(state, EditorProgram("notes", "Notes") {}, null, {}) } } }
        waitForIdle()
    }

    @Test
    fun thePersonTurnsBetweenDesignAndCode() = runComposeUiTest {
        show(NoteModule.NoteType.new(state.documentContext))
        val overDesign = onNodeWithText("Code").getUnclippedBoundsInRoot()
        onNodeWithText("Code").performClick()
        onNodeWithText("note:").assertExists()
        onNodeWithText("Designing in the middle").assertDoesNotExist()
        // Over the code nothing of the designer's stands above it.
        assertEquals(40f, (overDesign.top - onNodeWithText("Code").getUnclippedBoundsInRoot().top).value, 1f)
        onNodeWithText("Design").performClick()
        onNodeWithText("Designing in the middle").assertExists()
        assertEquals(overDesign, onNodeWithText("Code").getUnclippedBoundsInRoot())
    }

    @Test
    fun aPanelShowsBesideTheDesignAlone() = runComposeUiTest {
        val note = NoteModule.NoteType.new(state.documentContext)
        show(note)
        assertEquals(listOf("PALETTE"), state.docks.tabs.getValue(Dock.LEFT_LOWER).map { it.name })
        assertTrue(state.panelPlace.inDesign(note))
        onNodeWithText("Elements here").assertExists()
        onNodeWithText("Code").performClick()
        assertTrue(!state.panelPlace.inDesign(note))
        onNodeWithText("Elements here").assertDoesNotExist()
        onNodeWithText("Design").performClick()
        onNodeWithText("Elements here").assertExists()
    }

    @Test
    fun aDocumentKeptComposedIsDesignedToo() = runComposeUiTest {
        val kept = Kept(state.documentContext, FilePath.of("/tmp/kept.note"))
        show(kept)
        onNodeWithText("Designing in the middle").assertExists()
        assertEquals(0, kept.composed, "not made before it shows")
        onNodeWithText("Code").performClick()
        onNodeWithText("Kept code").assertExists()
        onNodeWithText("Design").performClick()
        onNodeWithText("Kept code").assertDoesNotExist()
        onNodeWithText("Designing in the middle").assertExists()
        onNodeWithText("Code").performClick()
        onNodeWithText("Kept code").assertExists()
        assertEquals(1, kept.composed, "kept while it was in design")
    }

    @Test
    fun aDocumentNoPanelDesignsHasNoChoice() = runComposeUiTest {
        show(object : EditorDocument by NoteModule.Note(state.documentContext, FilePath.of("/tmp/plain.note"), "", false) {})
        onNodeWithText("Design").assertDoesNotExist()
        onNodeWithText("Code").assertDoesNotExist()
    }
}
