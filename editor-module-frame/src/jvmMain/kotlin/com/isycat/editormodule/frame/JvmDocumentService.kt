package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.SaveOutcome
import com.isycat.editormodule.extension.saveToItsFile
import com.isycat.editormodule.host.filesOf
import kotlinx.coroutines.CancellationException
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

    /** A new document, never saved, of the file type whose id is [type]; null, the default, where it makes none. On the AWT thread. */
    protected open suspend fun make(type: String, directory: FilePath?): EditorDocument? = null

    /**
     * The document of unsaved work a run left: its [copy], kept as [type]'s, and the [file] it was of, null for one never
     * saved. Null, the default, where the type keeps none.
     */
    protected open suspend fun readKept(type: String, copy: FilePath, file: FilePath?, directory: FilePath?): EditorDocument? = null

    @Composable
    protected open fun Content(document: EditorDocument) {
        document.Content(Modifier.fillMaxSize())
    }

    /** [document], which the host knows by [openedAs]; null where only the document says what file it is of. */
    private inner class Opened(val document: EditorDocument, private val openedAs: FilePath?) {
        val surface = JvmEditorSurface { Content(document) }
        val keys = Channel<EmbeddedKey>(Channel.UNLIMITED)
        var sent: DocumentState? = null

        /** How many states were told. */
        var told = 0L

        private val copied by lazy { Snapshot.withoutReadObservation {
            // One that fails says so once its copy is asked for.
            runCatching { document.crashCopy() != null }.getOrDefault(true)
        } }

        fun current(): DocumentState {
            val undo = document.undo
            return DocumentState(document.title, document.dirty, undo?.savedAt ?: -1,
                undo?.history.orEmpty().map { it.name }, undo?.future.orEmpty().map { it.name },
                undo?.undoLabel.orEmpty(), undo?.redoLabel.orEmpty(),
                file = document.file.takeIf { it != openedAs }?.text, untitled = document.untitled,
                // Asked for once there is work to keep: a document may gather all of its content for it.
                copied = (document.dirty || document.untitled) && copied)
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
        return withContext(Dispatchers.Swing) { hold(document, document.file) }
    }

    override suspend fun new(type: String, directory: String?): Long? = withContext(Dispatchers.Swing) {
        make(type, directory?.let(FilePath::of))?.let { hold(it, null) }
    }

    override suspend fun recover(type: String, copy: String, file: String?, directory: String?): Long? {
        val document = readKept(type, FilePath.of(copy), file?.let(FilePath::of), directory?.let(FilePath::of)) ?: return null
        return withContext(Dispatchers.Swing) { hold(document, null) }
    }

    private fun hold(document: EditorDocument, openedAs: FilePath?): Long = (++next).also { documents[it] = Opened(document, openedAs) }

    override suspend fun saveTo(handle: Long, file: String): String? = withContext(Dispatchers.Swing) {
        val document = documents.getValue(handle).document
        val to = FilePath.of(file)
        val taken = document.snapshot()
            ?: return@withContext (document.saveAndWait(to) as? SaveOutcome.NotSaved)?.why
        try {
            withContext(Dispatchers.IO) { taken.write(systemFiles, to) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            return@withContext failure.message ?: failure.javaClass.simpleName
        }
        taken.savedAs(to)
        null
    }

    override suspend fun copy(handle: Long, file: String): List<DocumentFile>? {
        val taken = withContext(Dispatchers.Swing) { documents.getValue(handle).document.crashCopy() } ?: return null
        return withContext(Dispatchers.IO) {
            taken.filesOf(systemFiles, FilePath.of(file)).map { (path, bytes) -> DocumentFile(path.text, bytes) }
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
        now.copy(number = ++opened.told)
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
