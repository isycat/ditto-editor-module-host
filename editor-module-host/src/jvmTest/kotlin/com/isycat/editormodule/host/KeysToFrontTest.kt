package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.SaveOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The editing keys reach the document in front after a press in it, and not after a press in a panel beside it, until a
 * press in it or its coming forward gives them back; a document its panels edit too hears them either way
 * ([EditorDocument.editedBeside]). Undo reaches it either way.
 */
class KeysToFrontTest {
    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private class Counting(override val editedBeside: Boolean = false) : EditorDocument {
        var deleted = 0
        val history = toolkit.ui.model.UndoStack()
        override val file: FilePath? = null
        override val title = "Lines"
        override val dirty = false
        override val undo = history
        override suspend fun saveAndWait(): SaveOutcome = SaveOutcome.Saved
        override fun perform(command: Command): Boolean = (command == Command.DELETE).also { if (it) deleted++ }

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    private val state = HostDocuments("Notes", HostExtensions(), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))

    @Test
    fun aPressInAPanelTakesTheEditingKeysFromTheDocumentUntilAPressInIt() {
        val lines = Counting()
        state.show(lines)
        assertTrue(perform(state, Command.DELETE))
        state.keysToFront = false
        perform(state, Command.DELETE)
        assertEquals(1, lines.deleted, "a press in a panel: Delete is not the document's")
        assertTrue(perform(state, Command.UNDO), "undo still reaches it")
        state.keysToFront = true
        assertTrue(perform(state, Command.DELETE))
        assertEquals(2, lines.deleted)
    }

    @Test
    fun aDocumentItsPanelsEditTooHearsTheEditingKeysAfterAPressInThem() {
        val environment = Counting(editedBeside = true)
        state.show(environment)
        state.keysToFront = false
        assertTrue(perform(state, Command.DELETE))
        assertEquals(1, environment.deleted)
    }
}
