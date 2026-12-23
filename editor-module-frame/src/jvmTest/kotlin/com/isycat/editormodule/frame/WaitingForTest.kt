package com.isycat.editormodule.frame

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * While a program still opens what its window shows ([HostDocuments.waitingFor]), nothing the person does in the window
 * reaches it: no press, no key, no quick search; and a slow opening is said in the window. All of it comes back as the
 * opening ends. Common code, checked here on the JVM.
 */
@OptIn(ExperimentalTestApi::class)
class WaitingForTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private var pressed = 0

    // The program's start fills the window under its bar: a press on it counts.
    private val program = EditorProgram("notes", "Notes") { Box(Modifier.fillMaxSize().testTag("start").clickable { pressed++ }) }

    @Test
    fun noPressReachesTheWindowWhileTheProgramStillOpensWhatItShows() = runComposeUiTest {
        val keys = InputRouter(state, TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        state.waitingFor = "the project"
        waitForIdle()
        onNodeWithTag("waiting").assertExists()
        onRoot().performMouseInput { click(Offset(550f, 400f)) }
        waitForIdle()
        assertEquals(0, pressed, "a press while it waits reaches nothing")
        state.waitingFor = null
        waitForIdle()
        onNodeWithTag("waiting").assertDoesNotExist()
        onRoot().performMouseInput { click(Offset(550f, 400f)) }
        waitForIdle()
        assertEquals(1, pressed, "and reaches the window once it waits no more")
    }

    @Test
    fun noKeyReachesTheProgramWhileItStillOpensWhatItShows() = runComposeUiTest {
        state.settings.keymap.assign(Command.SHORTCUTS, KeyChord(KeyCodes.F1 + 8))
        val keys = InputRouter(state, TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        state.waitingFor = "the project"
        waitForIdle()
        onRoot().performKeyInput { pressKey(Key.F9) }
        waitForIdle()
        assertFalse(state.shortcutsOpen, "the shortcuts' key opens nothing while it waits")
        state.waitingFor = null
        waitForIdle()
        onRoot().performKeyInput { pressKey(Key.F9) }
        waitForIdle()
        assertTrue(state.shortcutsOpen, "and opens them once it waits no more")
    }

    @Test
    fun quickSearchDoesNotShowWhileTheProgramStillOpensWhatItShows() = runComposeUiTest {
        var searching by mutableStateOf(true)
        val keys = InputRouter(state, TextFocus()) {}
        setContent {
            EditorTheme {
                Box(Modifier.size(1100.dp, 700.dp)) {
                    EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = searching, onSearched = { searching = false })
                }
            }
        }
        state.waitingFor = "the project"
        waitForIdle()
        onNodeWithTag(toolkit.ui.QUICK_SEARCH_FIELD_TAG).assertDoesNotExist()
        state.waitingFor = null
        waitForIdle()
        onNodeWithTag(toolkit.ui.QUICK_SEARCH_FIELD_TAG).assertExists()
    }

    @Test
    fun aSlowOpeningIsSaidInTheWindowAndAQuickOneIsNot() = runComposeUiTest {
        val keys = InputRouter(state, TextFocus()) {}
        mainClock.autoAdvance = false
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        state.waitingFor = "the project"
        mainClock.advanceTimeBy(200)
        onNodeWithTag("waiting said").assertDoesNotExist()
        mainClock.advanceTimeBy(400)
        onNodeWithTag("waiting said").assertExists()
        state.waitingFor = null
        mainClock.advanceTimeBy(50)
        onNodeWithTag("waiting said").assertDoesNotExist()
    }

    private class Recorded : toolkit.ui.WindowControls {
        var minimised = 0
        var toggles = 0
        var moves = 0
        override val maximised = false
        override fun minimise() { minimised++ }
        override fun toggleMaximised() { toggles++ }
        override fun move() { moves++ }
    }

    /** A slow opening must not look like a window that hangs: the window is moved, put away and closed all the while. */
    @Test
    fun theWindowIsMovedPutAwayAndClosedWhileTheProgramStillOpensWhatItShows() = runComposeUiTest {
        var quits = 0
        val state = HostDocuments(
            "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), onQuit = { quits++ }, platform = DesktopHost(Dispatchers.Unconfined),
        )
        val controls = Recorded()
        val keys = InputRouter(state, TextFocus()) {}
        setContent {
            EditorTheme {
                Box(Modifier.size(1100.dp, 700.dp)) {
                    EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}, controls = controls)
                }
            }
        }
        state.waitingFor = "the project"
        waitForIdle()
        mainClock.advanceTimeBy(1000)
        onNodeWithContentDescription("Minimise").performMouseInput { click() }
        waitForIdle()
        assertEquals(1, controls.minimised, "minimise acts")
        onNodeWithContentDescription("Maximise").performMouseInput { click() }
        waitForIdle()
        assertEquals(1, controls.toggles, "maximise acts")
        // On the bar, left of the window's buttons and right of its title: its empty part or a tab, the same meanwhile.
        onRoot().performMouseInput { moveTo(Offset(600f, 20f)); press(); moveBy(Offset(80f, 0f)); release() }
        waitForIdle()
        assertEquals(1, controls.moves, "a press dragged on the bar moves the window")
        onRoot().performMouseInput { click(Offset(550f, 400f)) }
        waitForIdle()
        assertEquals(0, pressed, "while what is under the bar takes no press")
        onNodeWithContentDescription("Close").performMouseInput { click() }
        waitForIdle()
        assertEquals(1, quits, "and close closes it")
    }

    /** What has the keyboard hears no key either: Tab and Enter would press a button of the program's start. */
    @Test
    fun noKeyReachesWhatHasTheKeyboardWhileTheProgramStillOpensWhatItShows() = runComposeUiTest {
        val field = androidx.compose.ui.focus.FocusRequester()
        val typed = ArrayList<Key>()
        val program = EditorProgram("notes", "Notes") {
            Box(Modifier.fillMaxSize().onKeyEvent { typed += it.key; false }.focusRequester(field).clickable { pressed++ })
        }
        val keys = InputRouter(state, TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        runOnIdle { field.requestFocus() }
        state.waitingFor = "the project"
        waitForIdle()
        onRoot().performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(0, pressed, "Enter presses nothing while it waits")
        assertEquals(emptyList(), typed, "and what has the keyboard hears no key")
        state.waitingFor = null
        waitForIdle()
        onRoot().performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(1, pressed, "and presses it once it waits no more")
    }
}
