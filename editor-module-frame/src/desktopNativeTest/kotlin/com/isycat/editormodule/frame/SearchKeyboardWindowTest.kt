package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.files.FilePath
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertTrue

/** In a native window, quick search opened by a click on its box and put away by Escape lets typing go on where it was (EDITOR-80). */
class SearchKeyboardWindowTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private var typed by mutableStateOf("")
    private var searching by mutableStateOf(false)

    @Test
    fun typingGoesOnAfterTheSearchBoxWasClicked() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        val state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = testPlatform())
        val program = EditorProgram("notes", "Notes") {
            Column(Modifier.fillMaxSize()) {
                BasicText("Write below", Modifier.height(30.dp))
                BasicTextField(typed, { typed = it }, Modifier.fillMaxWidth().height(60.dp))
            }
        }
        val search = { searching = true }
        val keys = InputRouter(state, TextFocus(), search)
        runWindow("Search", DpSize(1000.dp, 500.dp), null) { window ->
            EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = search, searching = searching, onSearched = { searching = false })
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        val hand = window.stagedInput()
                        waitFor("the search box") { window.at("Search") != null && window.at("Write below") != null }
                        // In the field, just under the words.
                        hand.click(window.at("Write below")!! + Offset(0f, window.texts().first { it.text == "Write below" }.bounds.height + 20f))
                        hand.type("a")
                        waitFor("the first letter") { typed == "a" }
                        hand.click(window.at("Search")!!)
                        waitFor("quick search") { searching && window.texts().any { "Esc closes" in it.text } }
                        hand.key(Key.Escape, true)
                        hand.key(Key.Escape, false)
                        waitFor("quick search's going") { !searching && window.texts().none { "Esc closes" in it.text } }
                        hand.type("b")
                        waitFor("the letter typed after it") { typed.length == 2 && 'b' in typed }
                        done = true
                    } catch (thrown: Throwable) {
                        failure = thrown
                    } finally {
                        endWindow(window.quit)
                    }
                }
            }
        }
        failure?.let { throw it }
        assertTrue(done, "the test ran to its end")
    }

    private fun OwnWindow.at(text: String): Offset? = texts().find { it.text == text }?.bounds?.center

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s: typed \"$typed\", searching $searching")
    }
}
