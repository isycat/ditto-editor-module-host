package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.CodeLocation
import com.isycat.editormodule.Log
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.Label

/** The console: repeats collapsed when asked, filters that show their state, and the chosen message whole. */
@OptIn(ExperimentalTestApi::class)
class ConsoleUiTest {
    @Test
    fun collapsingFoldsEachMessageIntoItsLatestShowing() {
        val log = Log()
        log.error("Spinner: boom", IllegalStateException("first"))
        log.info("Saved")
        log.error("Spinner: boom", IllegalStateException("second"))
        log.warning("Slow frame")
        assertEquals(4, log.entries.size, "other messages between them, so nothing folded as they came")
        val folded = Log.collapse(log.entries)
        assertEquals(listOf("Saved", "Spinner: boom", "Slow frame"), folded.map { it.message }, "each where it last showed")
        assertEquals(2, folded.single { it.message == "Spinner: boom" }.count)
        val detail = checkNotNull(folded.single { it.message == "Spinner: boom" }.detail)
        assertTrue(detail.indexOf("second") in 0..<detail.indexOf("first"), "with the details of both, the latest first: $detail")
    }

    @Test
    fun aChosenMessageShowsWholeAndCollapseCountsItsRepeats() = runComposeUiTest {
        val log = Log()
        val long = "drawings/Bracket.cad: unknown constraint type sketch.RemovedLongAgo, kept as it was until the type comes back"
        log.warning(long)
        log.error("Spinner: boom", IllegalStateException("first"))
        log.info("Saved")
        log.error("Spinner: boom", IllegalStateException("second"))
        setContent { EditorTheme { ConsolePanel(log) } }

        onNodeWithText(long).performClick()
        onAllNodesWithText(long).assertCountEquals(2)

        onAllNodesWithText("Spinner: boom").assertCountEquals(2)
        onNodeWithText("Collapse").performClick()
        onAllNodesWithText("Spinner: boom").assertCountEquals(1)
        onNodeWithText("× 2").assertExists()

        // Hiding errors says so, and shows them again when asked.
        onNodeWithContentDescription("errors: 2").performClick()
        onAllNodesWithText("Spinner: boom").assertCountEquals(0)
        onNodeWithContentDescription("errors: 2").performClick()
        onAllNodesWithText("Spinner: boom").assertCountEquals(1)
    }

    /** A message is chosen only to be read whole, so a press elsewhere, in the console or beside it, or Escape ends that (EDITOR-ALIGN-20). */
    @Test
    fun aChosenMessageClosesAtAPressElsewhereAndByEscape() = runComposeUiTest {
        val log = Log()
        log.info("Saved")
        log.warning("Slow frame")
        setContent { EditorTheme { Column { ConsolePanel(log, Modifier.size(700.dp, 300.dp)); Label("Elsewhere") } } }
        fun open(message: String, count: Int) = onAllNodesWithText(message).assertCountEquals(count)

        onNodeWithText("Saved").performClick()
        open("Saved", 2)
        // Another message takes its place, and what is shown of it can be pressed, as to copy it.
        onNodeWithText("Slow frame").performClick()
        open("Saved", 1)
        open("Slow frame", 2)
        onAllNodesWithText("Slow frame")[1].performClick()
        open("Slow frame", 2)
        onNodeWithText("Elsewhere").performClick()
        open("Slow frame", 1)
        onNodeWithText("Saved").performClick()
        onRoot().performKeyInput { pressKey(Key.Escape) }
        open("Saved", 1)
    }

    /** The newest message stays in view however many come in one frame, until the person scrolls up, and again once they are back (EDITOR-28). */
    @Test
    fun theNewestMessageStaysInViewHoweverManyComeAtOnce() = runComposeUiTest {
        val log = Log(capacity = 60)
        setContent { EditorTheme { ConsolePanel(log, Modifier.size(700.dp, 300.dp)) } }
        var said = 0
        fun say(count: Int) = runOnIdle { repeat(count) { log.info("Line ${++said}") } }
        // One at a time, then many in a frame, then past what the log keeps.
        for (count in listOf(1, 3, 20, 4, 40, 25, 1)) {
            say(count)
            waitForIdle()
            onNodeWithText("Line $said").assertIsDisplayed()
        }
        // Three rows away at the least, on Windows, whose wheel moves less: a list keeps the row just past its edge composed.
        onNodeWithText("Line $said").performMouseInput { moveTo(center); scroll(-10f) }
        waitForIdle()
        val away = said
        onAllNodesWithText("Line $away").assertCountEquals(0)
        runOnIdle { log.warning("Unread") }
        waitForIdle()
        onAllNodesWithText("Unread").assertCountEquals(0)
        onNodeWithContentDescription("information: 59").assertExists()
        onRoot().performMouseInput { moveTo(center); scroll(100f) }
        waitForIdle()
        onNodeWithText("Unread").assertIsDisplayed()
        say(12)
        waitForIdle()
        onNodeWithText("Line $said").assertIsDisplayed()
    }

