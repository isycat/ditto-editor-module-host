package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.PanelSide
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.Preferences
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import toolkit.files.filePath

/** A program that works in a directory, as an IDE does, with a module's panel docked beside its documents. */
class HostDirectoriesTest {
    private val scratch: Path = Files.createTempDirectory("host-directories")
    private val preferences = Preferences(scratch.resolve("preferences"))

    /** The directory the dialog chooses; null as though it were cancelled. */
    private var chosen: Path? = null

    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: Path?, patterns: List<String>, description: String): Path? = null
        override suspend fun saveFile(title: String, suggested: Path, patterns: List<String>, description: String): Path? = null
        override suspend fun chooseDirectory(title: String, directory: Path?): Path? = chosen
    }

    /** A panel on the left listing the directory, as a file tree does; what it was given to work in, as it last drew. */
    private object Files_ : EditorPanel<PanelPlace> {
        override val id = "FILES"
        override val title = "Files"
        override val icon = toolkit.ui.Icons.Directory
        override val side = PanelSide.LEFT

        @Composable
        override fun Content(place: PanelPlace, modifier: Modifier) {}
    }

    private class FilesModule : EditorExtension {
        override val id = "files"
        override val name = "Files"

        override fun install(host: EditorExtensionHost) {
            host.files(NoteModule.NoteType)
            host.panel(Files_)
        }
    }

    private fun documents(worksWhereOpened: Boolean = false, directoryOf: (Path) -> Path? = { it.parent }) = HostDocuments(
        "Notes", HostExtensions.of(listOf(FilesModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
        preferences = preferences, opensOn = Dispatchers.Unconfined, worksWhereOpened = worksWhereOpened, directoryOf = directoryOf,
    )

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    @Test
    fun aDirectoryOpenedClosesTheDocumentsAndGivesThemAContextOfItsOwn() {
        val documents = documents()
        assertNull(documents.workspace)
        assertNull(documents.documentContext.workspace)
        val directory = Files.createDirectories(scratch.resolve("project"))
        val note = directory.resolve("Shopping.note").also { Files.writeString(it, "note: eggs") }
        documents.open(note)
        val opened = documents.front as NoteModule.Note
        val before = documents.documentContext
        var shared = false
        before.shared(AutoCloseable::class) { AutoCloseable { shared = true } }

        chosen = directory
        documents.chooseDirectory()
        assertEquals(directory.toAbsolutePath().normalize(), documents.workspace)
        assertEquals(documents.workspace?.filePath, documents.documentContext.workspace)
        assertNotSame(before, documents.documentContext)
        assertTrue(shared, "the last directory's context closed what it shared")
        assertTrue(opened.closed)
        assertTrue(documents.documents.isEmpty())
        assertSame(documents.documentContext, documents.panelPlace.documents)
        // Kept for the next run, the latest first.
        assertEquals(listOf(documents.workspace), documents().recentDirectories)
    }

    @Test
    fun aModulesPanelDocksOnTheSideItNamesAndStaysWhereItIsMoved() {
        val documents = documents()
        val panel = documents.docks.panels.single()
        assertSame(Files_, panel.panel)
        assertEquals(Dock.LEFT, documents.docks.dockOf(panel))
        documents.docks.moveTo(panel, Dock.RIGHT)
        documents.docks.keep()
        val again = documents()
        assertEquals(Dock.RIGHT, again.docks.dockOf(again.docks.panels.single()))
    }

    @Test
    fun aPreviewTabIsTakenOverByTheNextUnlessEditedOrKept() {
        val documents = documents()
        fun note(name: String) = scratch.resolve(name).also { Files.writeString(it, "note: $name") }
        val first = note("a.note")
        val second = note("b.note")
        val third = note("c.note")
        val fourth = note("d.note")
        documents.preview(first)
        val a = documents.front!!
        assertTrue(documents.previews(a))
        documents.preview(second)
        val b = documents.front!!
        assertTrue(a.let { it is NoteModule.Note && it.closed }, "the first preview gave its tab up")
        assertEquals(listOf(b), documents.documents.toList())
        // Edited, it keeps its tab.
        (b as NoteModule.Note).add("milk")
        documents.preview(third)
        val c = documents.front!!
        assertEquals(listOf(b, c), documents.documents.toList())
        // Kept, as a double click keeps it.
        documents.keep(third)
        documents.preview(fourth)
        assertEquals(3, documents.documents.size)
    }

    @Test
    fun aReplacedDocumentsTabKeepsItsPlace() {
        val documents = documents()
        val files = listOf("a.note", "b.note", "c.note").map { name -> scratch.resolve(name).also { Files.writeString(it, "note: $name") } }
        files.forEach { documents.open(it) }
        val (_, b, _) = documents.documents.toList()
        val renamed = scratch.resolve("b2.note").also { Files.writeString(it, "note: b") }
        val moved = kotlinx.coroutines.runBlocking { NoteModule.NoteType.open(documents.documentContext, renamed.filePath) }
        documents.replace(b, moved)
        assertEquals(listOf("a.note", "b2.note", "c.note"), documents.documents.map { it.title })
        assertSame(moved, documents.front)
        assertTrue((b as NoteModule.Note).closed)
    }

    @Test
    fun aFileOpenedFirstWorksInTheDirectoryTheProgramNamesForIt() {
        val project = Files.createDirectories(scratch.resolve("project"))
        val notes = Files.createDirectories(project.resolve("notes"))
        val note = notes.resolve("Shopping.note").also { Files.writeString(it, "note: eggs") }
        val own = documents(worksWhereOpened = true)
        own.open(note)
        assertEquals(notes.toAbsolutePath().normalize(), own.workspace, "its own directory, where the program names none")
        assertEquals("Shopping.note", own.front?.title)
        val named = documents(worksWhereOpened = true, directoryOf = { project.toAbsolutePath().normalize() })
        named.open(note)
        assertEquals(project.toAbsolutePath().normalize(), named.workspace)
        assertEquals("Shopping.note", named.front?.title)
        // A program that names none for a file works in none, and the file opens alone.
        val none = documents(worksWhereOpened = true, directoryOf = { null })
        none.open(note)
        assertNull(none.workspace)
        assertEquals("Shopping.note", none.front?.title)
    }
}
