package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.SaveOutcome
import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import com.isycat.editormodule.services.ServiceCalls
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import toolkit.files.FilePath
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack

class DocumentServiceTest {
    @Test fun tabOrdersEditsBeforeSaveAndReleasesDocument() = runBlocking {
        val closed = CompletableDeferred<Unit>()
        var value = 0
        val path = FilePath.of("sample.txt")
        val document = object : EditorDocument {
            override val file = path
            override val title = "Å.sample"
            override val undo = UndoStack().apply {
                perform(object : Edit {
                    override val name = "Change"
                    override fun apply() { value++ }
                    override fun revert() { value-- }
                })
            }
            override val dirty get() = undo.isDirty
            override suspend fun saveAndWait(): SaveOutcome {
                if (value == 1) return SaveOutcome.NotSaved("read only")
                undo.markSaved()
                return SaveOutcome.Saved
            }
            @Composable override fun Content(modifier: Modifier) {}
            override fun close() { closed.complete(Unit) }
        }
        val server = object : JvmDocumentService() {
            override suspend fun read(file: FilePath, directory: FilePath?): EditorDocument {
                assertEquals(path, file)
                return document
            }

            fun emit(key: EmbeddedKey) = forwardKey(document, key)
        }
        val client = DocumentServiceCodec.client(ServiceCalls { method, request ->
            val reply = MessageWriter()
            DocumentServiceCodec.dispatch(server, method, MessageReader(request), reply)
            reply.toBytes()
        })
        withTimeout(10000) {
            val tab = EmbeddedDocument.open(client, path, null, this) { throw it }
            try {
                assertEquals(document.title, tab.title)
                assertTrue(tab.dirty)
                assertEquals("read only", (tab.saveAndWait() as SaveOutcome.NotSaved).why)
                assertEquals("Change", tab.undo.undo()?.name)
                assertEquals(SaveOutcome.Saved, tab.saveAndWait())
                assertEquals(0, value)
                assertFalse(tab.dirty)
                assertEquals("Change", tab.undo.redo()?.name)
                assertTrue(tab.saveAndWait() is SaveOutcome.NotSaved)
                assertTrue(tab.dirty)
                val forwarded = EmbeddedKey(key = 'W'.code, control = true, preview = true)
                server.emit(forwarded)
                assertEquals(forwarded, client.nextKey(1L))
            } finally {
                tab.close()
            }
            closed.await()
            assertEquals(null, client.nextKey(1L))
        }
    }
}
