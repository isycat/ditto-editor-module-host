package toolkit.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A name typed in one of the design's own parts has the window's text keys, as a toolkit field's text has: Delete is the name's. */
@OptIn(ExperimentalTestApi::class)
class PartsTypedInTest {
    private lateinit var text: TextFocus
    private var shown by mutableStateOf(true)
    private var name by mutableStateOf("Rock")

    private fun ComposeUiTest.tree() = setContent {
        EditorTheme {
            text = checkNotNull(LocalTextFocus.current)
            if (shown) Column(Modifier.width(300.dp).height(200.dp)) {
                Tree(listOf(TreeItem(1, name), TreeItem(2, "Tree")), setOf(1), {}, onRename = { _, to -> name = to })
            }
        }
    }

    private fun ComposeUiTest.rename() {
        onNodeWithText("Rock").performClick()
        waitForIdle()
        assertFalse(text.typing, "a chosen row is no text")
        onNodeWithText("Rock").performKeyInput { pressKey(Key.F2) }
        waitForIdle()
        assertTrue(text.typing, "a name being given has the keys")
    }

    @Test
    fun aNameGivenInATreeHasTheKeysUntilItIsKept() = runComposeUiTest {
        tree()
        rename()
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertFalse(text.typing)
    }

    @Test
    fun aTreeThatGoesGivesThemBack() = runComposeUiTest {
        tree()
        rename()
        shown = false
        waitForIdle()
        assertFalse(text.typing)
    }

    @Test
    fun whatIsTypedIsKeptAsItsDocumentCloses() = runComposeUiTest {
        var far by mutableStateOf(5.0)
        setContent {
            EditorTheme {
                text = checkNotNull(LocalTextFocus.current)
                Column(Modifier.width(300.dp)) { NumberField(far, { far = it }, name = "Far") }
            }
        }
        onNodeWithText("5", substring = true, useUnmergedTree = true).performClick()
        waitForIdle()
        onNode(hasSetTextAction()).performTextReplacement("7")
        runOnIdle {
            assertTrue(text.typing)
            com.isycat.compose.ditto.keepTyped()
            assertEquals(7.0, far, "at once, as the close that follows asks whether anything is unsaved")
        }
        waitForIdle()
        assertTrue(text.typing, "the question may be answered with Cancel, and typing goes on")
    }

    @Test
    fun aToolkitFieldStillEndsAsItSays() = runComposeUiTest {
        setContent {
            EditorTheme {
                text = checkNotNull(LocalTextFocus.current)
                Column(Modifier.width(300.dp)) {
                    NumberField(5.0, {}, name = "Far")
                    Label("elsewhere")
                }
            }
        }
        onNodeWithText("5", substring = true, useUnmergedTree = true).performClick()
        waitForIdle()
        assertTrue(text.typing)
        onNodeWithText("elsewhere").performClick()
        waitForIdle()
        assertFalse(text.typing)
    }
}
