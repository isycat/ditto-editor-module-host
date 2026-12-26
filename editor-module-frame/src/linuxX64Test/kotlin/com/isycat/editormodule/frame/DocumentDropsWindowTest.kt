@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.frame.x11keys.test_drop
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Files dropped from another program on a native window go to the document in front where it takes them, and open otherwise (EDITOR-139). */
class DocumentDropsWindowTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private class Album(private val note: EditorDocument) : EditorDocument by note {
        val given = mutableListOf<FilePath>()
        override val dropPatterns = listOf("*.png")
        override fun dropped(files: List<FilePath>): Boolean = given.addAll(files)
    }

    @Test
    fun aPictureGoesToTheDocumentInFrontAndANoteOpens() {
        val directory = Disk.temporaryDirectory("document-drops")
        val picture = directory.resolve("cat.png").also { Disk.write(it, byteArrayOf(1)) }
        val note = directory.resolve("Trip.note").also { Disk.write(it, "note: trip".encodeToByteArray()) }
        val state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = testPlatform())
        state.new(NoteModule.NoteType)
        val album = Album(state.front!!).also(state::show)
        val keys = InputRouter(state, TextFocus()) {}
        var failure: Throwable? = null
        var done = false
        var id = 0L
        suspend fun drop(vararg files: FilePath) =
            withContext(Dispatchers.Default) { test_drop(id.toULong(), 450, 300, files.joinToString("") { "file://$it\r\n" }) }
        ComposeNativeFrames().window("Drops", DpSize(900.dp, 600.dp), null, {}, { id = it.id.toLong() }) { quit ->
            EditorWindow(state, EditorProgram("notes", "Notes") {}, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {})
            LaunchedEffect(Unit) {
                try {
                    delay(500)
                    assertEquals(1, drop(picture), "the document takes it")
                    assertEquals(listOf(picture), album.given)
                    assertEquals(null, state.problem)
                    assertEquals(1, drop(note, picture), "the program opens it")
                    withTimeout(10_000) { while (state.front?.title != "Trip.note") delay(10) }
                    assertEquals(listOf(picture), album.given, "a picture dropped with a note is the note's")
                    done = true
                } catch (thrown: Throwable) {
                    failure = thrown
                } finally {
                    quit()
                }
            }
        }
        for (file in listOf(picture, note, directory)) Disk.delete(file)
        failure?.let { throw it }
        assertTrue(done, "the test ran to its end")
    }
}
