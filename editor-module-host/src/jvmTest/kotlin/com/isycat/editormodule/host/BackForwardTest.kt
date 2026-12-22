package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.SaveOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.ui.BackForward
import toolkit.ui.BackForwardFocus
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Back and Forward in one order in every program: the panel worked in (a browser) while the document does not have the
 * keys, else the document in front's own steps (its selection), else the tabs as they were turned to; never opening
 * what is not open.
 */
class BackForwardTest {
    /** Steps through [selections], one at a time, as a document's selection history does. */
    private class Steps(vararg selections: String) : BackForward {
        val list = selections.toList()
        var at = list.size - 1
        override fun back() = (at > 0).also { if (it) at-- }
        override fun forward() = (at < list.size - 1).also { if (it) at++ }
    }

    private class Plain(override val title: String, override val backForward: BackForward? = null) : EditorDocument {
        override val file: FilePath? = null
        override val dirty = false
        override val undo = toolkit.ui.model.UndoStack()
        override suspend fun saveAndWait(): SaveOutcome = SaveOutcome.Saved
        override fun perform(command: Command): Boolean = false

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    private val state = HostDocuments("Notes", HostExtensions(), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))

    @AfterTest
    fun letGo() = BackForwardFocus.letGo()

    @Test
    fun theDocumentInFrontStepsThroughItsSelectionFirstThenTheTabsTurnedTo() {
        val a = Plain("a")
        val b = Plain("b", Steps("cube", "sphere"))
        state.show(a)
        state.show(b)
        assertTrue(perform(state, Command.BACK))
        assertSame(b, state.front, "b's selection stepped back, b still in front")
        assertEquals(0, (b.backForward as Steps).at)
        assertTrue(perform(state, Command.BACK))
        assertSame(a, state.front, "nothing more to step in b: the tab before")
        assertTrue(perform(state, Command.FORWARD))
        assertSame(b, state.front, "a has no steps of its own: forward to b")
    }

    @Test
    fun aDocumentsOwnStepToAnotherTabIsNoNewVisitToComeBackFrom() {
        val a = Plain("a")
        // b steps back to where the jump into it started, in a, as a code editor does.
        val b = Plain("b", object : BackForward {
            override fun back() = (state.front?.title == "b").also { if (it) state.show(a) }
            override fun forward() = false
        })
        state.show(a)
        state.show(b)
        assertTrue(perform(state, Command.BACK))
        assertSame(a, state.front)
        assertFalse(perform(state, Command.BACK), "nothing before a, never round to b")
        assertTrue(perform(state, Command.FORWARD))
        assertSame(b, state.front)
    }

    @Test
    fun aTabClosedIsNeverOpenedAgain() {
        val a = Plain("a")
        val b = Plain("b")
        val c = Plain("c")
        for (document in listOf(a, b, c)) state.show(document)
        state.close(b)
        assertTrue(perform(state, Command.BACK))
        assertSame(a, state.front, "past the closed b")
        assertFalse(perform(state, Command.BACK), "nothing before a")
        assertEquals(listOf(a, c), state.documents.toList(), "nothing opened")
    }

    @Test
    fun thePanelWorkedInStepsWhileTheDocumentDoesNotHaveTheKeys() {
        val document = Plain("a", Steps("cube", "sphere"))
        state.show(document)
        val browser = Steps("Assets", "Assets/Rocks")
        BackForwardFocus.take(browser)
        state.keysToFront = false
        assertTrue(perform(state, Command.BACK))
        assertEquals(0, browser.at, "the browser went back a directory")
        assertEquals(1, (document.backForward as Steps).at, "the document's selection stayed")
        state.keysToFront = true
        assertTrue(perform(state, Command.BACK))
        assertEquals(0, (document.backForward as Steps).at, "with the keys back, the document's selection steps")
    }
}
