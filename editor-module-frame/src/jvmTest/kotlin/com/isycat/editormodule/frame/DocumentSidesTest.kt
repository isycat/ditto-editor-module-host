package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performMultiModalInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A window that shows two documents side by side ([EditorProgram.splits]), worked with the mouse as a person does. */
@OptIn(ExperimentalTestApi::class)
class DocumentSidesTest {
    private val gone = mutableListOf<String>()

    private inner class Page(override val title: String, override val coversWindow: Boolean = false) : EditorDocument {
        override val file: FilePath? = null
        override val dirty = false
        override val undo = null

        @Composable
        override fun Content(modifier: Modifier) {
            DisposableEffect(Unit) { onDispose { gone += title } }
            Box(modifier.fillMaxSize().testTag("page $title")) { Label("page $title") }
        }
    }

    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), WindowDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val a = Page("Alpha")
    private val b = Page("Beta")

    private fun shown(splits: Boolean = true, test: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width = 1200, height = 700) {
        val program = EditorProgram("notes", "Notes", splits = splits) { Label("Start a note") }
        val keys = InputRouter(state, toolkit.ui.TextFocus()) {}
        state.show(a)
        state.show(b)
        setContent {
            EditorTheme { Box(Modifier.size(1200.dp, 700.dp).testTag("window")) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        waitForIdle()
        test()
    }

    private fun ComposeUiTest.page(of: Page): DpRect = onNodeWithTag("page ${of.title}").getUnclippedBoundsInRoot()
    private fun ComposeUiTest.tab(of: Page): Offset = onNodeWithText(of.title).getUnclippedBoundsInRoot().let { Offset(it.left.value + 20, (it.top + it.bottom).value / 2) }

    private fun ComposeUiTest.drags(from: Offset, to: Offset, midway: () -> Unit = {}) {
        onNodeWithTag("window").performMouseInput {
            moveTo(from)
            press()
            moveTo(from + (to - from) * 0.5f)
            moveTo(to)
        }
        waitForIdle()
        midway()
        onNodeWithTag("window").performMouseInput { release() }
        waitForIdle()
    }

    private fun ComposeUiTest.edge(): Float = onNodeWithTag(SIDES_EDGE_TAG).getUnclippedBoundsInRoot().left.value

    @Test
    fun aTabLetGoOnTheRightPartSplitsAndTheLastOneClosedUnsplits() = shown {
        drags(tab(b), Offset(1100f, 400f)) {
            val lit = onNodeWithTag(DROP_TAG).getUnclippedBoundsInRoot()
            assertEquals(600.dp, lit.left, "the place it would have is lit before it is let go")
        }
        assertTrue(state.splitOf(null).split)
        assertEquals(0.dp, page(a).left)
        assertEquals(page(a).right + 1.dp, page(b).left)
        assertEquals(1200.dp, page(b).right)
        assertTrue(tab(b).x >= page(b).left.value, "its tab stands over it")
        assertTrue(tab(a).x < page(a).right.value)
        // The side pressed on is the one in use.
        onNodeWithTag("page Alpha").performMouseInput { click(Offset(100f, 300f)) }
        waitForIdle()
        assertSame(a, state.front)
        gone.clear()
        state.close(b)
        waitForIdle()
        assertFalse(state.splitOf(null).split)
        assertEquals(1200.dp, page(a).right)
        assertEquals(listOf("Beta"), gone, "the one left goes on as it was")
    }

    @Test
    fun theFirstSideClosedLeavesTheSecondAsItWas() = shown {
        state.split(b)
        waitForIdle()
        gone.clear()
        state.close(a)
        waitForIdle()
        assertFalse(state.splitOf(null).split)
        assertEquals(0.dp, page(b).left)
        assertEquals(listOf("Alpha"), gone)
    }

    @Test
    fun aTabMovesToTheOtherSideByItsDocumentOrItsTabs() = shown {
        val c = Page("Gamma")
        state.show(c)
        state.split(c)
        waitForIdle()
        drags(tab(b), Offset(900f, 400f))
        assertEquals(listOf<EditorDocument>(c, b), state.documentsIn(null, true))
        assertSame(b, state.front)
        // Back among the first side's, before the one there.
        drags(tab(b), Offset(tab(a).x - 15, tab(a).y))
        assertEquals(listOf<EditorDocument>(b, a), state.documentsIn(null, false))
        assertTrue(state.splitOf(null).split)
        drags(tab(c), Offset(200f, 400f))
        assertFalse(state.splitOf(null).split, "the last one moved off a side takes it away")
    }

    @Test
    fun letGoElsewhereItStaysAndAProgramThatDoesNotAskNeverSplits() {
        shown {
            drags(tab(b), Offset(300f, 400f)) { onNodeWithTag(DROP_TAG).assertDoesNotExist() }
            assertFalse(state.splitOf(null).split)
        }
    }

    @Test
    fun aProgramThatDoesNotAskNeverSplits() = shown(splits = false) {
        drags(tab(b), Offset(1100f, 400f))
        assertFalse(state.splitOf(null).split)
    }

    @Test
    fun theEdgeDragsFoldsASideAwayAndComesBackOnADoublePress() = shown {
        state.split(b)
        waitForIdle()
        val middle = edge()
        drags(Offset(middle, 400f), Offset(middle + 200, 400f))
        assertEquals(middle + 200, edge(), 2f)
        assertTrue(tab(b).x >= page(b).left.value)
        // No narrower than its least, then away.
        drags(Offset(edge(), 400f), Offset(1040f, 400f))
        assertEquals(1200f - 220, edge(), 2f)
        drags(Offset(edge(), 400f), Offset(1190f, 400f))
        assertEquals(1199f, edge(), 1f)
        assertSame(a, state.front)
        onNodeWithTag("page Beta").assertDoesNotExist()
        drags(Offset(1199f, 400f), Offset(700f, 400f))
        assertEquals(700f, edge(), 3f)
        onNodeWithTag("page Beta").assertIsDisplayed()
        onNodeWithTag("window").performMouseInput { doubleClick(Offset(edge(), 400f)) }
        waitForIdle()
        assertEquals(middle, edge(), 1f)
    }

    @Test
    fun whatCoversTheWindowCoversBothSidesAndLeavesThemAsTheyWere() = shown {
        state.split(b)
        waitForIdle()
        gone.clear()
        val project = Page("Project", coversWindow = true)
        state.show(project)
        waitForIdle()
        assertEquals(1200.dp, page(project).right)
        state.close(project)
        waitForIdle()
        assertTrue(state.splitOf(null).split)
        onNodeWithTag("page Alpha").assertIsDisplayed()
        onNodeWithTag("page Beta").assertIsDisplayed()
        assertSame(b, state.front)
    }

    /** What the views of one document share. */
    private class Work {
        var dirty by mutableStateOf(false)
        var views = 0
        val closed = mutableListOf<Int>()
    }

    /** A document that shows in several places at once, each view numbered as it was made. */
    private class Long(val work: Work) : EditorDocument {
        val number = ++work.views
        override val title = "Long"
        override val file: FilePath? = FilePath.of("/notes/Long.note")
        override val dirty get() = work.dirty
        override val undo = null
        override val anotherView: () -> EditorDocument get() = { Long(work) }

        @Composable
        override fun Content(modifier: Modifier) = Box(modifier.fillMaxSize().testTag("view $number")) {}

        override fun close() {
            work.closed += number
        }
    }

    /** Held to copy what is dragged, as files are. */
    private val copies get() = if (state.settings.keymap.mac) Key.AltLeft else Key.CtrlLeft

    private fun ComposeUiTest.dragsCopying(from: Offset, to: Offset) {
        onNodeWithTag("window").performMultiModalInput {
            mouse {
                moveTo(from)
                press()
                moveTo(from + (to - from) * 0.5f)
            }
            key { keyDown(copies) }
            mouse {
                moveTo(to)
                release()
            }
            key { keyUp(copies) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.tabOfLong(at: Int): Offset =
        onAllNodesWithText("Long")[at].getUnclippedBoundsInRoot().let { Offset(it.left.value + 10, (it.top + it.bottom).value / 2) }

    @Test
    fun theOnlyDocumentLetGoOnTheRightPartShowsOnBothSides() = shown {
        val long = Long(Work())
        state.show(long)
        state.close(a)
        state.close(b)
        waitForIdle()
        drags(tabOfLong(0), Offset(1100f, 400f)) { assertEquals(600.dp, onNodeWithTag(DROP_TAG).getUnclippedBoundsInRoot().left) }
        assertTrue(state.splitOf(null).split)
        onNodeWithTag("view 1").assertIsDisplayed()
        onNodeWithTag("view 2").assertIsDisplayed()
        assertEquals(2, (state.front as Long).number)
        // Its tab moved back onto the other's side leaves one.
        drags(tabOfLong(1), Offset(200f, 400f))
        assertFalse(state.splitOf(null).split)
        assertEquals(1, state.documents.size)
        assertEquals(listOf(1), long.work.closed, "the one moved is where it was let go")
    }

    @Test
    fun heldToCopyATabStaysOnItsSideToo() = shown {
        val long = Long(Work())
        state.show(long)
        waitForIdle()
        dragsCopying(tabOfLong(0), Offset(1100f, 400f))
        assertEquals(listOf<EditorDocument>(a, b, long), state.documentsIn(null, false))
        assertEquals(2, (state.documentsIn(null, true).single() as Long).number)
        // Again: the view there already comes forward, none is made.
        state.show(long)
        waitForIdle()
        dragsCopying(tabOfLong(0), Offset(900f, 400f))
        assertEquals(2, long.work.views)
        assertEquals(2, (state.front as Long).number)
        // One that shows in one place at a time moves, the key held or not.
        dragsCopying(tab(b), Offset(900f, 400f))
        assertTrue(b in state.documentsIn(null, true))
        assertEquals(4, state.documents.size)
    }

    @Test
    fun workIsAskedAboutOnceAsTheLastOfItsViewsCloses() = shown {
        val long = Long(Work())
        long.work.dirty = true
        state.show(long)
        assertTrue(state.showTwice(long))
        val other = state.front!!
        state.quit()
        assertEquals(1, state.open.asking?.documents?.size)
        state.cancelAsked()
        state.close(other)
        assertNull(state.open.asking, "nothing is lost: it is open on the other side")
        assertEquals(listOf(2), long.work.closed)
        assertFalse(state.splitOf(null).split)
        state.close(long)
        assertEquals(listOf<EditorDocument>(long), state.open.asking?.documents)
        state.discardAsked()
        assertEquals(listOf(2, 1), long.work.closed)
    }

    @Test
    fun aFileOpenedAgainShowsInTheViewInUse() = shown {
        val long = Long(Work())
        state.show(long)
        state.showTwice(long)
        val other = state.front
        state.open(long.file!!)
        assertSame(other, state.front)
        state.show(a)
        state.open(long.file!!)
        assertSame(long, state.front)
    }

    @Test
    fun viewsInTwoWindowsAreOneAgainAsTheWindowCloses() = shown {
        val long = Long(Work())
        state.show(long)
        state.showTwice(long)
        state.tearOff(state.front!!, null)
        assertFalse(state.splitOf(null).split)
        assertEquals(4, state.documents.size)
        state.closeWindow(state.windows.windows.single())
        assertEquals(3, state.documents.size)
    }
}
