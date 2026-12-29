package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.LocalDocumentShown
import com.isycat.editormodule.extension.SaveOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.ui.model.DocumentHistory
import toolkit.ui.model.HistoryStep

/** The tab in the host. Window placement and edits are ordered, and no layout ever waits for the other runtime. */
class EmbeddedDocument private constructor(
    private val given: FilePath,
    initial: DocumentState,
    private val scope: CoroutineScope,
    private val failed: (Throwable) -> Unit,
    /** Has the other runtime make the document: the service, and its handle there. */
    make: suspend () -> Pair<DocumentService, Long>,
) : EditorDocument {
    private var current by mutableStateOf(initial)

    /** Takes [next] as what it shows, unless a newer one came first. From any thread. */
    private suspend fun show(next: DocumentState) = showing.withLock {
        if (next.number >= current.number) current = next
    }

    private val showing = Mutex()

    override val file: FilePath get() = current.file?.let(FilePath::of) ?: given
    override val untitled get() = current.untitled
    override val title get() = current.title
    override val dirty get() = current.dirty
    private val pending = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val surface = EditorSurface { bounds -> send { service, handle -> service.place(handle, bounds) } }
    private val made = CompletableDeferred<Pair<DocumentService, Long>>()

    /** Where the host keeps its copy against a crash, once it did. */
    @kotlin.concurrent.Volatile private var keptAs: FilePath? = null

    /** Done once nothing more is asked of the other runtime: with its unsaved work, where the program's scope ended under it. */
    private val ended = CompletableDeferred<Kept?>()

    /** Its unsaved work as it stood at the end, as it would be written as [file]. */
    private class Kept(val file: FilePath, val files: List<DocumentFile>)

    /** Runs [call] after what was sent before it. */
    private fun send(call: suspend (DocumentService, Long) -> Unit) {
        pending.trySend {
            val (service, handle) = made.await()
            call(service, handle)
        }
    }

    init {
        // Off the interface's thread: that one waits for the crash copies as the system or a failure ends the program.
        scope.launch(Dispatchers.Default, CoroutineStart.ATOMIC) {
            var closed = false
            try {
                try {
                    // Never cut short: what the other runtime made is closed there.
                    withContext(NonCancellable) { made.complete(make()) }
                } catch (problem: Exception) {
                    made.completeExceptionally(problem)
                    throw problem
                }
                for (operation in pending) {
                    try {
                        operation()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (problem: Exception) {
                        tell(problem)
                    }
                }
                closed = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (problem: Exception) {
                tell(problem)
            } finally {
                pending.cancel()
                withContext(NonCancellable) {
                    val (service, handle) = madeOrNone() ?: return@withContext ended.complete(null)
                    // A failure ends the program's scope first and has the unsaved work kept after ([Copy]).
                    val unsaved = if (closed || !current.copied) null else runCatching {
                        val at = keptAs ?: this@EmbeddedDocument.file
                        service.copy(handle, at.text)?.let { Kept(at, it) }
                    }.getOrNull()
                    ended.complete(unsaved)
                    service.close(handle)
                }
            }
        }
    }

    /** Hands [problem] to the program on its own thread, without waiting for it. */
    private fun tell(problem: Throwable) {
        scope.launch { failed(problem) }
    }

    private fun send(action: DocumentAction, depth: Int = 0) = send { service, handle -> service.act(handle, action, depth) }

    private class Step(override val name: String) : HistoryStep

    override val undo: DocumentHistory = object : DocumentHistory {
        override val canUndo get() = current.history.isNotEmpty()
        override val canRedo get() = current.future.isNotEmpty()
        override val savedAt get() = current.savedAt
        override val history get() = current.history.map(::Step)
        override val future get() = current.future.map(::Step)
        override val undoLabel get() = current.undoLabel
        override val redoLabel get() = current.redoLabel
        override fun undo() = nextUndo?.also { send(DocumentAction.UNDO) }
        override fun redo() = nextRedo?.also { send(DocumentAction.REDO) }
        override fun jumpTo(depth: Int) = send(DocumentAction.JUMP, depth)
    }

    override fun takeKeyboard() = send(DocumentAction.FOCUS)
    override fun discard() = send(DocumentAction.DISCARD)
    override fun close() { pending.close() }

    override fun crashCopy(): DocumentSnapshot? = if (current.copied) Copy() else null

    /** Its content as the other runtime has it once what was sent before is done, taken as it is written. */
    private inner class Copy : DocumentSnapshot {
        override suspend fun write(files: FileStore, file: FilePath) {
            keptAs = file
            val copy = requireNotNull(copied(file)) { "it keeps no copy of its unsaved work" }
            for (written in copy.files) {
                val path = FilePath.of(written.path)
                val beside = copy.file.parent
                val to = when {
                    path == copy.file -> file
                    beside != null && path.startsWith(beside) -> path.names.drop(beside.names.size).fold(file.parent!!, FilePath::resolve)
                    else -> path
                }
                to.parent?.takeIf { it != file.parent }?.let { files.makeDirectories(it) }
                files.write(to, written.bytes)
            }
        }

        /** Only Save tells it, and Save has the other runtime write the files ([saveAndWait]). */
        override fun savedAs(file: FilePath) = Unit
    }

    /** Its content as it would be written as [file], after what was sent before; as it stood at the end once the program's scope has ended. */
    private suspend fun copied(file: FilePath): Kept? {
        val result = CompletableDeferred<Kept?>()
        send { service, handle ->
            try {
                result.complete(service.copy(handle, file.text)?.let { Kept(file, it) })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (problem: Exception) {
                result.completeExceptionally(problem)
            }
        }
        return select {
            result.onAwait { it }
            ended.onAwait { it }
        }
    }

    override suspend fun saveAndWait(): SaveOutcome = saved { service, handle -> service.act(handle, DocumentAction.SAVE) }

    override suspend fun saveAndWait(file: FilePath): SaveOutcome = saved { service, handle -> service.saveTo(handle, file.text) }

    private suspend fun saved(save: suspend (DocumentService, Long) -> String?): SaveOutcome {
        val result = CompletableDeferred<SaveOutcome>()
        pending.send {
            try {
                val (service, handle) = made.await()
                val why = save(service, handle)
                show(service.state(handle, false))
                result.complete(if (why == null) SaveOutcome.Saved else SaveOutcome.NotSaved(why))
            } catch (problem: Throwable) {
                result.completeExceptionally(problem)
                if (problem is CancellationException) throw problem
            }
        }
        return result.await()
    }

    @Composable
    override fun Content(modifier: Modifier) {
        val onKey = androidx.compose.runtime.rememberUpdatedState(LocalEmbeddedKeyHandler.current)
        EmbeddedEditor(surface, modifier)
        if (LocalDocumentShown.current) {
            LaunchedEffect(this) {
                try {
                    val (service, handle) = madeOrNone() ?: return@LaunchedEffect
                    show(service.state(handle, false))
                    while (true) show(service.state(handle, true))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (problem: Exception) {
                    failed(problem)
                }
            }
            LaunchedEffect(this) {
                try {
                    val (service, handle) = madeOrNone() ?: return@LaunchedEffect
                    while (true) {
                        val key = service.nextKey(handle) ?: break
                        val chord = if (key.doubleTap) toolkit.appshell.keys.KeyChord.doubleTap(key.key)
                        else toolkit.appshell.keys.KeyChord(
                            key.key, control = key.control, shift = key.shift, alt = key.alt, macControl = key.macControl,
                        )
                        onKey.value.pressed(chord, key.preview)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (problem: Exception) {
                    failed(problem)
                }
            }
        }
    }

    /** The document in the other runtime, once it is made; null where it could not be, which [failed] was told. */
    private suspend fun madeOrNone(): Pair<DocumentService, Long>? {
        made.join()
        return if (made.getCompletionExceptionOrNull() == null) made.await() else null
    }

    companion object {
        suspend fun open(
            service: DocumentService, file: FilePath, directory: FilePath?, scope: CoroutineScope,
            failed: (Throwable) -> Unit,
        ): EmbeddedDocument {
            return opened(service, service.open(file.text, directory?.text), file, scope, failed)
        }

        /**
         * A new document of the file type [type], never saved: shown at once as [file], where its Save as starts, while the
         * other runtime makes it. [service] is asked for off the interface's thread, as it may have to start that runtime.
         * [failed] hears of one it could not make.
         */
        fun new(
            service: suspend () -> DocumentService, type: String, file: FilePath, directory: FilePath?, scope: CoroutineScope,
            failed: (Throwable) -> Unit,
        ): EmbeddedDocument {
            val first = DocumentState(file.nameWithoutExtension, false, -1, emptyList(), emptyList(), "", "", untitled = true)
            return EmbeddedDocument(file, first, scope, failed) {
                val documents = service()
                documents to checkNotNull(documents.new(type, directory?.text)) { "no new document of $type can be made" }
            }
        }

        /** The document of work kept against a crash, as [com.isycat.editormodule.extension.FileDocumentType.recover] gives it; null where [type] keeps none. */
        suspend fun recover(
            service: DocumentService, type: String, copy: FilePath, file: FilePath?, directory: FilePath?, scope: CoroutineScope,
            failed: (Throwable) -> Unit,
        ): EmbeddedDocument? {
            val handle = service.recover(type, copy.text, file?.text, directory?.text) ?: return null
            return opened(service, handle, file ?: copy, scope, failed)
        }

        private suspend fun opened(
            service: DocumentService, handle: Long, file: FilePath, scope: CoroutineScope, failed: (Throwable) -> Unit,
        ): EmbeddedDocument = try {
            EmbeddedDocument(file, service.state(handle, false), scope, failed) { service to handle }
        } catch (problem: Throwable) {
            withContext(NonCancellable) { service.close(handle) }
            throw problem
        }
    }
}
