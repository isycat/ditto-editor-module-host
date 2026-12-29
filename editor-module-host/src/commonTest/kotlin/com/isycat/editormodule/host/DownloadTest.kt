package com.isycat.editormodule.host

import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.sample.NoteModule
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore

/** A document handed to the person as a download: what Save would write, with nothing saved. */
class DownloadTest {
    private class Page(override val downloads: Boolean = true) : HostPlatform {
        val memory = MemoryFiles()

        /** The page's files, where nothing can be written, as in a browser that can't: a download needs none written. */
        override val files: FileStore = object : FileStore by memory {
            override suspend fun write(file: FilePath, bytes: ByteArray) = throw FileProblem("no writing here")
        }
        override val opening: CoroutineContext = Dispatchers.Unconfined
        val downloaded = ArrayList<Pair<String, String>>()
        var refuses: String? = null

        override suspend fun filesOf(directory: FilePath, going: () -> Boolean) = memory.files.keys.toList()
        override fun reveal(file: FilePath, failed: (String) -> Unit) = failed("none")
        override fun documentsDirectory(): FilePath = FilePath.of("/")
        override suspend fun download(name: String, bytes: ByteArray) {
            refuses?.let { throw FileProblem(it) }
            downloaded += name to bytes.decodeToString()
        }
    }

    private fun documents(page: Page) =
        HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = page)

    private val file = FilePath.of("/notes/today.note")

    private fun opened(page: Page): HostDocuments {
        page.memory.files[file] = "note: a".encodeToByteArray()
        return documents(page).also { it.open(file) }
    }

    @Test
    fun aDownloadHoldsUnsavedWorkAndSavesNothing() {
        val page = Page()
        val state = opened(page)
        val note = state.front as NoteModule.Note
        note.add("b")
        state.download(note)
        assertEquals(listOf("today.note" to "note: a b"), page.downloaded)
        assertNull(state.problem)
        assertTrue(note.dirty, "still unsaved")
        assertEquals(file, note.file)
        assertEquals(mapOf(file to "note: a"), page.memory.files.mapValues { it.value.decodeToString() }, "its file as it was, and no other")
    }

    @Test
    fun aDocumentNeverSavedDownloadsUnderItsTitle() {
        val page = Page()
        val state = documents(page)
        state.new(NoteModule.NoteType)
        val note = state.front as NoteModule.Note
        note.add("b")
        state.download(note)
        assertEquals(1, page.downloaded.size)
        assertEquals("Untitled.note", page.downloaded.single().first)
        assertTrue(note.untitled && note.dirty)
    }

    @Test
    fun aDocumentsContentIsAsItStoodAndChangesNothing() = runTest {
        val page = Page()
        val state = opened(page)
        val note = state.front as NoteModule.Note
        note.add("b")
        assertTrue(state.hasContent(note))
        val content = state.contentOf(note)
        note.add("c")
        assertEquals(mapOf("today.note" to "note: a b"), content().mapValues { it.value.decodeToString() })
        assertTrue(note.dirty, "still unsaved")
        assertEquals(mapOf(file to "note: a"), page.memory.files.mapValues { it.value.decodeToString() })
    }

    @Test
    fun aFailureSaysWhy() {
        val page = Page().apply { refuses = "no room" }
        val state = opened(page)
        state.download(state.front!!)
        assertTrue("no room" in assertNotNull(state.problem), state.problem)
    }

    @Test
    fun aPlatformWithNoDownloadsDoesNothing() {
        val page = Page(downloads = false)
        val state = opened(page)
        state.download(state.front!!)
        assertTrue(page.downloaded.isEmpty())
    }

    /** One that writes its own file alone has no content to give but that file's. */
    @Test
    fun aDocumentThatWritesItsOwnFileDownloadsItOnceSaved() {
        val page = Page()
        val state = opened(page)
        val own = object : EditorDocument by state.front!! {
            override var dirty = true
            override fun snapshot(): DocumentSnapshot? = null
        }
        state.show(own)
        state.download(own)
        assertTrue(page.downloaded.isEmpty())
        assertTrue(state.problemWarns, "it says to save first")
        own.dirty = false
        state.download(own)
        assertEquals(listOf("today.note" to "note: a"), page.downloaded)
        assertNull(state.problem)
    }

    /** As one that writes beside its file, through a work file it moves in place. */
    @Test
    fun everyFileASnapshotWritesIsDownloaded() {
        val page = Page()
        val state = opened(page)
        val several = object : EditorDocument by state.front!! {
            override fun snapshot() = object : DocumentSnapshot {
                override suspend fun write(files: FileStore, file: FilePath) {
                    assertNull(files.kind(file), "nothing is there yet")
                    val work = files.temporaryDirectory("work")
                    files.write(work.resolve("scratch"), "left".encodeToByteArray())
                    files.write(work.resolve("part"), "whole".encodeToByteArray())
                    files.write(file.sibling("picture.png"), "picture".encodeToByteArray())
                    files.move(work.resolve("part"), file)
                }
                override fun savedAs(file: FilePath) = error("nothing was saved")
            }
        }
        state.show(several)
        state.download(several)
        assertEquals(listOf("today.note" to "whole", "picture.png" to "picture"), page.downloaded)
    }

    @Test
    fun filesWrittenAsideAreReadBackOverThoseBelow() = runTest {
        val below = MemoryFiles()
        below.files[FilePath.of("/a/one")] = "1".encodeToByteArray()
        below.files[FilePath.of("/a/two")] = "2".encodeToByteArray()
        val aside = WrittenAside(below)
        aside.write(FilePath.of("/a/b/three"), "3".encodeToByteArray())
        aside.delete(FilePath.of("/a/one"))
        assertEquals(listOf("/a/b", "/a/two"), aside.entries(FilePath.of("/a")).map { it.path.text }.sorted())
        assertNull(aside.kind(FilePath.of("/a/one")))
        aside.move(FilePath.of("/a"), FilePath.of("/c"))
        assertEquals(mapOf("/c/two" to "2", "/c/b/three" to "3"), aside.taken().map { (path, bytes) -> path.text to bytes.decodeToString() }.toMap())
        assertEquals(setOf("/a/one", "/a/two"), below.files.keys.map { it.text }.toSet(), "those below as they were")
    }
}
