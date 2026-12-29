package com.isycat.editormodule.host

import kotlin.test.assertFalse
import toolkit.files.FilePath
import com.isycat.editormodule.sample.NoteModule
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
        override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? = chosen?.filePath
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

    private class FilesModule(private val panel: EditorPanel<PanelPlace> = Files_) : EditorExtension {
        override val id = "files"
        override val name = "Files"
        override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

        override fun install(host: EditorExtensionHost) {
            host.files(NoteModule.NoteType)
            host.panel(panel)
        }
    }

    private fun documents(
        worksWhereOpened: Boolean = false,
        directoryOf: (FilePath) -> FilePath? = { it.parent },
        opening: kotlin.coroutines.CoroutineContext = Dispatchers.Unconfined,
        panel: EditorPanel<PanelPlace> = Files_,
    ) = HostDocuments(
        "Notes", HostExtensions.of(listOf(FilesModule(panel))), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
        preferences = preferences, platform = DesktopHost(opening), worksWhereOpened = worksWhereOpened, directoryOf = directoryOf,
    )

    /** Where files are read, here at once on the caller's thread, saying while it runs something there. */
    private class Opening : kotlinx.coroutines.CoroutineDispatcher() {
        var running = false
            private set

        override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
            val was = running
            running = true
            try {
                block.run()
            } finally {
                running = was
            }
        }
    }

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
        documents.open(note.filePath)
        val opened = documents.front as NoteModule.Note
        val before = documents.documentContext
        var shared = false
        before.shared(AutoCloseable::class) { AutoCloseable { shared = true } }

        chosen = directory
        documents.chooseDirectory()
        assertEquals(directory.filePath, documents.workspace)
        assertEquals(documents.workspace, documents.documentContext.workspace)
        assertNotSame(before, documents.documentContext)
        assertTrue(shared, "the last directory's context closed what it shared")
        assertTrue(opened.closed)
        assertTrue(documents.documents.isEmpty())
        assertSame(documents.documentContext, documents.panelPlace.documents)
        // Kept for the next run, the latest first.
        assertEquals(listOf(documents.workspace), documents().recentDirectories)
    }

    /** A tree of files shows with none open once there is a directory, not at the start before; and its document can ask for one. */
    @Test
    fun aPanelShowsAloneByWhereItWorks() {
        val tree = object : EditorPanel<PanelPlace> by Files_ {
            override fun showsAlone(place: PanelPlace): Boolean = place.documents.workspace != null
        }
        val module = object : EditorExtension {
            override val id = "tree"
            override val name = "Tree"
            override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

            override fun install(host: EditorExtensionHost) {
                host.files(NoteModule.NoteType)
                host.panel(tree)
            }
        }
        val documents = HostDocuments("Notes", HostExtensions.of(listOf(module)), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        val panel = documents.docks.panels.single()
        fun entries() = hostMenu(documents, EditorProgram("notes", "Notes") {}) {}.map { it.label }
        assertFalse(documents.docks.visible(panel), "the start, with no directory")
        assertFalse(documents.docks.paneShown(Pane.LEFT))
        assertFalse("Hide the left panels" in entries())
        // Its key does nothing there, and leaves the pane as it was for when there is something in it.
        assertFalse(perform(documents, com.isycat.editormodule.Command.LEFT_PANELS))

        val note = Files.writeString(Files.createDirectories(scratch.resolve("project")).resolve("Shopping.note"), "note: eggs")
        documents.open(note.filePath)
        assertTrue(documents.docks.visible(panel), "beside a file with no directory open")
        documents.documentContext.chooseDirectory()
        assertNull(documents.workspace, "none chosen")
        chosen = note.parent
        documents.documentContext.chooseDirectory()
        assertEquals(note.parent.filePath, documents.workspace)
        assertNull(documents.front)
        assertTrue(documents.docks.visible(panel), "a directory with no file open")
        assertTrue(documents.docks.paneShown(Pane.LEFT))
        assertTrue("Hide the left panels" in entries())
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

    private open class Plain(override val title: String, override val editor: String? = null) : com.isycat.editormodule.extension.EditorDocument {
        override val file: FilePath? = null
        override val dirty = false
        override val undo = toolkit.ui.model.UndoStack()
        override suspend fun saveAndWait(): com.isycat.editormodule.extension.SaveOutcome = com.isycat.editormodule.extension.SaveOutcome.Saved
        override fun perform(command: com.isycat.editormodule.Command): Boolean = false

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    private class Drawing(title: String) : Plain(title)

    @Test
    fun eachEditorKeepsItsOwnLayoutAndTheTabsStayTheWindows() {
        val documents = documents()
        val panel = documents.docks.panels.single()
        val code = Plain("Main.kt", editor = "code")
        val moreCode = Plain("Other.kt", editor = "code")
        val drawing = Drawing("Sky.drawing")
        documents.show(code)
        documents.docks.moveTo(panel, Dock.RIGHT)
        documents.docks.rightWidth = 500.dp
        documents.show(drawing)
        assertEquals(Dock.LEFT, documents.docks.dockOf(panel), "another editor's layout starts as the default")
        documents.docks.showPane(Pane.LEFT, false)
        documents.show(moreCode)
        assertEquals(Dock.RIGHT, documents.docks.dockOf(panel), "a document of the same editor shares its layout")
        assertEquals(500.dp, documents.docks.rightWidth)
        assertTrue(Pane.LEFT !in documents.docks.hidden, "what each hides is its own")
        assertEquals<List<Any>>(listOf(code, drawing, moreCode), documents.documents.toList(), "the tabs are the window's, whichever is in front")
        documents.docks.keep()

        val again = documents()
        val drawn = Drawing("Sky.drawing")
        again.show(drawn)
        assertTrue(Pane.LEFT in again.docks.hidden, "kept for the next run, by editor")
        again.show(Plain("Main.kt", editor = "code"))
        assertEquals(Dock.RIGHT, again.docks.dockOf(again.docks.panels.single()))
        assertEquals(500.dp, again.docks.rightWidth)
    }

    @Test
    fun aProgramSizesThePanesOfEachEditorUntilThePersonHas() {
        val documents = documents()
        documents.docks.sizes = { editor -> DockSizes(right = if (editor == null) 300.dp else if (editor == "code") 313.dp else 280.dp) }
        assertEquals(300.dp, documents.docks.rightWidth)
        documents.show(Plain("Main.kt", editor = "code"))
        assertEquals(313.dp, documents.docks.rightWidth, "the first editor has its own, nothing being dragged yet")
        documents.docks.rightWidth = 500.dp
        documents.show(Drawing("Sky.drawing"))
        assertEquals(280.dp, documents.docks.rightWidth)
        documents.show(Plain("Other.kt", editor = "code"))
        assertEquals(500.dp, documents.docks.rightWidth)
    }

    @Test
    fun aProgramClosesPanesInSomeEditorsUntilThePersonOpensThem() {
        val console = object : EditorPanel<PanelPlace> by Files_ {
            override val side = PanelSide.BOTTOM
        }
        fun closing() = documents(panel = console).apply { docks.closed = { if (it == "Drawing") setOf(Pane.BOTTOM) else emptySet() } }
        val documents = closing()
        val docks = documents.docks
        fun entries() = hostMenu(documents, EditorProgram("notes", "Notes") {}) {}.map { it.label }
        val drawing = Drawing("Sky.drawing")
        val code = Plain("Main.kt", editor = "code")
        documents.show(drawing)
        assertFalse(docks.paneShown(Pane.BOTTOM), "the first editor too")
        assertTrue("Show the bottom panels" in entries())
        documents.show(code)
        assertTrue(docks.paneShown(Pane.BOTTOM))
        assertTrue("Hide the bottom panels" in entries())
        assertTrue(perform(documents, com.isycat.editormodule.Command.BOTTOM_PANELS))
        assertFalse(docks.paneShown(Pane.BOTTOM))
        documents.show(drawing)
        assertTrue(perform(documents, com.isycat.editormodule.Command.BOTTOM_PANELS))
        assertTrue(docks.paneShown(Pane.BOTTOM))
        docks.keep()

        val again = closing()
        again.show(Drawing("Sea.drawing"))
        assertTrue(again.docks.paneShown(Pane.BOTTOM), "opened there by the person")
        again.show(Plain("Main.kt", editor = "code"))
        assertFalse(again.docks.paneShown(Pane.BOTTOM), "and closed here")
    }

    /** A designed document's panes have other sizes while it shows as its code, and what is dragged is kept for each. */
    @Test
    fun aProgramSizesThePanesOverCodeApartFromDesign() {
        val designer = object : EditorPanel<PanelPlace> by Files_ {
            override fun designs(document: com.isycat.editormodule.extension.EditorDocument) = document is Drawing
        }
        fun sized() = documents(panel = designer).apply {
            docks.sizes = { DockSizes(left = 250.dp) }
            docks.codeSizes = { DockSizes(left = 420.dp) }
        }
        val documents = sized()
        val docks = documents.docks
        val designed = Drawing("Sky.drawing")
        val other = Drawing("Sea.drawing")
        documents.show(other)
        documents.show(designed)
        assertEquals(250.dp, docks.leftWidth)
        docks.design(designed, false)
        assertEquals(420.dp, docks.leftWidth)
        docks.leftWidth = 500.dp
        docks.bottomHeight = 333.dp
        docks.design(designed, true)
        assertEquals(250.dp, docks.leftWidth, "dragged over code, not in design")
        docks.leftWidth = 260.dp
        docks.design(designed, false)
        assertEquals(500.dp to 333.dp, docks.leftWidth to docks.bottomHeight)
        documents.show(other)
        assertEquals(260.dp, docks.leftWidth, "the other one is in design still")
        documents.show(designed)
        assertEquals(500.dp, docks.leftWidth)
        documents.show(Plain("Main.kt", editor = "code"))
        assertEquals(250.dp, docks.leftWidth, "no panel designs it, so it has no code of its own to show")
        documents.show(designed)
        assertEquals(500.dp, docks.leftWidth)
        docks.keep()
        assertEquals(500.dp, docks.leftWidth, "keeping moves nothing")

        val again = sized()
        val drawn = Drawing("Sky.drawing")
        again.show(drawn)
        assertEquals(260.dp, again.docks.leftWidth)
        again.docks.design(drawn, false)
        assertEquals(500.dp, again.docks.leftWidth)
        again.docks.reset()
        assertEquals(420.dp, again.docks.leftWidth)
        again.docks.design(drawn, true)
        assertEquals(250.dp, again.docks.leftWidth, "put back in both")
    }

    @Test
    fun thePanelsStayAsTheyAreAsTheLastDocumentClosesAndTheNextOpens() {
        val documents = documents()
        // Made wider at the start, before any document: the first keeps it so.
        documents.docks.leftWidth = 400.dp
        val code = Plain("Main.kt", editor = "code")
        documents.show(code)
        assertEquals(400.dp, documents.docks.leftWidth)
        documents.docks.leftWidth = 500.dp
        documents.close(code)
        assertNull(documents.front)
        assertEquals(500.dp, documents.docks.leftWidth, "the last document closed: nothing moves")
        documents.docks.leftWidth = 600.dp
        documents.show(Plain("Other.kt", editor = "code"))
        assertEquals(600.dp, documents.docks.leftWidth, "nor as the next opens")
        documents.close(documents.front!!)
        documents.docks.keep()

        val again = documents()
        assertEquals(600.dp, again.docks.leftWidth, "the next run starts so, with no document")
        again.show(Drawing("Sky.drawing"))
        assertEquals(Docks.DEFAULT_LEFT, again.docks.leftWidth, "another editor's layout is its own")
        again.show(Plain("Main.kt", editor = "code"))
        assertEquals(600.dp, again.docks.leftWidth)
    }

    @Test
    fun aPreviewTabIsTakenOverByTheNextUnlessEditedOrKept() {
        val documents = documents()
        fun note(name: String) = scratch.resolve(name).also { Files.writeString(it, "note: $name") }
        val first = note("a.note")
        val second = note("b.note")
        val third = note("c.note")
        val fourth = note("d.note")
        documents.preview(first.filePath)
        val a = documents.front!!
        assertTrue(documents.previews(a))
        documents.preview(second.filePath)
        val b = documents.front!!
        assertTrue(a.let { it is NoteModule.Note && it.closed }, "the first preview gave its tab up")
        assertEquals(listOf(b), documents.documents.toList())
        // Edited, it keeps its tab.
        (b as NoteModule.Note).add("milk")
        documents.preview(third.filePath)
        val c = documents.front!!
        assertEquals(listOf(b, c), documents.documents.toList())
        // Kept, as a double click keeps it.
        documents.keep(third.filePath)
        documents.preview(fourth.filePath)
        assertEquals(3, documents.documents.size)
    }

    @Test
    fun aReplacedDocumentsTabKeepsItsPlace() {
        val documents = documents()
        val files = listOf("a.note", "b.note", "c.note").map { name -> scratch.resolve(name).also { Files.writeString(it, "note: $name") } }
        files.forEach { documents.open(it.filePath) }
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
        own.open(note.filePath)
        assertEquals(notes.filePath, own.workspace, "its own directory, where the program names none")
        assertEquals("Shopping.note", own.front?.title)
        val named = documents(worksWhereOpened = true, directoryOf = { project.filePath })
        named.open(note.filePath)
        assertEquals(project.filePath, named.workspace)
        assertEquals("Shopping.note", named.front?.title)
        // A program that names none for a file works in none, and the file opens alone.
        val none = documents(worksWhereOpened = true, directoryOf = { null })
        none.open(note.filePath)
        assertNull(none.workspace)
        assertEquals("Shopping.note", none.front?.title)
    }

    @Test
    fun theDirectoryAFileOpenedFirstWorksInIsFoundWhereFilesAreReadNeverOnTheInterfacesThread() {
        val project = Files.createDirectories(scratch.resolve("project"))
        val note = project.resolve("Shopping.note").also { Files.writeString(it, "note: eggs") }
        val opening = Opening()
        var foundWhereRead: Boolean? = null
        val documents = documents(worksWhereOpened = true, opening = opening, directoryOf = { file -> foundWhereRead = opening.running; file.parent })
        documents.open(note.filePath)
        assertEquals(true, foundWhereRead, "looked for where files are read (it may read the disk)")
        assertEquals(project.filePath, documents.workspace)
        assertEquals("Shopping.note", documents.front?.title)
        // One whose directory cannot be found opens alone.
        val failing = documents(worksWhereOpened = true, directoryOf = { error("the disk is gone") })
        failing.open(note.filePath)
        assertNull(failing.workspace)
        assertEquals("Shopping.note", failing.front?.title)
    }
}