    /** Messages that come while the button is down leave the row under it where it is, so the click is its own (EDITOR-60). */
    @Test
    fun aClickIsItsMessagesHoweverManyComeMeanwhile() = runComposeUiTest {
        val log = Log()
        var said = 0
        fun say(count: Int) = repeat(count) { log.info("Line ${++said}") }
        say(30)
        setContent { EditorTheme { ConsolePanel(log, Modifier.size(700.dp, 300.dp)) } }
        for (meanwhile in listOf(0, 1, 5)) {
            say(3)
            waitForIdle()
            val pressed = "Line ${said - 2}"
            onNodeWithText(pressed).performMouseInput { moveTo(center); press() }
            repeat(meanwhile) {
                say(1)
                waitForIdle()
            }
            onRoot().performMouseInput { release() }
            waitForIdle()
            // Its row, where that is still in view, and the message whole beneath the list.
            onNode(hasText(pressed) and !hasClickAction()).assertIsDisplayed()
            onNodeWithText("Line $said").assertIsDisplayed()
        }
    }

    /** W3: a message's button comes over its row's end as it is pointed at; the message keeps its place and width. */
    @Test
    fun pointingAtAMessageBringsItsButtonOverItsEndAndTheMessageStaysPut() = runComposeUiTest {
        val log = Log()
        val message = "drawings/Bracket.cad: unknown constraint type sketch.RemovedLongAgo, kept as it was until the type comes back"
        log.warning(message)
        setContent { EditorTheme { ConsolePanel(log, Modifier.width(520.dp), locate = { CodeLocation(toolkit.files.FilePath.of("Main.kt"), 3) }) } }
        val before = onNodeWithText(message).fetchSemanticsNode().boundsInRoot
        onNodeWithText(message).performMouseInput { moveTo(center) }
        waitForIdle()
        assertEquals(before, onNodeWithText(message).fetchSemanticsNode().boundsInRoot, "the message did not move or change width")
    }

    /** However narrow the panel, its filter can be typed in and its bin pressed. */
    @Test
    fun aNarrowPanelKeepsItsFilterAndItsBin() = runComposeUiTest {
        val log = Log()
        log.info("Saved")
        setContent { EditorTheme { ConsolePanel(log, Modifier.size(260.dp, 300.dp)) } }
        assertTrue(onNodeWithText("Filter", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.let { it.width > 0 && it.right <= 260f })
        onNodeWithText("Saved").assertIsDisplayed()
        onNodeWithContentDescription("Clear the console").performClick()
        onAllNodesWithText("Saved").assertCountEquals(0)
    }

    /** A console whose filters are in its panel's top row: with room the field, without it a button that opens the field (EDITOR-ALIGN-21). */
    @Test
    fun theFiltersInATopRowFilterTheMessagesUnderIt() = runComposeUiTest {
        val log = Log()
        log.info("Saved")
        log.error("Boom")
        val view = ConsoleView(log)
        var width by mutableStateOf(700.dp)
        setContent {
            EditorTheme {
                Column(Modifier.size(width, 300.dp)) {
                    Row { ConsoleTopRow(view) }
                    ConsolePanel(view, Modifier.weight(1f))
                }
            }
        }
        onNodeWithContentDescription("errors: 1").performClick()
        onAllNodesWithText("Boom").assertCountEquals(0)
        onNodeWithContentDescription("errors: 1").performClick()
        onNodeWithText("Boom").assertIsDisplayed()
        assertEquals(700f, onNodeWithContentDescription("Clear the console").fetchSemanticsNode().boundsInRoot.right)
        onNodeWithText("Filter", useUnmergedTree = true).assertIsDisplayed()

        width = 420.dp
        waitForIdle()
        assertEquals(420f, onNodeWithContentDescription("Clear the console").fetchSemanticsNode().boundsInRoot.right)
        onNodeWithContentDescription("Filter").performClick()
        onNode(hasSetTextAction()).assertIsFocused().performTextInput("sav")
        onAllNodesWithText("Boom").assertCountEquals(0)
        // Wider and back, the filter is where it was; closing it shows every message again.
        width = 700.dp
        waitForIdle()
        onNode(hasSetTextAction()).assertTextContains("sav")
        width = 420.dp
        waitForIdle()
        onNodeWithContentDescription("Close the filter").performClick()
        onNodeWithText("Boom").assertIsDisplayed()
        onNodeWithContentDescription("errors: 1").assertIsDisplayed()

        onNodeWithContentDescription("Clear the console").performClick()
        onAllNodesWithText("Saved").assertCountEquals(0)
    }
}
