package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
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
}
