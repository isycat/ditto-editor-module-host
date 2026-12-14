package com.isycat.editormodule.host

import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A program giving its modules a wider context than the host's own, as a game editor gives its project too. */
class ModuleContextTest {
    /** The program's context: the host's, with what the program adds. */
    private class Wider(host: DocumentContext) : DocumentContext by host

    /** Notes, saying which context they were made with. */
    private object Typed : FileDocumentType by NoteModule.NoteType {
        var given: DocumentContext? = null

        override fun new(context: DocumentContext): EditorDocument? {
            given = context
            return NoteModule.NoteType.new(context)
        }

        override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument? {
            given = context
            return NoteModule.NoteType.open(context, file)
        }
    }

    private class Notes : EditorExtension {
        override val id = "notes"
        override val name = "Notes"
        override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

        override fun install(host: EditorExtensionHost) = host.files(Typed)
    }

    private class Program : HostDocuments(
        "Notes", HostExtensions.of(listOf(Notes())), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined),
        platform = DesktopHost(Dispatchers.Unconfined),
    ) {
        override val moduleContext: DocumentContext get() = Wider(documentContext)
    }

    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
        override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? = null
    }

    @Test
    fun documentsAreMadeWithTheProgramsContext() {
        val program = Program()
        Typed.given = null
        assertTrue(program.new(Typed))
        assertIs<Wider>(Typed.given)
        assertSame(program.documents.single(), program.front)
    }

    @Test
    fun panelsWorkInTheProgramsContext() {
        assertIs<Wider>(Program().panelPlace.documents)
    }
}
