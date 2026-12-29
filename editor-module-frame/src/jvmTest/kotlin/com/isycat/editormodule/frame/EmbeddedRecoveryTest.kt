package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.SaveOutcome
import com.isycat.editormodule.extension.TextSnapshot
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostRecovery
import com.isycat.editormodule.host.Runs
import com.isycat.editormodule.services.MessageReader
import com.isycat.editormodule.services.MessageWriter
import com.isycat.editormodule.services.ServiceCalls
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import toolkit.files.FilePath
import toolkit.files.filePath
import toolkit.files.systemFiles
import toolkit.ui.Icons
import toolkit.ui.model.DocumentHistory

/** New documents of another runtime, their Save as, and their unsaved work kept against a crash and opened again, through the host and the service's messages. */
class EmbeddedRecoveryTest {
    private val directory: Path = createTempDirectory("embedded-recovery")

    @AfterTest
    fun clean() {
        directory.toFile().deleteRecursively()
    }

    /** A text as the other runtime has it; [ownFile]: one that writes its own file. */
    private class Text(file: FilePath, text: String, untitled: Boolean, private val ownFile: Boolean = false) : EditorDocument {
        override var file by mutableStateOf(file)
        override var untitled by mutableStateOf(untitled)
        var saved by mutableStateOf(if (untitled) "" else text)
        var text by mutableStateOf(text)
        var closed = false
        override val title get() = file.name
        override val dirty get() = text != saved
        override val undo: DocumentHistory? = null

        private fun taken() = text.let { taken -> TextSnapshot(taken) { savedAs(it, taken) } }

        private fun savedAs(to: FilePath, taken: String) {
            file = to
            untitled = false
            saved = taken
        }

        override fun snapshot() = if (ownFile) null else taken()
        override fun crashCopy() = taken()
        override suspend fun saveAndWait(file: FilePath): SaveOutcome {
            systemFiles.write(file, text.encodeToByteArray())
            savedAs(file, text)
            return SaveOutcome.Saved
        }

        @Composable override fun Content(modifier: Modifier) {}
        override fun close() {
            closed = true
        }
    }

    private class Texts(private val ownFile: Boolean = false) : JvmDocumentService() {
        val made = ArrayList<Text>()
        val mayMake = CompletableDeferred<Unit>()

        override suspend fun read(file: FilePath, directory: FilePath?) =
            Text(file, systemFiles.read(file).decodeToString(), untitled = false, ownFile).also(made::add)

        override suspend fun make(type: String, directory: FilePath?): EditorDocument? {
            mayMake.await()
            return if (type == "text") Text(FilePath.of("Untitled.txt"), "new", untitled = true, ownFile).also(made::add) else null
        }

        override suspend fun readKept(type: String, copy: FilePath, file: FilePath?, directory: FilePath?) =
            Text(file ?: FilePath.of("Recovered.txt"), systemFiles.read(copy).decodeToString(), untitled = file == null, ownFile)
                .also { it.saved = "" }.also(made::add)
    }

    private class Type(val service: DocumentService, override val id: String = "text") : FileDocumentType {
        override val name = "Text"
        override val extensions = listOf("txt")
        override val icon get() = Icons.File
        val failures = ArrayList<Throwable>()

        override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument =
            EmbeddedDocument.open(service, file, context.workspace, context.scope, failures::add)

        override fun new(context: DocumentContext): EditorDocument =
            EmbeddedDocument.new({ service }, id, FilePath.of("Untitled.txt"), context.workspace, context.scope, failures::add)

        override suspend fun recover(context: DocumentContext, copy: FilePath, file: FilePath?): EditorDocument? =
            EmbeddedDocument.recover(service, id, copy, file, context.workspace, context.scope, failures::add)
    }

    private class Extension(private val type: Type) : EditorExtension {
        override val id = "texts"
        override val name = "Texts"
        override val apiVersion = EditorModuleApi.VERSION
        override fun install(host: EditorExtensionHost) = host.files(type)
    }

