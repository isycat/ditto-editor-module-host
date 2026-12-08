package com.isycat.editormodule.host

import androidx.compose.foundation.layout.Column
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
import toolkit.ui.Label
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack
import java.nio.file.Files
import java.nio.file.Path
import toolkit.files.FilePath
import toolkit.files.filePath
import toolkit.files.path

/**
 * A module written as another program would write one on the host alone, with no engine: notes, each a line of text,
 * opened from `.note` files, edited a word at a time with undo, and saved.
 */
class NoteModule : EditorExtension {
    override val id = "test.notes"
    override val name = "Notes"

    override fun install(host: EditorExtensionHost) = host.files(NoteType)

    object NoteType : FileDocumentType {
        override val id = "test.note"
        override val name = "notes"
        override val icon = toolkit.ui.Icons.File
        override val extensions = listOf("note")

        override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument {
            val text = Files.readString(file.path)
            require(text.startsWith("note:")) { "it is not a note" }
            return Note(file, text, untitled = false)
        }

        override fun new(context: DocumentContext): EditorDocument = Note(Path.of("Untitled.note").filePath, "note:", untitled = true)

        override suspend fun recover(context: DocumentContext, copy: FilePath, file: FilePath?): EditorDocument =
            Note(file ?: copy.sibling("Recovered.note"), Files.readString(copy.path), untitled = true)
    }

    /** A note open: its text, edited a word at a time, each one undo step. */
    class Note(file: FilePath, text: String, untitled: Boolean) : EditorDocument {
        override var file: FilePath by mutableStateOf(file)
            private set
        override var untitled by mutableStateOf(untitled)
            private set
        override val title: String get() = file.name
        override val undo = UndoStack()
        var text by mutableStateOf(text)
            private set
        private var saved by mutableStateOf(text)
        override val dirty: Boolean get() = text != saved
        var closed = false
            private set

        fun add(word: String) {
            val before = text
            undo.perform(object : Edit {
                override val name = "Add $word"
                override fun apply() {
                    text = "$before $word"
                }

                override fun revert() {
                    text = before
                }
            })
        }

        override fun save() {
            Files.writeString(file.path, text)
            saved = text
        }

        override fun snapshot(): DocumentSnapshot {
            val taken = text
            return TextSnapshot(taken) { to ->
                file = to
                untitled = false
                saved = taken
            }
        }

        @Composable
        override fun Content(modifier: Modifier) {
            Column(modifier) { Label(text) }
        }

        override fun close() {
            closed = true
        }
    }
}
