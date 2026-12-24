package com.isycat.editormodule.host

import com.isycat.editormodule.Log
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A document the program keeps open itself, as a game editor its environment ([HostDocuments.pin]). */
class PinnedDocumentsTest {
    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
        override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? = null
    }

    private fun documents() = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined),
        platform = DesktopHost(Dispatchers.Unconfined),
    )

    @Test
    fun aPinnedDocumentComesFirstAndStaysOpen() {
        val state = documents()
        assertTrue(state.new(NoteModule.NoteType))
        val other = state.front!!
        val home = NoteModule.NoteType.new(state.moduleContext)
        state.pin(home)
        assertEquals(listOf(home, other), state.documents.toList())
        assertEquals(home, state.front)
        assertFalse(state.closes(home))
        state.close(home)
        state.documentContext.close(home)
        state.openDirectory(FilePath.of("elsewhere"))
        assertEquals(listOf(home), state.documents.toList())
    }

    @Test
    fun anotherPinnedDocumentComesAfterThosePinned() {
        val state = documents()
        assertTrue(state.new(NoteModule.NoteType))
        val other = state.front!!
        val (first, second, third) = List(3) { NoteModule.NoteType.new(state.moduleContext) }
        state.pin(first)
        state.pin(second)
        assertEquals(listOf(first, second, other), state.documents.toList())
        // The person drags the first pinned to the end.
        state.documents.remove(first)
        state.documents.add(first)
        state.pin(third)
        assertEquals(listOf(second, other, first, third), state.documents.toList())
    }

    @Test
    fun theProgramClosesItItself() {
        val state = documents()
        val home = NoteModule.NoteType.new(state.moduleContext)
        state.pin(home)
        state.open.drop(home)
        assertTrue(state.documents.isEmpty())
        assertTrue(state.pinned.isEmpty())
    }
}
