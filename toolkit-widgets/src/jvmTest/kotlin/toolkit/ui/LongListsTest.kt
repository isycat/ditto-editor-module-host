package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.IntOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Lists longer than the window, gone through to their end by the wheel and the keys. */
@OptIn(ExperimentalTestApi::class)
class LongListsTest {
    @Test
    fun aMenuTallerThanTheWindowScrollsToItsLastEntry() = runDesktopComposeUiTest(600, 400) {
        var chosen = ""
        setContent {
            EditorTheme {
                Box(Modifier.fillMaxSize()) {
                    PopupMenu(List(100) { MenuItem("Entry $it") { chosen = "Entry $it" } }, onDismiss = {}, at = IntOffset(50, 50), tags = "entry")
                }
            }
        }
        waitForIdle()
        fun top(entry: Int) = onNodeWithTag("entry:$entry").fetchSemanticsNode().positionInRoot.y
        var last = top(99)
        repeat(20) { notch ->
            onAllNodes(isRoot())[onAllNodes(isRoot()).fetchSemanticsNodes().size - 1].performMouseInput { moveTo(Offset(100f, 200f)); scroll(1f) }
            mainClock.advanceTimeBy(500)
            waitForIdle()
            assertTrue(top(99) < last, "notch ${notch + 1} scrolls it on")
            last = top(99)
        }
        repeat(80) { onAllNodes(isRoot())[onAllNodes(isRoot()).fetchSemanticsNodes().size - 1].performMouseInput { scroll(4f) } }
        mainClock.advanceTimeBy(1000)
        waitForIdle()
        onNodeWithTag("entry:99").performClick()
        waitForIdle()
        assertEquals("Entry 99", chosen)
    }

    @Test
    fun quickSearchShowsEachResultTheKeysReachWhole() = runDesktopComposeUiTest(900, 800) {
        val all = List(60) { SearchResult("Result ${100 + it}", "", SearchKind.entries.first(), null, enabled = true, verb = "", what = "", local = false) {} }
        setContent { EditorTheme { QuickSearchLayer({ all }, null, initialQuery = "Result", onDismiss = {}) } }
        waitForIdle()
        // As tall as a title is that shows whole.
        val whole = height("Result 100")
        assertTrue(whole > 0f)
        for (number in (101..140) + (139 downTo 100)) {
            onAllNodes(isRoot())[onAllNodes(isRoot()).fetchSemanticsNodes().size - 1].performKeyInput { pressKey(if (number > at) Key.DirectionDown else Key.DirectionUp) }
            waitForIdle()
            at = number
            assertEquals(whole, height("Result $number"), 0.5f, "Result $number, reached by the keys, shows whole")
        }
    }

    private var at = 100

    private fun ComposeUiTest.height(title: String): Float = onNodeWithText(title).fetchSemanticsNode().boundsInRoot.height
}
