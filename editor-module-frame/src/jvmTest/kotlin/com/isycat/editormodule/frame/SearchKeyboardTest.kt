package com.isycat.editormodule.frame

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.ui.EditorTheme
import toolkit.ui.QUICK_SEARCH_FIELD_TAG
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Quick search put away by Escape leaves the keyboard where it was before, however it was opened (EDITOR-80). */
@OptIn(ExperimentalTestApi::class)
class SearchKeyboardTest {
    @Test
    fun openedByItsBoxInTheBar() = typingGoesOn { onNodeWithText("Search").performMouseInput { click() } }

    @Test
    fun openedByTheProgramsMenu() = typingGoesOn {
        onNode(hasContentDescription("The menu: new, open, save and close")).performMouseInput { click() }
        waitForIdle()
        onNodeWithText("Quick search…").performMouseInput { click() }
    }

    @Test
    fun openedByItsProgram() = typingGoesOn { it() }

    /** Clicks into what the window shows, types, opens quick search as [opens] does (given the window's own way), puts it away and types on. */
    private fun typingGoesOn(opens: ComposeUiTest.(search: () -> Unit) -> Unit) = runComposeUiTest {
        val typed = mutableListOf<Key>()
        val state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), SystemDialogs, CoroutineScope(Dispatchers.Unconfined), platform = testPlatform())
        val program = EditorProgram("notes", "Notes") {
            val keyboard = remember { FocusRequester() }
            Box(
                Modifier.fillMaxSize().testTag("text")
                    .onKeyEvent { event -> (event.type == KeyEventType.KeyDown).also { if (it) typed += event.key } }
                    .focusRequester(keyboard).focusable()
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) if (awaitPointerEvent().type == PointerEventType.Press) keyboard.requestFocus() } },
            )
        }
        var searching by mutableStateOf(false)
        val search = { searching = true }
        val keys = InputRouter(state, TextFocus(), search)
        setContent {
            EditorTheme {
                Box(Modifier.size(1000.dp, 700.dp)) {
                    EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = search, searching = searching, onSearched = { searching = false }) {
                        Box(Modifier.size(1000.dp, 20.dp).testTag("beside"))
                    }
                }
            }
        }
        onNodeWithTag("text").performMouseInput { click() }
        waitForIdle()
        onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.A) }
        assertEquals(listOf(Key.A), typed.toList(), "the click gave it the keyboard")
        opens(search)
        waitForIdle()
        onNodeWithTag(QUICK_SEARCH_FIELD_TAG).assertExists()
        onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithTag(QUICK_SEARCH_FIELD_TAG).assertDoesNotExist()
        onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.B) }
        assertEquals(listOf(Key.A, Key.B), typed.toList(), "typing goes on")
        assertTrue(state.frontTakesKeys, "and the document's own shortcuts still reach it")
        onNodeWithTag("beside").performMouseInput { click() }
        assertFalse(state.frontTakesKeys, "a press beside the document, under the bar, takes them from it")
    }

    @Test
    fun tabStillReachesTheSearchBox() = runComposeUiTest {
        var opened = 0
        setContent { EditorTheme { com.isycat.compose.ditto.TitleBar("Notes", onSearch = { opened++ }) } }
        onNodeWithText("Search").performMouseInput { click() }
        assertEquals(1, opened)
        onRoot().performKeyInput { pressKey(Key.Tab) }
        waitForIdle()
        onRoot().performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(2, opened, "Tab stops at it and Enter presses it")
    }
}
