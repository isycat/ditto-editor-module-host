package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Answer
import com.isycat.compose.ditto.Prompt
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
import toolkit.ui.EditorTheme
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** In a native window, a question that comes by itself while something is typed is answered at once by Enter or Escape, one after another. */
class QuestionsWindowTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private var typed by mutableStateOf("")
    private val asks = mutableStateListOf<String>()
    private val said = mutableListOf<String>()

    @Test
    fun enterAndEscapeAnswerAtOnce() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        val state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = testPlatform())
        val program = EditorProgram("notes", "Notes") {
            Column(Modifier.fillMaxSize()) {
                BasicText("Write below", Modifier.height(30.dp))
                BasicTextField(typed, { typed = it }, Modifier.fillMaxWidth().height(60.dp))
                for (one in asks) key(one) { Prompt("$one?", listOf(Answer("No") { said += "no $one"; asks -= one }, Answer("Yes") { said += "yes $one"; asks -= one })) }
            }
        }
        val keys = InputRouter(state, TextFocus()) {}
        runWindow("Questions", DpSize(1000.dp, 500.dp), null) { window ->
            EditorTheme { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) }
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        val hand = window.stagedInput()
                        waitFor("the field") { window.at("Write below") != null }
                        hand.click(window.at("Write below")!! + Offset(0f, window.texts().first { it.text == "Write below" }.bounds.height + 20f))
                        hand.type("a")
                        waitFor("the first letter") { typed == "a" }
                        asks += listOf("Join", "Remove")
                        waitFor("the first question") { window.at("Join?") != null }
                        assertEquals(null, window.at("Remove?"), "one at a time")
                        hand.key(Key.Enter, true)
                        hand.key(Key.Enter, false)
                        waitFor("the second question") { said == listOf("yes Join") && window.at("Remove?") != null }
                        hand.key(Key.Escape, true)
                        hand.key(Key.Escape, false)
                        waitFor("its going") { said == listOf("yes Join", "no Remove") && window.at("Remove?") == null }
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
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s: typed \"$typed\", asked $asks, said $said")
    }
}
