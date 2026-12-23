@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import com.isycat.editormodule.Command
import com.isycat.editormodule.host.BrowserHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.systemHost
import com.isycat.editormodule.sample.NoteModule
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlinx.coroutines.test.runTest
import toolkit.files.BrowserFileStore
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore

/** A page's program on files of its own kind: what it opens, keeps and saves goes through them, by documents it makes itself. */
class OwnPlatformTest {
    /** Files held in memory over the origin's, which none of these calls reach. */
    private class Kept : FileStore by BrowserFileStore {
        val written = LinkedHashMap<String, ByteArray>()

        override suspend fun read(file: FilePath): ByteArray = written.getValue(file.text)
        override suspend fun write(file: FilePath, bytes: ByteArray) {
            written[file.text] = bytes
        }
        override suspend fun kind(path: FilePath): FileKind? = if (path.text in written) FileKind.FILE else null
    }

    private val kept = Kept()
    private val platform = object : BrowserHost() {
        override val files: FileStore get() = kept
    }

    @Test
    fun aFileFromTheComputerIsKeptWholeInTheProgramsOwnFiles() = runTest {
        // More than crosses into the program at once (WebBytes), and every value a byte has.
        val size = 200_000
        val computer = BrowserComputerFiles(platform)
        val first = computer.keep(ComputerFile("Plans.note", pageFile("Plans.note", size)))
        assertEquals("/Plans.note", first.text)
        assertContentEquals(ByteArray(size) { (it % 251).toByte() }, kept.written.getValue("/Plans.note"))
        val second = computer.keep(ComputerFile("Plans.note", pageFile("Plans.note", 0)))
        assertEquals("/Plans 2.note", second.text, "a name taken there is not written over")
        assertEquals(0, kept.written.getValue("/Plans 2.note").size)
        assertEquals(size, kept.written.getValue("/Plans.note").size)
    }

    @Test
    fun thePageRunsOnTheProgramsPlatformAndDocuments() = runTest {
        class Own(session: com.isycat.editormodule.host.EditorSession) : HostDocuments(
            session.program.name, session.extensions, session.log, session.dialogs, session.scope, settings = session.settings, platform = session.platform,
        )
        val program = EditorProgram("own", "Own") {}
        val settings = HostSettings<Command>(null, Command.STANDARD, EditorProgram.SCOPES)
        val session = pageSession(program, listOf(NoteModule()), backgroundScope, BrowserDialogs(platform), settings, platform, ::Own)
        assertEquals<Any>(Own::class, session.documents::class)
        assertSame(platform, session.documents.platform)
        assertSame(settings, session.settings)
        // Without its own, as before: the origin's files and the host's documents.
        val plain = pageSession(program, listOf(NoteModule()), backgroundScope, BrowserDialogs(systemHost), settings, systemHost) { it.standardDocuments() }
        assertSame(systemHost, plain.documents.platform)
        assertEquals<Any>(HostDocuments::class, plain.documents::class)
    }
}

/** A file as the browser hands one over, [size] bytes counting up from 0 to 250 over and over. */
private fun pageFile(name: String, size: Int): JsAny = js("new File([Uint8Array.from({ length: size }, (_, i) => i % 251)], name)")
