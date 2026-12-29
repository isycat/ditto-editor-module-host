package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.sample.NoteModule
import com.isycat.editormodule.ui.LocalDocumentTabs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A document's own drag goes on over another's tab, which brings that document to the front, and is let go on it. */
@OptIn(ExperimentalTestApi::class)
class DocumentTabsTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val state = HostDocuments(
        "Cards", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val program = EditorProgram("cards", "Cards") {}

    private class Deck(override val title: String, override val keptComposed: Boolean) : EditorDocument {
        override val file: FilePath? = null
        override val dirty = false
        override val undo = null
        var over: EditorDocument? = null
        var at = Offset.Zero
        var dropped = 0
        var lost = 0

        @Composable
        override fun Content(modifier: Modifier) {
            val tabs = LocalDocumentTabs.current!!
            var card: LayoutCoordinates? = null
            Box(modifier.fillMaxSize()) {
                Box(
                    Modifier.size(80.dp).testTag("card of $title").background(Color.Red).onGloballyPositioned { card = it }.pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = { dropped++; tabs.left() },
                            onDragCancel = { lost++; tabs.left() },
                        ) { change, _ ->
                            at = card!!.localToWindow(change.position)
                            over = tabs.over(at)
                        }
                    },
                )
            }
        }
    }

    private fun carried(kept: Boolean, targetKept: Boolean) = runComposeUiTest {
        val one = Deck("Harbour", kept)
        val two = Deck("Night", targetKept)
        setContent { EditorTheme { Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, program, null, WindowState(), {}) } } }
        state.show(two)
        state.show(one)
        waitForIdle()
        val tab = onNodeWithText("Night").fetchSemanticsNode().boundsInRoot.center
        val card = onNodeWithTag("card of Harbour").fetchSemanticsNode().boundsInRoot
        val screen = onNodeWithTag("card of Harbour")
        // By where it is in the card, which goes on once the card is out of sight.
        screen.performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(20f, 0f))
            moveTo(tab - card.topLeft)
        }
        waitForIdle()
        assertEquals<EditorDocument?>(two, one.over)
        mainClock.advanceTimeBy(700)
        waitForIdle()
        assertEquals<EditorDocument?>(two, state.front)
        onNodeWithTag("card of Harbour").assertDoesNotExist()
        val below = Offset(400f, 300f)
        onNodeWithTag("card of Night").performMouseInput { moveTo(below - card.topLeft) }
        waitForIdle()
        assertNull(one.over)
        assertEquals(below, one.at, "where it is, though what it was dragged off is out of sight")
        onNodeWithTag("card of Night").performMouseInput { release() }
        waitForIdle()
        assertEquals(1 to 0, one.dropped to one.lost)
        assertEquals(0 to 0, two.dropped to two.lost)
        state.close(one)
        state.close(two)
    }

    @Test
    fun aDragGoesOnBehindTheDocumentItsTabBroughtForward() {
        for (kept in listOf(false, true)) for (target in listOf(false, true)) carried(kept, target)
    }
}
