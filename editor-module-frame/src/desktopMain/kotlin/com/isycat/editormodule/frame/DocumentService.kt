package com.isycat.editormodule.frame

import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import com.isycat.editormodule.services.ServiceCalls
import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.call

/** The document stays with its renderer. The host owns the tab, the save prompt and the command bindings. */
interface DocumentService {
    suspend fun open(file: String, directory: String?): Long

    /** A new document, never saved, of the file type [type] ([com.isycat.editormodule.extension.FileDocumentType.id]); null where it makes none. */
    suspend fun new(type: String, directory: String?): Long? = null

    /** The document of work kept against a crash: its [copy], kept as [type]'s, and the [file] it was of, null for one never saved. Null where the type keeps none. */
    suspend fun recover(type: String, copy: String, file: String?, directory: String?): Long? = null

    /** Saves the document to [file], which is its file from then on; why it could not, or null once saved. */
    suspend fun saveTo(handle: Long, file: String): String? = "It saves to its own file alone"

    /**
     * What Save would write as [file], unsaved work included, for the copy kept against a crash: no file is written, and
     * the document is as unsaved as before. Null for a document that keeps none.
     */
    suspend fun copy(handle: Long, file: String): List<DocumentFile>? = null
    suspend fun place(handle: Long, bounds: EditorBounds?)
    suspend fun state(handle: Long, awaitChange: Boolean): DocumentState
    suspend fun act(handle: Long, action: DocumentAction, depth: Int = 0): String?
    suspend fun close(handle: Long)
    /** Awaits the next key chord forwarded to the host from the embedded surface, or null when closed. */
    suspend fun nextKey(handle: Long): EmbeddedKey? = null
}

/** A file of a document's content: its whole path, and what it holds. */
class DocumentFile(val path: String, val bytes: ByteArray)

enum class DocumentAction { FOCUS, UNDO, REDO, JUMP, SAVE, DISCARD }

/** A key chord forwarded from an embedded surface to the host's [com.isycat.editormodule.host.InputRouter]. */
data class EmbeddedKey(
    val key: Int,
    val control: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
    val macControl: Boolean = false,
    val preview: Boolean = false,
    val doubleTap: Boolean = false,
)

data class DocumentState(
    val title: String, val dirty: Boolean, val savedAt: Int,
    val history: List<String>, val future: List<String>, val undoLabel: String, val redoLabel: String,
    /** The file it saves to now; null for the one it was opened as. */
    val file: String? = null,
    /** Whether it was never saved, so Save asks where. */
    val untitled: Boolean = false,
    /** Whether its unsaved work can be kept against a crash ([DocumentService.copy]). */
    val copied: Boolean = false,
    /** Counts the states told, each above the last: one that comes late is left out. 0 where they are not counted. */
    val number: Long = 0,
)

object DocumentServiceCodec : ServiceCodec<DocumentService> {
    override val id = "com.isycat.editormodule.frame.DocumentService"
    override val version = 2

    override fun client(calls: ServiceCalls): DocumentService = object : DocumentService {
        override suspend fun open(file: String, directory: String?) =
            calls.call(0, { string(file); string(directory.orEmpty()) }) { long() }

        override suspend fun place(handle: Long, bounds: EditorBounds?) = calls.call(1, {
            long(handle)
            boolean(bounds != null)
            if (bounds != null) {
                long(bounds.parent)
                int(bounds.x)
                int(bounds.y)
                int(bounds.width)
                int(bounds.height)
                int(bounds.density.toBits())
            }
        }) {}

        override suspend fun state(handle: Long, awaitChange: Boolean) = calls.call(2, { long(handle); boolean(awaitChange) }) {
            DocumentState(string(), boolean(), int(), list { string() }, list { string() }, string(), string(), optional(), boolean(), boolean(), long())
        }

        override suspend fun act(handle: Long, action: DocumentAction, depth: Int) =
            calls.call(3, { long(handle); string(action.name); int(depth) }) { if (boolean()) string() else null }

        override suspend fun close(handle: Long) = calls.call(4, { long(handle) }) {}

        override suspend fun nextKey(handle: Long) = calls.call(5, { long(handle) }) {
            if (boolean()) EmbeddedKey(int(), boolean(), boolean(), boolean(), boolean(), boolean(), boolean()) else null
        }

        override suspend fun new(type: String, directory: String?) =
            calls.call(6, { string(type); optional(directory) }) { if (boolean()) long() else null }

        override suspend fun recover(type: String, copy: String, file: String?, directory: String?) =
            calls.call(7, { string(type); string(copy); optional(file); optional(directory) }) { if (boolean()) long() else null }

        override suspend fun saveTo(handle: Long, file: String) = calls.call(8, { long(handle); string(file) }) { optional() }

        override suspend fun copy(handle: Long, file: String) = calls.call(9, { long(handle); string(file) }) {
            if (boolean()) list { DocumentFile(string(), bytes()) } else null
        }
    }

    private fun MessageWriter.optional(value: String?) {
        boolean(value != null)
        if (value != null) string(value)
    }

    private fun MessageReader.optional(): String? = if (boolean()) string() else null

    private fun MessageWriter.handle(value: Long?) {
        boolean(value != null)
        if (value != null) long(value)
    }

    override suspend fun dispatch(service: DocumentService, method: Int, request: MessageReader, reply: MessageWriter) {
        with(request) {
            when (method) {
                0 -> reply.long(service.open(string(), string().ifEmpty { null }))
                1 -> service.place(long(), if (boolean()) EditorBounds(long(), int(), int(), int(), int(), Float.fromBits(int())) else null)
                2 -> {
                    val state = service.state(long(), boolean())
                    with(reply) {
                        string(state.title)
                        boolean(state.dirty)
                        int(state.savedAt)
                        list(state.history) { string(it) }
                        list(state.future) { string(it) }
                        string(state.undoLabel)
                        string(state.redoLabel)
                        optional(state.file)
                        boolean(state.untitled)
                        boolean(state.copied)
                        long(state.number)
                    }
                }
                3 -> {
                    val failure = service.act(long(), DocumentAction.valueOf(string()), int())
                    reply.boolean(failure != null)
                    if (failure != null) reply.string(failure)
                }
                4 -> service.close(long())
                5 -> {
                    val key = service.nextKey(long())
                    reply.boolean(key != null)
                    if (key != null) with(reply) {
                        int(key.key)
                        boolean(key.control)
                        boolean(key.shift)
                        boolean(key.alt)
                        boolean(key.macControl)
                        boolean(key.preview)
                        boolean(key.doubleTap)
                    }
                }
                6 -> reply.handle(service.new(string(), optional()))
                7 -> reply.handle(service.recover(string(), string(), optional(), optional()))
                8 -> reply.optional(service.saveTo(long(), string()))
                9 -> {
                    val copy = service.copy(long(), string())
                    reply.boolean(copy != null)
                    if (copy != null) reply.list(copy) { string(it.path); bytes(it.bytes) }
                }
                else -> error("Unknown document method $method")
            }
        }
    }
}
