@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import com.isycat.editormodule.Carried
import com.isycat.editormodule.CarryTarget
import com.isycat.editormodule.DropEffect
import com.isycat.editormodule.LetGo
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.frame.x11keys.test_drop
import com.isycat.editormodule.frame.x11keys.test_let_go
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

    /** Takes anything let go on it as a link, but at the window's left edge. */
    private class Table(private val note: EditorDocument) : EditorDocument by note, CarryTarget {
        var over: Offset? = null
        var known: String? = null
        var given: String? = null
        var lefts = 0
        override val carryTarget get() = this
        override fun over(what: Carried, at: Offset): DropEffect {
            over = at
            known = what.files?.firstOrNull()?.name
            return if (at.x < 10) DropEffect.NONE else DropEffect.LINK
        }
        override fun left() { lefts++ }
        override fun dropped(what: LetGo, at: Offset): Boolean {
            given = what.text ?: "${what.files.single().name} in ${what.directories.single().name}"
            return true
        }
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
        val table = Table(state.front!!)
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

                    state.show(table)
                    assertEquals(2, drop(note, directory), "a target of its own has all of it, and says what becomes of it")
                    assertEquals("Trip.note in ${directory.name}", table.given)
                    assertEquals(Offset(450f, 300f), table.over)
                    assertEquals("Trip.note", table.known, "named before it was let go")
                    assertEquals(state.front, table, "the program opens none of it")
                    assertEquals(2, withContext(Dispatchers.Default) { test_let_go(id.toULong(), 450, 300, "UTF8_STRING", "two words") })
                    assertEquals("two words", table.given)
                    assertEquals(0, withContext(Dispatchers.Default) { test_let_go(id.toULong(), 5, 300, "UTF8_STRING", "at its edge") })
                    assertEquals("two words", table.given)
                    withTimeout(5_000) { while (table.lefts == 0) delay(10) }
                    assertEquals(1, table.lefts, "told that they left only where they were not taken")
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
