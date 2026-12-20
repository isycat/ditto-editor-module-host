package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.LocalDocumentShown
import com.isycat.editormodule.extension.SaveOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import toolkit.files.FilePath
import toolkit.ui.model.DocumentHistory
import toolkit.ui.model.HistoryStep

/** The tab in the host. Window placement and edits are ordered, and no layout ever waits for the other runtime. */
class EmbeddedDocument private constructor(
    override val file: FilePath,
    private val service: DocumentService,
    private val handle: Long,
    initial: DocumentState,
    scope: CoroutineScope,
    private val failed: (Throwable) -> Unit,
) : EditorDocument {
    private var current by mutableStateOf(initial)
    override val title get() = current.title
    override val dirty get() = current.dirty
    private val pending = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val surface = EditorSurface { bounds -> pending.trySend { service.place(handle, bounds) } }

    init {
        scope.launch {
            try {
                for (operation in pending) {
                    try {
                        operation()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (problem: Exception) {
                        failed(problem)
                    }
                }
            } finally {
                pending.cancel()
                withContext(NonCancellable) { service.close(handle) }
            }
        }
    }

    private fun send(action: DocumentAction, depth: Int = 0) {
        pending.trySend { service.act(handle, action, depth) }
    }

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

    override suspend fun saveAndWait(): SaveOutcome {
        val result = CompletableDeferred<SaveOutcome>()
        pending.send {
            try {
                val why = service.act(handle, DocumentAction.SAVE)
                current = service.state(handle, false)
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
                    current = service.state(handle, false)
                    while (true) current = service.state(handle, true)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (problem: Exception) {
                    failed(problem)
                }
            }
            LaunchedEffect(this) {
                try {
                    while (true) {
                        val key = service.nextKey(handle) ?: break
                        val chord = if (key.doubleTap) toolkit.appshell.keys.KeyChord.doubleTap(key.key)
                        else toolkit.appshell.keys.KeyChord(
                            key.key, control = key.control, shift = key.shift, alt = key.alt, macControl = key.macControl,
                        )
                        onKey.value(chord, key.preview)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (problem: Exception) {
                    failed(problem)
                }
            }
        }
    }

    companion object {
        suspend fun open(
            service: DocumentService, file: FilePath, directory: FilePath?, scope: CoroutineScope,
            failed: (Throwable) -> Unit,
        ): EmbeddedDocument {
            val handle = service.open(file.text, directory?.text)
            try {
                return EmbeddedDocument(file, service, handle, service.state(handle, false), scope, failed)
            } catch (problem: Throwable) {
                withContext(NonCancellable) { service.close(handle) }
                throw problem
            }
        }
    }
}
