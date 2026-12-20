package com.isycat.editormodule.frame

import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import com.isycat.editormodule.services.ServiceCalls
import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.call

/** The document stays with its renderer. The host owns the tab, the save prompt and the command bindings. */
interface DocumentService {
    suspend fun open(file: String, directory: String?): Long
    suspend fun place(handle: Long, bounds: EditorBounds?)
    suspend fun state(handle: Long, awaitChange: Boolean): DocumentState
    suspend fun act(handle: Long, action: DocumentAction, depth: Int = 0): String?
    suspend fun close(handle: Long)
    /** Awaits the next key chord forwarded to the host from the embedded surface, or null when closed. */
    suspend fun nextKey(handle: Long): EmbeddedKey? = null
}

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
)

object DocumentServiceCodec : ServiceCodec<DocumentService> {
    override val id = "com.isycat.editormodule.frame.DocumentService"
    override val version = 1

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
            DocumentState(string(), boolean(), int(), list { string() }, list { string() }, string(), string())
        }

        override suspend fun act(handle: Long, action: DocumentAction, depth: Int) =
            calls.call(3, { long(handle); string(action.name); int(depth) }) { if (boolean()) string() else null }

        override suspend fun close(handle: Long) = calls.call(4, { long(handle) }) {}

        override suspend fun nextKey(handle: Long) = calls.call(5, { long(handle) }) {
            if (boolean()) EmbeddedKey(int(), boolean(), boolean(), boolean(), boolean(), boolean(), boolean()) else null
        }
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
                else -> error("Unknown document method $method")
            }
        }
    }
}
