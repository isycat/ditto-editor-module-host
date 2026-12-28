package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsAside
import com.isycat.compose.ditto.SettingsSection
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.appshell.PreferencesPage
import toolkit.ui.EditorTheme
import toolkit.ui.Icons
import toolkit.ui.Label

/** A document opens the program's Preferences at a page of its choosing, and puts them away, in the window's own Preferences. */
@OptIn(ExperimentalTestApi::class)
class HostPreferencesTest {
    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), WindowDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val program = EditorProgram(
        "notes",
        "Notes",
        pages = { listOf(PreferencesPage("Paper", Icons.File, "How notes look") { Label("Ruled lines") }) },
    ) { Label("Start a note") }

    /** The pages every program has come first: its first, General in most, then the keys. */
    @Test
    fun theKeyboardPageComesAfterTheProgramsFirst() {
        fun page(title: String) = PreferencesPage(title, Icons.File, title) { Label(title) }
        val program = EditorProgram("notes", "Notes", pages = { listOf(page("General"), page("Paper"), page("Ink")) }) {}
        assertEquals(listOf("General", "Keyboard", "Paper", "Ink"), hostPreferencesPages(state, program).map { it.title })
    }

    @Test
    fun aDocumentOpensPreferencesAtAPageAndPutsThemAway() = runComposeUiTest {
        val keys = InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        state.documentContext.openPreferences("keyboard")
        waitForIdle()
        onNodeWithText("Ruled lines").assertDoesNotExist()
        state.documentContext.openPreferences("paper")
        waitForIdle()
        onNodeWithText("Ruled lines").assertExists()
        state.documentContext.closePreferences()
        waitForIdle()
        assertFalse(state.preferencesOpen)
        onNodeWithText("Ruled lines").assertDoesNotExist()
    }

    /** Pages under a page show only while it or one of them is open (EDITOR-ALIGN-22), and a picked thing's settings close by themselves (EDITOR-ALIGN-20). */
    @Test
    fun pagesFoldByThemselvesAndEscapePutsAPickedThingsSettingsAwayFirst() = runComposeUiTest {
        var picked by mutableStateOf<String?>(null)
        val program = EditorProgram("notes", "Notes", pages = {
            listOf(PreferencesPage.of(
                "Paper", Icons.File, "How notes look",
                pages = listOf(PreferencesPage("Margins", Icons.File, "The room at the sides") { Label("Wide margins") }),
                aside = { picked?.let { SettingsAside(it, { picked = null }) { Label("Its lines") } } },
            ) { listOf(SettingsSection("Rules", listOf(Setting("Kinds", row = { ItemList(listOf(ListItem("a", "Ruled")), picked, { picked = it }) })))) })
        }) { Label("Start a note") }
        val keys = InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        state.documentContext.openPreferences("keyboard")
        waitForIdle()
        onNodeWithText("Margins").assertDoesNotExist()
        state.documentContext.openPreferences("margins")
        waitForIdle()
        onNodeWithText("Wide margins").assertExists()
        onNodeWithText("Paper").performClick()
        onNodeWithText("Margins").assertExists()
        onNodeWithText("Ruled").performClick()
        onNodeWithText("Its lines").assertExists()
        onNodeWithText("Ruled").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithText("Its lines").assertDoesNotExist()
        assertTrue(state.preferencesOpen)
    }

    /** With no room for both, the list of pages comes first; Back goes from a page to it, and only then to what is behind Preferences. */
    @Test
    fun backGoesFromAPageToTheListWhereOnlyOneFits() = runComposeUiTest {
        val keys = InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(390.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        state.openPreferences()
        waitForIdle()
        onNodeWithText("Ruled lines").assertDoesNotExist()
        onNodeWithText("Paper").performClick()
        waitForIdle()
        onNodeWithText("Ruled lines").assertExists()
        assertTrue(state.step(back = true))
        waitForIdle()
        onNodeWithText("Ruled lines").assertDoesNotExist()
        onNodeWithText("Paper").assertExists()
        assertTrue(state.step(back = false), "Forward to the page again")
        waitForIdle()
        onNodeWithText("Ruled lines").assertExists()
        state.step(back = true)
        state.step(back = true)
        assertTrue(state.preferencesListed)
        state.openPreferences("paper")
        waitForIdle()
        onNodeWithText("Ruled lines").assertExists()
        state.preferencesOpen = false
        state.openPreferences()
        waitForIdle()
        onNodeWithText("Ruled lines").assertDoesNotExist()
    }

    /** Beside its list a page has no step of its own to take. */
    @Test
    fun backIsNotPreferencesWhereTheListStandsBesideThePage() = runComposeUiTest {
        shows()
        state.openPreferences("paper")
        waitForIdle()
        state.step(back = true)
        assertFalse(state.preferencesListed)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.shows() {
        val keys = InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.escape() {
        onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
    }

    @Test
    fun escapePutsPreferencesAwayAndTheDocumentUsedBeforeIsInFront() = runComposeUiTest {
        shows()
        assertTrue(state.new(NoteModule.NoteType))
        val first = checkNotNull(state.front)
        assertTrue(state.new(NoteModule.NoteType))
        state.show(first)
        state.preferencesOpen = true
        waitForIdle()
        escape()
        assertFalse(state.preferencesOpen)
        assertSame(first, state.front, "not the tab beside")
        escape()
        assertSame(first, state.front, "a document's own Escape closes nothing")
    }

    @Test
    fun howeverPreferencesCloseTheDocumentUsedBeforeIsInFront() = runComposeUiTest {
        shows()
        assertTrue(state.new(NoteModule.NoteType))
        val first = checkNotNull(state.front)
        assertTrue(state.new(NoteModule.NoteType))
        state.show(first)
        val ways = listOf<Pair<String, () -> Unit>>(
            "their tab's close button" to { state.close(checkNotNull(state.front)) },
            "a module" to { state.documentContext.closePreferences() },
            "a module, as a document" to { state.documentContext.close(checkNotNull(state.front)) },
            "the program" to { state.preferencesOpen = false },
        )
        for ((way, close) in ways) {
            state.preferencesOpen = true
            waitForIdle()
            close()
            assertFalse(state.preferencesOpen, way)
            assertSame(first, state.front, "$way: not the tab beside")
        }
    }

    @Test
    fun preferencesClosedFromAnotherWindowLeaveThatOneInUse() = runComposeUiTest {
        shows()
        val (first, _, torn) = List(3) {
            assertTrue(state.new(NoteModule.NoteType))
            checkNotNull(state.front)
        }
        state.show(first)
        state.preferencesOpen = true
        state.tearOff(torn, null)
        val window = checkNotNull(state.active)
        state.documentContext.closePreferences()
        assertFalse(state.preferencesOpen)
        assertSame(first, state.frontOf(null), "not the tab beside")
        assertSame(window, state.active)
        assertSame(torn, state.front)
    }

    @Test
    fun preferencesWhoseCoveredDocumentClosedGiveWayToTheTabBeside() = runComposeUiTest {
        shows()
        assertTrue(state.new(NoteModule.NoteType))
        val first = checkNotNull(state.front)
        assertTrue(state.new(NoteModule.NoteType))
        val second = checkNotNull(state.front)
        state.preferencesOpen = true
        state.open.drop(second)
        state.preferencesOpen = false
        assertSame(first, state.front, "not the program's start, with a tab open")
    }

    @Test
    fun preferencesOpenedOverTheStartGoBackToIt() = runComposeUiTest {
        shows()
        assertTrue(state.new(NoteModule.NoteType))
        state.showStart()
        state.preferencesOpen = true
        state.preferencesOpen = false
        assertEquals(null, state.front)
    }

    @Test
    fun escapeIsFirstWhatIsUsedInPreferences() = runComposeUiTest {
        shows()
        state.openPreferences("keyboard")
        waitForIdle()
        // Its search: what is typed goes, then the field lets go, then Preferences do.
        onNodeWithText("Search settings").performClick()
        onNode(hasSetTextAction() and isFocused()).performTextInput("und")
        waitForIdle()
        escape()
        assertTrue(state.preferencesOpen, "the search's text went")
        onNodeWithText("Search settings").assertExists()
        escape()
        if (state.preferencesOpen) escape()
        assertFalse(state.preferencesOpen)

        // An open list.
        state.openPreferences("keyboard")
        waitForIdle()
        onAllNodesWithText("Everywhere").onFirst().performClick()
        waitForIdle()
        onNodeWithText("In a document's tab").assertExists()
        escape()
        onNodeWithText("In a document's tab").assertDoesNotExist()
        assertTrue(state.preferencesOpen, "the list closed")

        // Keys being recorded.
        val row = onNodeWithText("Undo").fetchSemanticsNode().boundsInRoot
        val scope = onAllNodesWithText("Everywhere").onFirst().fetchSemanticsNode().boundsInRoot
        onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset((row.right + scope.left) / 2 + 60, row.center.y + 8)) }
        waitForIdle()
        onNodeWithText("Press the keys", substring = true).assertExists()
        escape()
        onNodeWithText("Press the keys", substring = true).assertDoesNotExist()
        assertTrue(state.preferencesOpen, "the recording ended")
        escape()
        assertFalse(state.preferencesOpen)
    }

    @Test
    fun aPressOnANoticeLeavesTheDocumentItsKeys() = runComposeUiTest {
        shows()
        assertTrue(state.new(NoteModule.NoteType))
        state.notice = toolkit.ui.Notice("Exported 4 files")
        waitForIdle()
        for (document in listOf(true, false)) {
            state.keysToFront = document
            onNodeWithText("Exported 4 files").performTouchInput { click() }
            waitForIdle()
            assertEquals(document, state.keysToFront)
        }
    }

    @Test
    fun escapePutsPreferencesAwayWhateverWasPressedBefore() = runComposeUiTest {
        shows()
        assertTrue(state.new(NoteModule.NoteType))
        waitForIdle()
        // As a press in a side panel leaves it.
        state.keysToFront = false
        state.preferencesOpen = true
        waitForIdle()
        escape()
        assertFalse(state.preferencesOpen)
    }
}
