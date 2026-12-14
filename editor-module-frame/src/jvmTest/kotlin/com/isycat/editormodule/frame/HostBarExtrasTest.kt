package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.ui.EditorTheme
import toolkit.ui.MenuItem
import toolkit.ui.PopupMenu
import toolkit.ui.SearchResult
import toolkit.ui.menuLetters
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What a program may ask of the host's bar beyond its plain menu, undo and search: letters for its menu's rows, the steps
 * undo and redo would take listed to take several at once, its own quick search in place of the host's, and the mouse's
 * side buttons heard over the bar.
 */
@OptIn(ExperimentalTestApi::class)
class HostBarExtrasTest {
    @Test
    fun eachRowTakesTheFirstFreeLetterAndARowLeftWithoutOneTakesItFromARowThatCanMove() {
        assertEquals(listOf(0, 0, 1), menuLetters(listOf("Save", "Open", "Settings")))
        assertEquals(listOf(1, 0), menuLetters(listOf("Ab", "A")), "A moves to its B for the row that has only A")
        assertEquals(listOf(null), menuLetters(listOf("123")))
    }

    @Test
    fun aMenuWithLettersUnderlinesEachAndALetterPressedRunsItsRow() = runComposeUiTest {
        var ran = ""
        val items = listOf(MenuItem("Save") { ran = "save" }, MenuItem("Settings") { ran = "settings" })
        setContent { EditorTheme { Box(Modifier.size(400.dp, 300.dp)) { PopupMenu(items, onDismiss = {}, letters = true, tags = "menu") } } }
        waitForIdle()
        val text = onNodeWithTag("menu:1").fetchSemanticsNode().config[SemanticsProperties.Text].first()
        assertTrue(text.spanStyles.any { it.item.textDecoration == TextDecoration.Underline && it.start == 1 && it.end == 2 }, "Settings has its e underlined")
        onNodeWithTag("menu:1").performKeyInput { pressKey(Key.E) }
        waitForIdle()
        assertEquals("settings", ran)
    }

    @Test
    fun aMenuOpenedWithAPathShowsEachSubmenuOnTheWayAsATourOpensThem() = runComposeUiTest {
        val items = listOf(
            MenuItem("Save") {},
            MenuItem("Entity", children = listOf(MenuItem("Blockout", children = listOf(MenuItem("Cube") {})), MenuItem("Light") {})),
        )
        setContent { EditorTheme { Box(Modifier.size(600.dp, 400.dp)) { PopupMenu(items, onDismiss = {}, opened = listOf("Entity", "Blockout")) } } }
        waitForIdle()
        onNodeWithText("Light").assertExists()
        onNodeWithText("Cube").assertExists()
    }

    @Test
    fun undosListGoesBackSeveralStepsAtOnceAndRedosForwardAgain() = runComposeUiTest {
        val stack = UndoStack()
        // Read as the bar is drawn, as a document's edits are, so it is drawn again as they change.
        var value by androidx.compose.runtime.mutableIntStateOf(0)
        fun set(name: String, to: Int) {
            val from = value
            stack.perform(
                object : Edit {
                    override val name = name
                    override fun apply() { value = to }
                    override fun revert() { value = from }
                },
            )
        }
        set("one", 1)
        set("two", 2)
        set("three", 3)
        val keys = HostDocuments("Notes", HostExtensions.of(emptyList()), Log(), SystemDialogs, CoroutineScope(Dispatchers.Unconfined)).settings.keymap
        setContent { EditorTheme { Row { if (value >= 0) UndoButtons(stack, keys) {} } } }
        onNodeWithTag(UNDO_STEPS_TAG).performClick()
        onNodeWithText("three").assertExists()
        onNodeWithTag("$UNDO_STEPS_TAG:1").performClick()
        waitForIdle()
        assertEquals(1, value, "the second step back undoes three and two")
        onNodeWithTag(REDO_STEPS_TAG).performClick()
        onNodeWithTag("$REDO_STEPS_TAG:1").performClick()
        waitForIdle()
        assertEquals(3, value, "the second step forward redoes both")
    }

    @Test
    fun theMouseSideButtonsReachTheProgramWhereNothingTookThem() = runComposeUiTest {
        val pressed = mutableListOf<Boolean>()
        setContent { Box(Modifier.size(200.dp).sideButtons { back -> pressed.add(back) }) { Box(Modifier.fillMaxSize().testTag("bar")) } }
        onNodeWithTag("bar").performMouseInput {
            press(MouseButton(BACK))
            release(MouseButton(BACK))
            press(MouseButton(FORWARD))
            release(MouseButton(FORWARD))
        }
        waitForIdle()
        assertEquals(listOf(true, false), pressed)
    }

    @Test
    fun aProgramsOwnSearchOpensInPlaceOfTheHostsFromItsKeysAndFromADocument() = runComposeUiTest {
        val state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), com.isycat.editormodule.frame.SystemDialogs, CoroutineScope(Dispatchers.Unconfined))
        var found: List<SearchResult>? = null
        val program = EditorProgram("notes", "Notes", search = { finds -> found = finds() }) { toolkit.ui.Label("Start a note") }
        var hostsOpened = false
        setContent { rememberHostSearch(state, program) { hostsOpened = true } }
        state.documentContext.quickSearch()
        waitForIdle()
        assertTrue(!hostsOpened, "the host's own does not open")
        assertTrue(found.orEmpty().any { it.title == "New" }, "the program's is given what the host's would find")
    }
}

/** The mouse's back and forward buttons, as the system numbers them. */
private const val BACK = 3
private const val FORWARD = 4
