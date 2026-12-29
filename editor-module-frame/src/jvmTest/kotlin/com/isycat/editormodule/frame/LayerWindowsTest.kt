package com.isycat.editormodule.frame

import androidx.compose.ui.test.performClick
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.input.key.Key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.files.shown
import toolkit.ui.EditorTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A program drawn in one window or page (the browser's, a native program's) shows Preferences in a tab and the
 * keyboard shortcuts as a layer of it, as the desktop frame shows them in a window: the menu's entries do what they say on every
 * target. Common code, checked here on the JVM.
 */
@OptIn(ExperimentalTestApi::class)
class LayerWindowsTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }

    @Test
    fun preferencesShowInATabAndTheShortcutsAsALayerOfTheWindow() = runComposeUiTest {
        val keys = com.isycat.editormodule.host.InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        state.preferencesOpen = true
        waitForIdle()
        assertTrue(onAllNodesWithText("Preferences").fetchSemanticsNodes().isNotEmpty())
        onNodeWithText("Saved for you on this computer, not in any project.").assertExists()
        state.preferencesOpen = false
        state.shortcutsOpen = true
        waitForIdle()
        assertTrue(onAllNodesWithText("Keyboard shortcuts").fetchSemanticsNodes().isNotEmpty())
        onNodeWithText("Select all").assertExists()
        state.shortcutsOpen = false
        waitForIdle()
        onNodeWithText("Select all").assertDoesNotExist()
    }

    /** A program's own quick search or dialogs may be a module's layer: they open over Preferences as over a document. */
    @Test
    fun whatAModuleDrawsOverTheWindowShowsOverPreferencesToo() = runComposeUiTest {
        val module = object : com.isycat.editormodule.extension.EditorExtension {
            override val id = "test.layer"
            override val name = "Layer"
            override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION
            override fun install(host: com.isycat.editormodule.extension.EditorExtensionHost) = host.layer { toolkit.ui.Label("Drawn over the window") }
        }
        val state = HostDocuments("Notes", HostExtensions.of(listOf(module)), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = testPlatform())
        val keys = com.isycat.editormodule.host.InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        onNodeWithText("Drawn over the window").assertIsDisplayed()
        state.preferencesOpen = true
        waitForIdle()
        onNodeWithText("Drawn over the window").assertIsDisplayed()
    }

    @Test
    fun quickSearchsOwnKeyPressedInItPutsItAway() = runComposeUiTest {
        var searching by androidx.compose.runtime.mutableStateOf(false)
        var searches = 0
        val keys = com.isycat.editormodule.host.InputRouter(state, toolkit.ui.TextFocus()) { searches++; searching = true }
        setContent {
            EditorTheme {
                Box(Modifier.size(1100.dp, 700.dp)) {
                    EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = { searches++; searching = true }, searching = searching, onSearched = { searching = false })
                }
            }
        }
        searching = true
        waitForIdle()
        onNodeWithTag(toolkit.ui.QUICK_SEARCH_FIELD_TAG).assertExists()
        // Quick search's key, pressed in its field: Ctrl+Space, and on macOS Cmd+K (Spotlight keeps Cmd+Space).
        val mac = System.getProperty("os.name").startsWith("Mac")
        onNodeWithTag(toolkit.ui.QUICK_SEARCH_FIELD_TAG).performKeyInput {
            if (mac) withKeyDown(Key.MetaLeft) { pressKey(Key.K) } else withKeyDown(Key.CtrlLeft) { pressKey(Key.Spacebar) }
        }
        waitForIdle()
        assertFalse(searching, "pressed again, quick search's key put it away")
        assertEquals(0, searches, "and never opened it again")
        onNodeWithTag(toolkit.ui.QUICK_SEARCH_FIELD_TAG).assertDoesNotExist()
        assertEquals(null, state.searchDismiss, "nothing to put away once it is away")
    }

    @Test
    fun quickSearchFindsTheProgramsOwnAfterTheHostsWithTheQueryStagedAndItsWords() = runComposeUiTest {
        var ran = false
        val own = EditorProgram(
            "notes", "Notes",
            searchables = { listOf(toolkit.ui.SearchResult("Lamp post", "in Main", toolkit.ui.SearchKind.ENTITY, null) { ran = true }) },
            searchFinds = "entities and assets",
        ) { toolkit.ui.Label("Start a note") }
        val keys = com.isycat.editormodule.host.InputRouter(state, toolkit.ui.TextFocus()) {}
        state.searchQuery = "lamp"
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, own, LayerWindows, keys, composeKeys = true, search = {}, searching = true, onSearched = {}) } }
        }
        waitForIdle()
        assertEquals("", state.searchQuery, "the staged text is taken as it opens")
        onNodeWithText("Lamp post").assertExists()
        onNodeWithTag(toolkit.ui.QUICK_SEARCH_FIELD_TAG).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertTrue(ran, "Enter runs the program's own find, the only one for the text staged")
    }

    @Test
    fun oneNoticeShowsAtATimeWhatWentWrongFirst() = runComposeUiTest {
        val keys = com.isycat.editormodule.host.InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        state.notice = toolkit.ui.Notice("Exported 4 files", tone = com.isycat.compose.ditto.Tone.Good, goes = true)
        state.problem = "The disk is full"
        waitForIdle()
        onNodeWithText("The disk is full").assertExists()
        onNodeWithText("Exported 4 files").assertDoesNotExist()
        state.problem = null
        mainClock.advanceTimeBy(1_000)
        onNodeWithText("Exported 4 files").assertExists()
        mainClock.advanceTimeBy(toolkit.ui.NOTICE_STAYS_MS)
        waitForIdle()
        assertEquals(null, state.notice, "one that only says it is done goes by itself")
    }

    @Test
    fun aNoticeADocumentTellsShowsOverItsOwnWindowBeforeTheProgramsUntilItIsPutAway() = runComposeUiTest {
        assertTrue(state.new(NoteModule.NoteType))
        val note = checkNotNull(state.front)
        var torn by androidx.compose.runtime.mutableStateOf<toolkit.ui.TabWindow<com.isycat.editormodule.extension.EditorDocument>?>(null)
        setContent { EditorTheme { androidx.compose.foundation.layout.Column(Modifier.size(1100.dp, 700.dp)) { HostBody(state, program, state.frontOf(torn), torn) } } }
        val failed = toolkit.ui.Notice("Could not save the note", tone = com.isycat.compose.ditto.Tone.Failed)
        state.notice = toolkit.ui.Notice("Exported 4 files")
        assertTrue(state.documentContext.tell(failed, note))
        waitForIdle()
        onNodeWithText("Could not save the note").assertIsDisplayed()
        onNodeWithText("Exported 4 files").assertDoesNotExist()
        state.tearOff(note, null)
        waitForIdle()
        onNodeWithText("Could not save the note").assertDoesNotExist()
        torn = state.windows.windowOf(note)
        waitForIdle()
        onNodeWithText("Could not save the note").assertIsDisplayed()
        state.documentContext.putAway(toolkit.ui.Notice("Could not save the note"))
        waitForIdle()
        onNodeWithText("Could not save the note").assertIsDisplayed()
        state.documentContext.putAway(failed)
        waitForIdle()
        onNodeWithText("Could not save the note").assertDoesNotExist()
    }

    /** A document reads and writes its file off the interface's thread, and says there what came of it: as the window is first drawn too. */
    @Test
    fun aNoticeIsToldAndPutAwayFromAnyThread() = androidx.compose.ui.test.v2.runComposeUiTest {
        val failed = toolkit.ui.Notice("Could not save the note", tone = com.isycat.compose.ditto.Tone.Failed)
        var first = true
        setContent {
            EditorTheme { androidx.compose.foundation.layout.Column(Modifier.size(1100.dp, 700.dp)) { HostBody(state, program, null, null) } }
            if (first) {
                first = false
                kotlin.concurrent.thread { state.documentContext.tell(failed) }.join()
            }
        }
        waitForIdle()
        onNodeWithText("Could not save the note").assertIsDisplayed()
        kotlin.concurrent.thread { state.documentContext.putAway(failed) }.join()
        waitForIdle()
        onNodeWithText("Could not save the note").assertDoesNotExist()
        kotlin.concurrent.thread { state.documentContext.tell(failed) }.join()
        waitForIdle()
        onNodeWithText("Could not save the note").assertIsDisplayed()
    }

    @Test
    fun aDialogOfTheWindowHasItsKeysToItself() = runComposeUiTest {
        val keys = com.isycat.editormodule.host.InputRouter(state, toolkit.ui.TextFocus()) {}
        val about = EditorProgram("notes", "Notes", about = com.isycat.editormodule.host.ProgramAbout("Keeps notes.", "1.2")) { toolkit.ui.Label("Start a note") }
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, about, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        val shortcuts = checkNotNull(state.settings.keymap.chords(com.isycat.editormodule.Command.SHORTCUTS).firstOrNull())
        com.isycat.editormodule.host.hostMenu(state, about) {}.single { it.label == "About Notes" }.action()
        waitForIdle()
        onNodeWithText("Keeps notes.").assertExists()
        assertFalse(keys.only(shortcuts), "the program's keys do nothing under it")
        assertFalse(state.shortcutsOpen)
        onNodeWithText("Keeps notes.").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertFalse(state.aboutOpen)
        assertTrue(keys.only(shortcuts), "and act again once it is away")
    }

    @Test
    fun aboutShowsAndCopiesAProgramsFacts() = runComposeUiTest {
        val keys = com.isycat.editormodule.host.InputRouter(state, toolkit.ui.TextFocus()) {}
        var graphics = "not known yet"
        val about = com.isycat.editormodule.host.ProgramAbout("Keeps notes.", "1.2", facts = { listOf("Graphics" to graphics, "Java" to "25.0.1") })
        val program = EditorProgram("notes", "Notes", about = about) { toolkit.ui.Label("Start a note") }
        var copied: String? = null
        @Suppress("DEPRECATION")
        val clipboard = object : androidx.compose.ui.platform.ClipboardManager {
            override fun setText(annotatedString: androidx.compose.ui.text.AnnotatedString) { copied = annotatedString.text }
            override fun getText() = copied?.let { androidx.compose.ui.text.AnnotatedString(it) }
        }
        setContent {
            @Suppress("DEPRECATION")
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalClipboardManager provides clipboard) {
                EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
            }
        }
        waitForIdle()
        graphics = "A graphics card"
        state.aboutOpen = true
        waitForIdle()
        onNodeWithText("Java").assertExists()
        onNodeWithText("A graphics card").assertExists()
        onNodeWithContentDescription(com.isycat.compose.ditto.DittoWords().copyAbout).performClick()
        assertEquals("Notes 1.2\nGraphics: A graphics card\nJava: 25.0.1", copied)
    }

    @Test
    fun aLinkInAboutClosesItAndGoesOn() = runComposeUiTest {
        val keys = com.isycat.editormodule.host.InputRouter(state, toolkit.ui.TextFocus()) {}
        var openAtPress: Boolean? = null
        val about = com.isycat.editormodule.host.ProgramAbout("Keeps notes.", "1.2", links = listOf("Third-party licences" to { openAtPress = state.aboutOpen }))
        val program = EditorProgram("notes", "Notes", about = about) { toolkit.ui.Label("Start a note") }
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        state.aboutOpen = true
        waitForIdle()
        onNodeWithText("Third-party licences").performClick()
        waitForIdle()
        assertEquals(false, openAtPress)
        onNodeWithText("Keeps notes.").assertDoesNotExist()
    }

    @Test
    fun aboutLeadsToTheLicencesAProgramHandsOver() = runComposeUiTest {
        val keys = com.isycat.editormodule.host.InputRouter(state, toolkit.ui.TextFocus()) {}
        var broken = false
        val read: suspend () -> List<com.isycat.compose.ditto.Licence> = {
            if (broken) error("no such file")
            listOf(com.isycat.compose.ditto.Licence("A library", "Its text"), com.isycat.compose.ditto.Licence("Another", "The other's text"))
        }
        val about = com.isycat.editormodule.host.ProgramAbout("Keeps notes.", "1.2", licences = read)
        val program = EditorProgram("notes", "Notes", about = about) { toolkit.ui.Label("Start a note") }
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        state.aboutOpen = true
        waitForIdle()
        onNodeWithText("Third-party licences").performClick()
        waitForIdle()
        onNodeWithText("Keeps notes.").assertDoesNotExist()
        onNodeWithText("Its text").assertIsDisplayed()
        onNodeWithText("Another").performClick()
        onNodeWithText("The other's text").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertFalse(state.aboutOpen)
        onNodeWithText("Another").assertDoesNotExist()
        broken = true
        state.aboutOpen = true
        waitForIdle()
        onNodeWithText("Third-party licences").performClick()
        waitForIdle()
        assertFalse(state.aboutOpen)
        assertEquals("Could not read the licences: no such file", state.problem)
    }

    @Test
    fun aProgramWithAnActionBarAsksOnceHowManyButtons() = runComposeUiTest {
        val directory = java.nio.file.Files.createTempDirectory("asks")
        val kept = toolkit.files.Preferences(directory)
        fun opened() = HostDocuments("Notes", HostExtensions.of(emptyList()), Log(), WindowDialogs, CoroutineScope(Dispatchers.Unconfined), settings = com.isycat.editormodule.host.HostSettings(kept, com.isycat.editormodule.Command.STANDARD, EditorProgram.SCOPES), platform = testPlatform())
        val hide = com.isycat.compose.ditto.Tool("Hide", toolkit.ui.Icons.Scene) {}
        val program = EditorProgram("notes", "Notes", actionBar = com.isycat.editormodule.host.ActionBarPiece(listOf(listOf(hide)), listOf(listOf(hide, hide)))) { toolkit.ui.Label("Start a note") }
        var state by androidx.compose.runtime.mutableStateOf(opened())
        setContent {
            androidx.compose.runtime.key(state) {
                val keys = androidx.compose.runtime.remember { com.isycat.editormodule.host.InputRouter(state, toolkit.ui.TextFocus()) {} }
                EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
            }
        }
        onNodeWithText("How many buttons do you want?").assertExists()
        onNodeWithText("Clicky").performClick()
        waitForIdle()
        onNodeWithText("How many buttons do you want?").assertDoesNotExist()
        assertEquals(com.isycat.compose.ditto.BarFill.Clicky, state.settings.actionBar)
        state = opened()
        waitForIdle()
        onNodeWithText("How many buttons do you want?").assertDoesNotExist()
        assertEquals(com.isycat.compose.ditto.BarFill.Clicky, state.settings.actionBar, "kept for every program")
    }

    @Test
    fun aProgramWithNoStartOfItsOwnShowsTheHosts() = runComposeUiTest {
        val state = HostDocuments("Notes", HostExtensions.of(emptyList()), Log(), WindowDialogs, CoroutineScope(Dispatchers.Unconfined), platform = testPlatform())
        val directory = toolkit.files.FilePath.of(java.nio.file.Files.createTempDirectory("worked").toString())
        state.openDirectory(directory)
        val program = EditorProgram("notes", "Notes", about = com.isycat.editormodule.host.ProgramAbout("Keeps notes.", "1.2"), directories = true)
        val keys = com.isycat.editormodule.host.InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        for (text in listOf("Keeps notes.", "Open a directory…", "Open…", "Recent", directory.shown)) onNodeWithText(text).assertExists()
    }
}
