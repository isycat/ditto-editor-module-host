package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.FileDocumentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import toolkit.files.FilePath
import toolkit.ui.model.DocumentHistory
import toolkit.ui.model.HistoryStep

/**
 * A document that keeps its history its own way, as whole states rather than edits: the host's Undo and Redo, their
 * labels and a jump in the History panel are the document's own.
 */
class OwnHistoryTest {
    /** Each state a line of text, the history the states before and after the one shown. */
    private class States(var shown: String) : DocumentHistory {
        val before = ArrayList<String>()
        val after = ArrayList<String>()

        fun type(next: String) {
            before += shown
            after.clear()
            shown = next
        }

        private class Step(override val name: String) : HistoryStep

        override val canUndo get() = before.isNotEmpty()
        override val canRedo get() = after.isNotEmpty()
        override val history: List<HistoryStep> get() = before.indices.map { Step("Type ${(before.drop(it + 1) + shown).first()}") }
        override val future: List<HistoryStep> get() = after.asReversed().map { Step("Type $it") }
        override val savedAt = 0
        override val undoLabel get() = history.lastOrNull()?.let { "Undo ${it.name}" } ?: "Undo"
        override val redoLabel get() = future.firstOrNull()?.let { "Redo ${it.name}" } ?: "Redo"

        override fun undo(): HistoryStep? = history.lastOrNull()?.also {
            after += shown
            shown = before.removeLast()
        }

        override fun redo(): HistoryStep? = future.firstOrNull()?.also {
            before += shown
            shown = after.removeLast()
        }

        override fun jumpTo(depth: Int) {
            while (before.size > depth && undo() != null) Unit
            while (before.size < depth && redo() != null) Unit
        }
    }

    private class Lines : EditorExtension {
        override val id = "test.states"
        override val name = "States"
        override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

        override fun install(host: EditorExtensionHost) = host.files(object : FileDocumentType {
            override val id = "test.states.state"
            override val name = "states"
            override val icon = toolkit.ui.Icons.File
            override val extensions = listOf("state")

            override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument = StateDocument(file)
        })
    }

    private class StateDocument(override val file: FilePath) : EditorDocument {
        override val undo = States("first")
        override val title get() = file.name
        override val dirty get() = undo.before.isNotEmpty()


        @Composable
        override fun Content(modifier: Modifier) {}
    }

    @Test
    fun theHostsUndoAndRedoAreTheDocumentsOwn() {
        val documents = HostDocuments("States", HostExtensions.of(listOf(Lines())), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        documents.open(FilePath.of("/a.state"))
        val document = assertIs<StateDocument>(documents.front, "opened: ${documents.problem}")
        document.undo.type("second")
        document.undo.type("third")
        assertEquals("Undo Type third", document.undo.undoLabel)
        perform(documents, Command.UNDO)
        assertEquals("second", document.undo.shown)
        perform(documents, Command.REDO)
        assertEquals("third", document.undo.shown)
        document.undo.jumpTo(0)
        assertEquals("first", document.undo.shown)
        assertEquals(listOf("Type second", "Type third"), document.undo.future.map { it.name })
    }
}