    /** One run of a program on the host, whose documents are [texts]'. */
    private inner class Run(val texts: Texts, name: String, typeId: String = "text") {
        val job = Job()
        var saveTo: FilePath? = null
        val type = Type(
            DocumentServiceCodec.client(ServiceCalls { method, request ->
                MessageWriter().also { DocumentServiceCodec.dispatch(texts, method, MessageReader(request), it) }.toBytes()
            }),
            typeId,
        )
        private val recovery = HostRecovery(directory.resolve("kept").filePath, systemFiles, Runs.ended(name))
        val documents = HostDocuments(
            "Texts", HostExtensions.of(listOf(Extension(type))), Log(),
            object : HostDialogs {
                override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
                override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String) = saveTo
            },
            CoroutineScope(Dispatchers.Unconfined + job), platform = DesktopHost(Dispatchers.Unconfined), recovery = recovery,
        )
        val front get() = documents.front as EmbeddedDocument
    }

    private fun check(test: suspend () -> Unit) = runBlocking { withTimeout(20_000) { test() } }

    private suspend fun until(what: String, holds: () -> Boolean) {
        repeat(500) { if (holds()) return else delay(10) }
        assertTrue(holds(), what)
    }

    /** The tab's state comes as it is drawn; here it is not, so it is had as Save has it. */
    private suspend fun edit(text: Text, to: String) = withContext(Dispatchers.Swing) { text.text = to }

    @Test fun aNewDocumentShowsAtOnceAndSavesWhereThePersonChose() = check { savesNew(ownFile = false) }

    @Test fun aNewDocumentThatWritesItsOwnFileSavesWhereThePersonChose() = check { savesNew(ownFile = true) }

    private suspend fun savesNew(ownFile: Boolean) {
        val run = Run(Texts(ownFile), "run")
        assertTrue(run.documents.new(run.type))
        val tab = run.front
        assertEquals("Untitled", tab.title, "it shows before the other runtime made it")
        assertTrue(tab.untitled)
        val to = directory.resolve("mine.txt")
        run.saveTo = to.filePath
        run.documents.save(tab)
        run.texts.mayMake.complete(Unit)
        until("it is saved") { !tab.untitled }
        assertEquals("new", to.readText())
        assertEquals(to.filePath, tab.file)
        assertEquals("mine.txt", tab.title)
        assertFalse(tab.dirty)
        assertEquals(null, run.documents.problem)
        edit(run.texts.made.single(), "changed")
        var done = false
        run.documents.save(tab) { done = true }
        until("it is saved to its file from then on") { done || run.documents.problem != null }
        if (!ownFile) assertEquals("changed", to.readText())
        tab.close()
        until("it is closed") { run.texts.made.single().closed }
        assertEquals(emptyList(), run.type.failures)
    }

    @Test fun aNewDocumentThatCannotBeMadeIsToldOnce() = check {
        val run = Run(Texts().apply { mayMake.complete(Unit) }, "run", typeId = "other")
        run.documents.new(run.type)
        until("its failure is told") { run.type.failures.isNotEmpty() }
        assertEquals("no new document of other can be made", run.type.failures.single().message)
    }

    @Test fun unsavedWorkIsKeptAndOpenedAgain() = check {
        val texts = Texts().apply { mayMake.complete(Unit) }
        val first = Run(texts, "first")
        val file = directory.resolve("a.txt").also { it.writeText("on the disk") }
        val tab = EmbeddedDocument.recover(first.type.service, "text", directory.resolve("a.txt").filePath, file.filePath, null, first.documents.documentContext.scope) { throw it }!!
        first.documents.show(tab, first.type)
        edit(texts.made.single(), "typed")
        assertTrue(tab.dirty)
        assertTrue(first.documents.keepForSystemEnd())
        assertEquals("on the disk", file.readText(), "a copy is no save")

        val next = Run(Texts(), "next")
        until("the work is offered") { next.documents.leftUnsaved.isNotEmpty() }
        assertEquals(listOf(file.filePath), next.documents.leftUnsaved.map { it.file })
        next.documents.openLeftUnsaved()
        until("it is open again") { next.documents.documents.isNotEmpty() }
        assertEquals("typed", next.texts.made.single().text)
        assertTrue(next.front.dirty)
        assertEquals(file.filePath, next.front.file)
        next.documents.save(next.front)
        until("it is saved") { !next.front.dirty }
        assertEquals("typed", file.readText())
    }

    /** A failure ends the documents' scope before their work is kept. */
    @Test fun aFailureKeepsTheWorkOfAnotherRuntime() = check {
        val texts = Texts()
        val run = Run(texts, "failed")
        val tab = EmbeddedDocument.recover(run.type.service, "text", directory.resolve("b.txt").also { it.writeText("before") }.filePath, null, null, run.documents.documentContext.scope) { throw it }!!
        run.documents.show(tab, run.type)
        assertTrue(run.documents.keepForSystemEnd())
        edit(texts.made.single(), "typed last")
        run.job.completeExceptionally(IllegalStateException("the interface failed"))
        assertTrue(run.documents.keepAfterFailure())
        val left = HostRecovery(directory.resolve("kept").filePath, systemFiles, Runs.ended("next")).left().single()
        assertEquals("typed last", systemFiles.read(left.copy).decodeToString())
        assertEquals(null, left.file)
        until("the other runtime let go of it") { texts.made.single().closed }
    }

}
