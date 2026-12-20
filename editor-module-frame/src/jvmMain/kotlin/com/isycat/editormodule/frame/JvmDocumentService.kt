package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.SaveOutcome
import com.isycat.editormodule.extension.saveToItsFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import toolkit.files.FilePath
import toolkit.files.systemFiles

/** The editor extension supplies its document and composition locals. Its view runs on the AWT thread. */
abstract class JvmDocumentService : DocumentService {
    protected abstract suspend fun read(file: FilePath, directory: FilePath?): EditorDocument

    @Composable
    protected open fun Content(document: EditorDocument) {
        document.Content(Modifier.fillMaxSize())
    }

    private inner class Opened(val document: EditorDocument) {
        val surface = JvmEditorSurface { Content(document) }
        val keys = Channel<EmbeddedKey>(Channel.UNLIMITED)
        var sent: DocumentState? = null
        fun current(): DocumentState {
            val undo = document.undo
            return DocumentState(document.title, document.dirty, undo?.savedAt ?: -1,
                undo?.history.orEmpty().map { it.name }, undo?.future.orEmpty().map { it.name },
                undo?.undoLabel.orEmpty(), undo?.redoLabel.orEmpty())
        }
    }

    private val documents = mutableMapOf<Long, Opened>()
    private var next = 0L

    /** Forwards a host key chord pressed in [document]'s embedded view back to the host window. */
    protected fun forwardKey(document: EditorDocument, key: EmbeddedKey) {
        documents.values.firstOrNull { it.document === document }?.keys?.trySend(key)
    }

    override suspend fun open(file: String, directory: String?): Long {
        val document = read(FilePath.of(file), directory?.let(FilePath::of))
        return withContext(Dispatchers.Swing) {
            val handle = ++next
            documents[handle] = Opened(document)
            handle
        }
    }

    override suspend fun place(handle: Long, bounds: EditorBounds?) = withContext(Dispatchers.Swing) {
        documents.getValue(handle).surface.place(bounds)
    }

    override suspend fun state(handle: Long, awaitChange: Boolean): DocumentState = withContext(Dispatchers.Swing) {
        val opened = documents.getValue(handle)
        val before = opened.sent
        val now = if (awaitChange) snapshotFlow { opened.current() }.first { it != before } else opened.current()
        opened.sent = now
        now
    }

    override suspend fun nextKey(handle: Long): EmbeddedKey? {
        val channel = withContext(Dispatchers.Swing) { documents[handle]?.keys } ?: return null
        return channel.receiveCatching().getOrNull()
    }

    override suspend fun act(handle: Long, action: DocumentAction, depth: Int): String? = withContext(Dispatchers.Swing) {
        val opened = documents.getValue(handle)
        val document = opened.document
        when (action) {
            DocumentAction.FOCUS -> opened.surface.focus()
            DocumentAction.UNDO -> document.undo?.undo()
            DocumentAction.REDO -> document.undo?.redo()
            DocumentAction.JUMP -> document.undo?.jumpTo(depth)
            DocumentAction.DISCARD -> document.discard()
            DocumentAction.SAVE -> {
                val outcome = document.saveToItsFile(systemFiles)
                if (outcome is SaveOutcome.NotSaved) return@withContext outcome.why
            }
        }
        null
    }

    override suspend fun close(handle: Long) = withContext(Dispatchers.Swing) {
        val opened = documents.remove(handle) ?: return@withContext
        opened.keys.close()
        try {
            opened.surface.close()
        } finally {
            opened.document.close()
        }
    }
}
