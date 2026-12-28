package com.isycat.editormodule.host

import toolkit.files.FilePath
import com.isycat.editormodule.sample.NoteModule
import com.isycat.editormodule.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import toolkit.files.filePath

/**
 * A program on the host alone, as dittoCAD's is: a module installed, its document opened, edited, undone, saved and
 * closed, with no engine's class on the class path.
 */
class HostWithoutEngineTest {
    private val scratch: Path = Files.createTempDirectory("host-without-engine")

    /** Where Save as goes; null as though the dialog were cancelled. */
    private var saveTo: Path? = null

    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = saveTo?.filePath
    }

    private var quit = false

    private val documents = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
        onQuit = { quit = true }, platform = DesktopHost(Dispatchers.Unconfined),
    )

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    @Test
    fun noEngineClassIsOnTheClassPath() {
        for (engine in listOf("sample.project.Project", "sample.scene.World", "sample.editor.engine.ProjectContext", "sample.render.QualityTier")) {
            assertFailsWith<ClassNotFoundException>(engine) { Class.forName(engine) }
        }
    }

    @Test
    fun aDocumentOpensEditsUndoesSavesAndCloses() {
        val file = scratch.resolve("Shopping.note").also { Files.writeString(it, "note: eggs") }
        documents.open(file.filePath)
        val note = documents.front as NoteModule.Note
        assertEquals("Shopping.note", note.title)
        assertSame(note, documents.documentContext.documentInFront)

        note.add("milk")
        note.add("bread")
        assertTrue(documents.unsaved(note))
        note.undo.undo()
        assertEquals("note: eggs milk", note.text)

        documents.save(note)
        assertEquals("note: eggs milk", Files.readString(file))
        assertFalse(documents.unsaved(note))
        assertEquals(listOf(file.filePath), documents.recent)

        documents.close(note)
        assertTrue(note.closed)
        assertNull(documents.front)
        assertTrue(documents.documents.isEmpty())
    }

    @Test
    fun preferencesAreOneTabWithNothingToSaveThatTurnsToThePageAskedForAndOpensAtTheFirstOnceClosed() {
        documents.openPreferences("keyboard")
        documents.turnPreferences("general")
        documents.openPreferences()
        assertEquals("general", documents.preferencesFirst, "asked for no page, at the one the person turned to")
        documents.openPreferences("keyboard")
        assertEquals("keyboard", documents.preferencesFirst)
        val tab = assertIs<PreferencesDocument>(documents.documents.single())
        assertSame<Any?>(tab, documents.front)
        assertNull(documents.worksOn, "it is no document to work on")
        documents.save(tab)
        documents.quit()
        assertNull(documents.asking)
        documents.close(tab)
        assertFalse(documents.preferencesOpen)
        assertNull(documents.preferencesFirst, "opened again as before, at its first page")
    }

    @Test
    fun newMakesADocumentWhereTheProgramSaysSoElseShowsTheStart() {
        fun newIn(makes: Boolean) = HostDocuments(
            "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
            onQuit = {}, platform = DesktopHost(Dispatchers.Unconfined), newMakesDocument = makes,
        ).apply { newDocument() }
        assertTrue(newIn(makes = true).front is NoteModule.Note, "a new note in front")
        assertEquals(null, newIn(makes = false).front, "the start, by default")
    }

    @Test
    fun aNewDocumentAsksWhereAndTakesItsTypesExtension() {
        assertTrue(documents.new(NoteModule.NoteType))
        val note = documents.front as NoteModule.Note
        assertFalse(documents.unsaved(note), "new, as it began: nothing to lose until something is put in it")
        documents.save(note)
        assertTrue(note.untitled, "Save asked where, and nothing was chosen")
        saveTo = scratch.resolve("Plans")
        documents.save(note)
        assertFalse(note.untitled)
        assertEquals(scratch.resolve("Plans.note").filePath, note.file, "a name typed bare takes its type's extension")
        assertEquals("note:", Files.readString(scratch.resolve("Plans.note")))
    }

    @Test
    fun aFileNoTypeTakesSaysWhyAndOneOfItsTypeThatDoesNotReadSaysWhy() {
        val other = scratch.resolve("Picture.png").also { Files.writeString(it, "png") }
        assertEquals(0, documents.openDropped(listOf(other.filePath)))
        assertEquals("Notes opens .note files: Picture.png is none of them", documents.problem)
        val wrong = scratch.resolve("Wrong.note").also { Files.writeString(it, "not a note") }
        documents.open(wrong.filePath)
        assertEquals("Wrong.note could not be opened: it is not a note", documents.problem)
        documents.open(other.filePath)
        assertEquals("Picture.png could not be opened: it is not a type of file this program reads.", documents.problem)
        assertTrue(documents.documents.isEmpty())
    }

    /** A note with pictures: what it is given of those dropped on it, which it takes while it [takes] any. */
    private class Album(private val note: NoteModule.Note, private val takes: Boolean = true) : com.isycat.editormodule.extension.EditorDocument by note {
        val asked = mutableListOf<String>()
        override val dropPatterns = listOf("*.png")
        override fun dropped(files: List<FilePath>): Boolean = takes.also { asked += files.map { it.name } }
    }

    private fun album(takes: Boolean = true): Album {
        documents.new(NoteModule.NoteType)
        return Album(documents.front as NoteModule.Note, takes).also(documents::show)
    }

    private fun scratchFiles(vararg names: String) = names.map { name -> scratch.resolve(name).also { Files.writeString(it, "note:") }.filePath }

    @Test
    fun filesDroppedGoToTheDocumentInFrontThatTakesThem() {
        val album = album()
        assertTrue(documents.dropped(scratchFiles("Cat.PNG", "readme.txt", "dog.png")))
        assertEquals(listOf("Cat.PNG", "dog.png"), album.asked, "those of its patterns alone")
        assertNull(documents.problem)
        assertSame<Any?>(album, documents.front)
    }

    @Test
    fun aFileDroppedThatOpensTakesThoseDroppedWithItFromTheDocument() {
        val album = album()
        assertTrue(documents.dropped(scratchFiles("Trip.note", "cat.png")))
        assertTrue(album.asked.isEmpty(), "the pictures are the opened file's")
        assertEquals("Trip.note", documents.front?.title)
    }

    @Test
    fun filesTheDocumentInFrontDoesNotTakeAreTheProgramsToOpen() {
        val album = album(takes = false)
        assertFalse(documents.dropped(scratchFiles("cat.png")))
        assertEquals(listOf("cat.png"), album.asked)
        assertEquals("Notes opens .note files: cat.png is none of them", documents.problem)
        documents.front = null
        assertFalse(documents.dropped(scratchFiles("cat.png")), "the start takes none")
        assertEquals(listOf("cat.png"), album.asked)
    }

    @Test
    fun quittingAsksAboutUnsavedWorkThenQuits() {
        val file = scratch.resolve("Kept.note").also { Files.writeString(it, "note:") }
        documents.open(file.filePath)
        (documents.front as NoteModule.Note).add("more")
        documents.quit()
        assertFalse(quit, "it asks first")
        documents.discardAsked()
        assertTrue(quit)
        assertEquals("note:", Files.readString(file))
    }

    @Test
    fun workOpenedFromAnotherFormIsKeptInItsTypesOwnThatHoldsItAll() {
        // A type that saves in its own form first, and in another that may hold less.
        val ledgers = object : com.isycat.editormodule.extension.FileDocumentType by NoteModule.NoteType {
            override val id = "test.ledger"
            override val extensions = listOf("ledger", "csv")

            override suspend fun open(context: com.isycat.editormodule.extension.DocumentContext, file: FilePath) =
                NoteModule.Note(context, file, context.files.read(file).decodeToString(), untitled = false)
        }
        val module = object : com.isycat.editormodule.extension.EditorExtension {
            override val id = "test.ledgers"
            override val name = "Ledgers"
            override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

            override fun install(host: com.isycat.editormodule.extension.EditorExtensionHost) = host.files(ledgers)
        }
        val directory = scratch.resolve("recovery")
        val running = HostDocuments(
            "Ledgers", HostExtensions.of(listOf(module)), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
            platform = DesktopHost(Dispatchers.Unconfined), recovery = HostRecovery(directory.filePath, files = toolkit.files.SystemFileStore(Dispatchers.Unconfined)),
        )
        running.open(scratch.resolve("Accounts.csv").also { Files.writeString(it, "note:") }.filePath)
        (running.front as NoteModule.Note).add("unsaved")
        running.keepUnsaved()
        val kept = Files.walk(directory).use { files -> files.filter(Files::isRegularFile).map { it.fileName.toString() }.toList() }
        assertEquals(listOf("ledger"), kept.map { it.substringAfterLast('.') }.filter { it in ledgers.extensions }, "kept: $kept")
    }

    @Test
    fun workACrashedRunLeftComesBackAsItsTypesDocument() {
        val directory = scratch.resolve("recovery")
        val crashed = HostDocuments(
            "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
            platform = DesktopHost(Dispatchers.Unconfined), recovery = HostRecovery(directory.filePath, files = toolkit.files.SystemFileStore(Dispatchers.Unconfined), runs = com.isycat.editormodule.host.Runs.ended("crashed")),
        )
        crashed.new(NoteModule.NoteType)
        (crashed.front as NoteModule.Note).add("unsaved")
        crashed.keepUnsaved()

        val next = HostDocuments(
            "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
            platform = DesktopHost(Dispatchers.Unconfined), recovery = HostRecovery(directory.filePath, files = toolkit.files.SystemFileStore(Dispatchers.Unconfined)),
        )
        assertEquals(listOf("test.note"), next.leftUnsaved.map { it.type })
        next.openLeftUnsaved()
        val note = next.front as NoteModule.Note
        assertEquals("note: unsaved", note.text)
        assertTrue(note.untitled, "Save asks where")
    }
}
