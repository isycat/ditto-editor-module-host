package com.isycat.editormodule.host

import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.SaveType
import com.isycat.editormodule.sample.NoteModule
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore

/** A document that can be saved as one file or as a project's directory ([FileDocumentType.saveTypes]). */
class SaveTypesTest {
    private val file = SaveType("One file", listOf("note", "notes"), "To send and to keep")
    private val project = SaveType("Project directory (for git)", emptyList(), "A file for each part")

    /** Notes that are saved as either; a directory holds one in its `text` file. */
    private inner class Notes : FileDocumentType by NoteModule.NoteType {
        var types = listOf(file, project)
        override val saveTypes: List<SaveType> get() = types
        override val saveTitle = "Save note"
        override fun new(context: com.isycat.editormodule.extension.DocumentContext): EditorDocument = NoteModule.NoteType.new(context)
    }

    private class Disk(val memory: MemoryFiles = MemoryFiles(), val directories: Set<FilePath> = emptySet()) : HostPlatform {
        override val files: FileStore = object : FileStore by memory {
            override suspend fun kind(path: FilePath): FileKind? = if (path in directories) FileKind.DIRECTORY else memory.kind(path)
        }
        override val opening: CoroutineContext = Dispatchers.Unconfined
        override val downloads = true
        val downloaded = ArrayList<String>()
        override suspend fun download(name: String, bytes: ByteArray) { downloaded += name }
        override suspend fun filesOf(directory: FilePath, going: () -> Boolean) = memory.files.keys.toList()
        override fun reveal(file: FilePath, failed: (String) -> Unit) = failed("none")
        override fun documentsDirectory(): FilePath = FilePath.of("/")
    }

    /** Dialogs that answer with [answer], and keep what they were asked. */
    private class Asked(var answer: (List<SaveType>) -> SaveChoice?) : HostDialogs {
        var title: String? = null
        var first: SaveType? = null
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = error("the types were not asked for")
        override suspend fun saveAs(title: String, suggested: FilePath, types: List<SaveType>, type: SaveType): SaveChoice? {
            this.title = title
            first = type
            return answer(types)
        }
    }

    private fun documents(dialogs: HostDialogs, disk: Disk = Disk(), notes: Notes = Notes()): HostDocuments {
        val module = object : EditorExtension by NoteModule() {
            override fun install(host: EditorExtensionHost) = host.files(notes)
        }
        return HostDocuments("Notes", HostExtensions.of(listOf(module)), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = disk).also { it.new(notes) }
    }

    @Test
    fun aDirectoryIsWrittenUnderTheNameGivenWithNoEnding() {
        val disk = Disk()
        val dialogs = Asked { SaveChoice(FilePath.of("/work/diary"), project) }
        val state = documents(dialogs, disk)
        state.saveAs(state.front!!)
        assertNull(state.problem)
        assertEquals("Save note", dialogs.title)
        assertSame(file, dialogs.first, "a new document starts on the first")
        assertEquals(setOf(FilePath.of("/work/diary")), disk.memory.files.keys)
        assertEquals(FilePath.of("/work/diary"), state.front!!.file)
        state.saveAs(state.front!!)
        assertSame(project, dialogs.first, "one saved as a project starts on that")
        state.download(state.front!!)
        assertEquals(listOf("diary.note"), disk.downloaded, "a copy of it is one file")
    }

    @Test
    fun aFileGetsItsTypesEndingWhereItHasNone() {
        for ((typed, written) in listOf("/diary" to "/diary.note", "/diary.notes" to "/diary.notes", "/v1.2" to "/v1.2.note")) {
            val disk = Disk()
            val state = documents(Asked { SaveChoice(FilePath.of(typed), file) }, disk)
            state.saveAs(state.front!!)
            assertEquals(setOf(FilePath.of(written)), disk.memory.files.keys)
        }
    }

    @Test
    fun theTypesAreAskedForEachTime() {
        val notes = Notes()
        val dialogs = Asked { null }
        val state = documents(dialogs, notes = notes)
        state.save(state.front!!)
        notes.types = listOf(project, file)
        state.save(state.front!!)
        assertSame(project, dialogs.first)
        assertTrue(state.front!!.untitled, "nothing was chosen, nothing is saved")
    }

    @Test
    fun aProjectsDirectoryOpensAsItsType() {
        val directory = FilePath.of("/work/diary")
        val disk = Disk(directories = setOf(directory)).apply { memory.files[directory] = "note: a".encodeToByteArray() }
        val state = documents(Asked { null }, disk)
        state.open(directory)
        assertNull(state.problem)
        assertEquals(directory, state.front!!.file)
    }

    /** Dialogs that know no types ask for a file, and tell by its ending. */
    @Test
    fun dialogsWithoutTypesTellByTheEnding() {
        var asked = emptyList<String>()
        val plain = object : HostDialogs {
            override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
            override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath {
                asked = patterns
                return FilePath.of("/diary")
            }
        }
        val disk = Disk()
        val state = documents(plain, disk)
        state.saveAs(state.front!!)
        assertEquals(listOf("*.note", "*.notes"), asked)
        assertEquals(setOf(FilePath.of("/diary.note")), disk.memory.files.keys)
    }
}
