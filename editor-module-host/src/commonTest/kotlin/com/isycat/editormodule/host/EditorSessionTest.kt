package com.isycat.editormodule.host

import com.isycat.editormodule.extension.EditorDocument
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A session is made the same way on every target, and closes one way: asked, its kept work gone, then the frame told. */
class EditorSessionTest {
    @Test
    fun quitEndsOnceTheKeptWorkIsGoneAndNeverBlocks() = runTest {
        val host = MemoryHost()
        val file = FilePath.of("/notes/today.line")
        host.files.files[file] = "first".encodeToByteArray()
        val closing = CompletableDeferred<Unit>()
        val recovery = object : DocumentRecovery {
            var closed = false
            override fun copyOf(document: EditorDocument, extension: String) = FilePath.of("/kept/1.$extension")
            override suspend fun noted(copy: FilePath, file: FilePath?, title: String, type: String?) {}
            override fun forget(document: EditorDocument): List<FilePath> = emptyList()
            override suspend fun delete(files: List<FilePath>) {}
            override suspend fun close() {
                closing.await()
                closed = true
            }
            override suspend fun left(): List<DocumentRecovery.Kept> = emptyList()
            override suspend fun claim(kept: List<DocumentRecovery.Kept>) = kept
            override suspend fun release(kept: List<DocumentRecovery.Kept>) {}
            override suspend fun setAside(kept: DocumentRecovery.Kept) = kept.copy
            override suspend fun tooLarge(file: FilePath) = false
        }
        var quit = 0
        val module = LineModule("test.session", read = { context, at -> context.files.read(at).decodeToString() }, write = { _, _, _ -> })
        val session = EditorSession(
            EditorProgram("lines", "Lines") {}, listOf(module), CoroutineScope(Dispatchers.Unconfined), NoDialogs,
            SessionHome(null, recovery, null), onQuit = { quit++ }, platform = host,
        )
        session.open(listOf(file))
        assertEquals("today.line", session.documents.front?.title)
        session.quit()
        assertEquals(0, quit, "the frame waits while the kept work goes, the interface free")
        assertFalse(recovery.closed)
        closing.complete(Unit)
        assertTrue(recovery.closed)
        assertEquals(1, quit)
    }
}
