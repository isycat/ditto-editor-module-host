package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Answer
import com.isycat.compose.ditto.Prompt
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.Label
import toolkit.ui.Notice
import kotlin.test.Test
import kotlin.test.assertEquals

/** The questions a document asks by itself: Enter and Escape answer at once, one at a time, and its window's notice waits ([ViewQuestions]). */
@OptIn(ExperimentalTestApi::class)
class QuestionsTest {
    private val said = mutableListOf<String>()

    private inner class Page(override val title: String, override val keptComposed: Boolean = false) : EditorDocument {
        val asks = mutableStateListOf<String>()
        override val file: FilePath? = null
        override val dirty = false
        override val undo = null

        @Composable
        override fun Content(modifier: Modifier) = Column(modifier.fillMaxSize()) {
            Label("page $title")
            for (one in asks) androidx.compose.runtime.key(one) { Prompt("$one?", listOf(Answer("No") { said += "no $one"; asks -= one }, Answer("Yes") { said += "yes $one"; asks -= one })) }
        }
    }

    private val state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), WindowDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
    private val a = Page("Alpha", keptComposed = true)
    private val b = Page("Beta")

    private fun shown(test: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width = 1200, height = 700) {
        val program = EditorProgram("notes", "Notes", splits = true) { Label("Start a note") }
        val keys = InputRouter(state, toolkit.ui.TextFocus()) {}
        state.show(b)
        state.show(a)
        setContent { EditorTheme { Box(Modifier.size(1200.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } } }
        waitForIdle()
        test()
    }

    private fun ComposeUiTest.there(text: String) = onAllNodesWithText(text).fetchSemanticsNodes().size
    private fun ComposeUiTest.key(key: Key) {
        onAllNodes(isRoot()).onFirst().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    @Test
    fun itAnswersAtOnceAndTheNoticeWaitsUntilNoneIsLeft() = shown {
        state.notice = Notice("Saved")
        waitForIdle()
        assertEquals(1, there("Saved"))
        a.asks += listOf("Join", "Remove")
        waitForIdle()
        assertEquals(listOf(1, 0, 0), listOf("Join?", "Remove?", "Saved").map { there(it) })
        key(Key.Enter)
        assertEquals(listOf(0, 1, 0), listOf("Join?", "Remove?", "Saved").map { there(it) })
        key(Key.Escape)
        assertEquals(listOf("yes Join", "no Remove"), said)
        assertEquals(1, there("Saved"))
    }

    @Test
    fun oneAskedOutOfSightWaitsForItsDocument() = shown {
        state.show(b)
        waitForIdle()
        a.asks += "Join"
        state.notice = Notice("Saved")
        waitForIdle()
        assertEquals(1, there("Saved"), "it keeps back no other document's notice")
        key(Key.Enter)
        assertEquals(emptyList(), said)
        b.asks += "Remove"
        waitForIdle()
        assertEquals(1, there("Remove?"))
        key(Key.Enter)
        assertEquals(listOf("yes Remove"), said)
        state.show(a)
        waitForIdle()
        assertEquals(listOf(1, 0), listOf("Join?", "Saved").map { there(it) })
        key(Key.Enter)
        assertEquals(listOf("yes Remove", "yes Join"), said)
    }

    @Test
    fun eachSideOfASplitWindowAsksItsOwn() = shown {
        state.split(b)
        waitForIdle()
        a.asks += "Join"
        waitForIdle()
        b.asks += "Remove"
        waitForIdle()
        assertEquals(listOf(1, 1), listOf("Join?", "Remove?").map { there(it) })
        key(Key.Enter)
        assertEquals(listOf("yes Remove"), said, "the last to appear has the keyboard")
        key(Key.Enter)
        assertEquals(listOf("yes Remove", "yes Join"), said, "then the other has it again")
    }
}
