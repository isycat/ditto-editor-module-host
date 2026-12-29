package com.isycat.editormodule.frame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A bug report names the file of the project that shows, and holds none that closed (EDITOR-47). */
@OptIn(ExperimentalTestApi::class)
class ReportedDocumentsTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private fun documents() = HostDocuments("Notes", HostExtensions(), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))

    @Test
    fun reportsTellOfTheProjectThatShows() = runComposeUiTest {
        val first = documents()
        val second = documents()
        var open by mutableStateOf<HostDocuments?>(first)
        var visible by mutableStateOf(true)
        setContent { open?.let { ReportsTellOf(it, visible) } }
        waitForIdle()
        assertSame(first, ReportedDocuments.shown)
        open = second
        waitForIdle()
        assertSame(second, ReportedDocuments.shown)
        visible = false
        waitForIdle()
        assertNull(ReportedDocuments.shown, "one made ahead is not told of before it shows")
        visible = true
        waitForIdle()
        assertSame(second, ReportedDocuments.shown)
        open = null
        waitForIdle()
        assertNull(ReportedDocuments.shown, "nothing holds a closed project's documents")
    }

    @Test
    fun theDocumentInFrontIsOfferedWithItsUnsavedWork() = kotlinx.coroutines.test.runTest {
        val state = HostDocuments(
            "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
        )
        assertNull(state.feedbackDocument(), "nothing is open")
        state.new(NoteModule.NoteType)
        (state.front as NoteModule.Note).add("b")
        val sent = assertNotNull(state.feedbackDocument()).take()()
        assertEquals("Untitled.note", sent.keys.single())
        assertTrue("b" in sent.values.single().decodeToString())
    }
}
