package com.isycat.editormodule.sample

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.TextSnapshot
import toolkit.files.FilePath
import toolkit.ui.Label
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack

/**
 * A module written as another program would write one on the host alone, with no engine: notes, each a line of text,
 * opened from `.note` files, edited a word at a time with undo, and saved through the context's file store, on the
 * desktop and in a browser alike.
 */
class NoteModule : EditorExtension {
    override val id = "test.notes"
    override val name = "Notes"
    override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

    override fun install(host: EditorExtensionHost) = host.files(NoteType)

    object NoteType : FileDocumentType {
        override val id = "test.note"
        override val name = "notes"
        override val icon = toolkit.ui.Icons.File
        override val extensions = listOf("note")

        override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument {
            val text = context.files.read(file).decodeToString()
            require(text.startsWith("note:")) { "it is not a note" }
            return Note(context, file, text, untitled = false)
        }

        override fun new(context: DocumentContext): EditorDocument = Note(context, FilePath.of("Untitled.note"), "note:", untitled = true)

        override suspend fun recover(context: DocumentContext, copy: FilePath, file: FilePath?): EditorDocument =
            Note(context, file ?: copy.sibling("Recovered.note"), context.files.read(copy).decodeToString(), untitled = true)
    }

    /** A note open: its text, edited a word at a time, each one undo step; shown in as many views as it is asked for, each at a place of its own. */
    class Note private constructor(private val shared: Shared) : EditorDocument {
        constructor(context: DocumentContext, file: FilePath, text: String, untitled: Boolean) : this(Shared(file, text, untitled))

        /** What every view of one note has in common. */
        private class Shared(file: FilePath, text: String, untitled: Boolean) {
            var file by mutableStateOf(file)
            var untitled by mutableStateOf(untitled)
            var text by mutableStateOf(text)
            var saved by mutableStateOf(text)
            val undo = UndoStack()
        }

        private val place = ScrollState(0)
        override val file: FilePath get() = shared.file
        override val untitled: Boolean get() = shared.untitled
        override val title: String get() = file.name
        override val undo: UndoStack get() = shared.undo
        val text: String get() = shared.text
        override val dirty: Boolean get() = shared.text != shared.saved
        var closed = false
            private set

        override val anotherView: () -> EditorDocument get() = { Note(shared) }

        fun add(word: String) {
            val before = text
            undo.perform(object : Edit {
                override val name = "Add $word"
                override fun apply() {
                    shared.text = "$before $word"
                }

                override fun revert() {
                    shared.text = before
                }
            })
        }

        override fun snapshot(): DocumentSnapshot {
            val taken = text
            return TextSnapshot(taken) { to ->
                shared.file = to
                shared.untitled = false
                shared.saved = taken
            }
        }

        @Composable
        override fun Content(modifier: Modifier) {
            Column(modifier.verticalScroll(place)) { for (line in text.lines()) Label(line) }
        }

        override fun close() {
            closed = true
        }
    }
}
