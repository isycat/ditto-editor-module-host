package com.isycat.editormodule.frame

import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.ShortcutRow
import toolkit.files.filePath
import toolkit.files.FilePath
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.ui.EditorTheme
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.sample.NoteModule
import com.isycat.editormodule.host.hostKey
import com.isycat.editormodule.host.hostMenu
import com.isycat.editormodule.host.hostSearchables
import com.isycat.editormodule.host.perform

/**
 * A program on the host alone, as dittoCAD's runs: its window's screen drawn headless with a note module's document,
 * its menu's keys and actions, and its command line, with no engine's class on the class path
 * ([HostWithoutEngineTest] checks that).
 */
@OptIn(ExperimentalTestApi::class)
class HostWindowTest {
    private val scratch: Path = Files.createTempDirectory("host-window")
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    @Test
    fun theScreenShowsTheStartThenADocumentInItsTab() = runComposeUiTest {
        setContent { EditorTheme { Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, program, null, WindowState(), {}) } } }
        waitForIdle()
        onNodeWithText("Start a note").assertExists()
        state.open(scratch.resolve("Shopping.note").also { Files.writeString(it, "note: eggs") }.filePath)
        waitForIdle()
        onNodeWithText("Shopping.note").assertExists()
        onNodeWithText("note: eggs").assertExists()
        onNodeWithText("Start a note").assertDoesNotExist()
    }

    /** The plus after the tabs does what New does; a program whose tabs open from elsewhere has none. */
    @Test
    fun aPlusAfterTheTabsBeginsANewDocument() = runComposeUiTest {
        var shown by androidx.compose.runtime.mutableStateOf(program)
        setContent { EditorTheme { Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, shown, null, WindowState(), {}) } } }
        state.open(scratch.resolve("Shopping.note").also { Files.writeString(it, "note: eggs") }.filePath)
        waitForIdle()
        onNodeWithText("Start a note").assertDoesNotExist()
        onNodeWithContentDescription("New tab").performClick()
        waitForIdle()
        onNodeWithText("Start a note").assertExists()
        shown = EditorProgram("notes", "Notes", newTab = false) { toolkit.ui.Label("Start a note") }
        waitForIdle()
        onNodeWithContentDescription("New tab").assertDoesNotExist()
    }

    /** Home's tip has New's keys where New shows the start, and none where New makes a document. */
    @Test
    fun homesTipHasTheKeysThatShowTheStart() {
        for (makes in listOf(false, true)) runComposeUiTest {
            val state = HostDocuments(
                "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
                platform = DesktopHost(Dispatchers.Unconfined), newMakesDocument = makes,
            )
            setContent { EditorTheme { Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, program, null, WindowState(), {}) } } }
            waitForIdle()
            onAllNodesWithText("N").assertCountEquals(0)
            onNodeWithContentDescription("Start").performMouseInput { moveTo(center) }
            mainClock.advanceTimeBy(2000)
            waitForIdle()
            onNodeWithText("Start").assertExists()
            onAllNodesWithText("N").assertCountEquals(if (makes) 0 else 1)
        }
    }

    /** Files carried in from another program find the tab they are held over by its place in the bar, the start's too. */
    @Test
    fun theBarSaysWhichTabSomethingCarriedIsOver() = runComposeUiTest {
        val carry = com.isycat.editormodule.host.WindowCarry(state, program, CoroutineScope(Dispatchers.Unconfined))
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalWindowCarry provides carry) {
                EditorTheme { Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, program, null, WindowState(), {}) } }
            }
        }
        state.open(scratch.resolve("Shopping.note").also { Files.writeString(it, "note: eggs") }.filePath)
        waitForIdle()
        assertEquals<Any?>(state.documents.single(), carry.tabAt(onNodeWithText("Shopping.note").fetchSemanticsNode().boundsInRoot.center))
        assertEquals<Any?>(com.isycat.editormodule.host.WindowCarry.Start, carry.tabAt(onNodeWithContentDescription("Start").fetchSemanticsNode().boundsInRoot.center))
        assertEquals(null, carry.tabAt(androidx.compose.ui.geometry.Offset(550f, 500f)))
    }

    /** The start scrolls while files from another program are held near its end, with nothing from the program. */
    @Test
    fun theStartScrollsWhileFilesAreHeldNearItsEnd() = runComposeUiTest {
        val carry = com.isycat.editormodule.host.WindowCarry(state, program, CoroutineScope(Dispatchers.Unconfined))
        for (name in listOf("Eggs", "Milk", "Tea", "Jam", "Salt")) state.open(scratch.resolve("$name.note").also { Files.writeString(it, "note: $name") }.filePath)
        state.showStart()
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalWindowCarry provides carry) {
                EditorTheme { Box(Modifier.size(1100.dp, 240.dp)) { HostScreen(state, EditorProgram("notes", "Notes"), null, WindowState(), {}) } }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        fun top() = onNodeWithText("Recent").fetchSemanticsNode().positionInRoot.y
        val before = top()
        carry.over(com.isycat.editormodule.Carried(listOf(FilePath.of("/cat.note")), emptyList()), androidx.compose.ui.geometry.Offset(700f, 232f))
        mainClock.advanceTimeBy(500)
        assertTrue(top() < before)
        carry.left()
        mainClock.advanceTimeBy(100)
        val rests = top()
        mainClock.advanceTimeBy(500)
        assertEquals(rests, top(), "they left")
    }

    /** What the plus opens is the program's to say, and New does what it did. */
    @Test
    fun aPlusOpensWhatTheProgramSays() = runComposeUiTest {
        var opened = 0
        val own = EditorProgram("notes", "Notes", onNewTab = { opened++ }) { toolkit.ui.Label("Start a note") }
        setContent { EditorTheme { Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, own, null, WindowState(), {}) } } }
        state.open(scratch.resolve("Shopping.note").also { Files.writeString(it, "note: eggs") }.filePath)
        waitForIdle()
        onNodeWithContentDescription("New tab").performClick()
        waitForIdle()
        assertEquals(1, opened)
        onNodeWithText("Start a note").assertDoesNotExist()
        perform(state, Command.NEW)
        waitForIdle()
        assertEquals(1, opened)
        onNodeWithText("Start a note").assertExists()
    }

    @Test
    fun theMenuNamesEachCommandsKeysAndRunsIt() {
        state.open(scratch.resolve("Shopping.note").also { Files.writeString(it, "note: eggs") }.filePath)
        val note = state.front as NoteModule.Note
        note.add("milk")
        fun menu() = hostMenu(state, program) {}.filter { it.label != null }
        val undo = menu().single { it.shortcut == state.settings.keymap.label(Command.UNDO) }
        assertEquals(state.settings.keymap.label(Command.SAVE), menu().single { it.label == "Save" }.shortcut)
        undo.action()
        assertEquals("note: eggs", note.text)
        assertTrue(perform(state, Command.REDO), "a key's command runs as its menu entry does")
        assertEquals("note: eggs milk", note.text)
    }

    @Test
    fun aProgramsIdIsADirectoryName() {
        for (wrong in listOf("", ".", "a/b", "DittoCAD")) assertFailsWith<IllegalArgumentException>(wrong) { EditorProgram(wrong, "Notes") {} }
    }

    @Test
    fun theCommandLineIsRead() {
        val run = EditorRun.of(arrayOf("--off-screen", "--quit-after", "2.5", "a.note"))!!
        assertTrue(run.offScreen)
        assertEquals(2.5, run.quitAfter)
        assertEquals(listOf(Path("a.note").toAbsolutePath().normalize()), run.files)
        val said = ArrayList<String>()
        assertNull(EditorRun.of(arrayOf("--wrong"), said::add))
        assertNull(EditorRun.of(arrayOf("--quit-after"), said::add))
        assertEquals(listOf("unknown option --wrong", "--quit-after needs seconds"), said)
    }

    @Test
    fun quickSearchFindsAMenusEntriesHoweverDeepSaidToBeFromTheSubmenusTheyAreIn() {
        var made = ""
        val deep = EditorProgram(
            "notes", "Notes",
            menu = {
                listOf(
                    toolkit.ui.MenuItem("Entity", children = listOf(
                        toolkit.ui.MenuItem("Composition", children = listOf(toolkit.ui.MenuItem("Create lamp post") { made = "lamp post" })),
                        toolkit.ui.MenuItem("Create empty") { made = "empty" },
                    )),
                )
            },
        ) { toolkit.ui.Label("Start") }
        val documents = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        val found = hostSearchables(documents, deep) {}
        val lamp = found.single { it.title == "Create lamp post" }
        assertEquals("Notes › Entity › Composition", lamp.detail)
        assertEquals("Notes › Entity", found.single { it.title == "Create empty" }.detail)
        assertTrue(found.none { it.title == "Composition" || it.title == "Entity" }, "a submenu is found by its entries, never as a command of its own")
        lamp.run()
        assertEquals("lamp post", made)
    }

    @Test
    fun preferencesAndTheShortcutsOpenFromTheMenuAndTheirKeysWithTheModulesOwn() {
        var counted = 0
        val module = object : com.isycat.editormodule.extension.EditorExtension {
            override val id = "test.counter"
            override val name = "Counter"
            override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION
            override fun install(host: com.isycat.editormodule.extension.EditorExtensionHost) {
                host.command(com.isycat.editormodule.extension.ExtensionCommand("Count the notes", "Counts them") { counted++ })
                host.shortcuts("Files", listOf(com.isycat.editormodule.extension.ShortcutLine.Gesture("Drop a file", "Open it")))
            }
        }
        val documents = HostDocuments(
            "Notes", HostExtensions.of(listOf(NoteModule(), module)), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
        )
        val menu = hostMenu(documents, program) {}
        assertEquals(documents.settings.keymap.label(Command.PREFERENCES), menu.single { it.label == "Preferences" }.shortcut)
        menu.single { it.label == "Keyboard shortcuts" }.action()
        assertTrue(documents.shortcutsOpen)
        assertTrue(perform(documents, Command.PREFERENCES))
        assertTrue(documents.preferencesOpen)
        assertEquals(listOf("Keyboard"), hostPreferencesPages(documents, program).map { it.title })
        hostSearchables(documents, program) {}.single { it.title == "Count the notes" }.run()
        assertEquals(1, counted)
        val files = shortcutGroups(HOST_SHORTCUTS, documents.extensions.shortcuts).single { it.title == "Files" }
        assertTrue(files.rows.any { it is ShortcutRow.Gesture && it.does == "Open it" }, "a module's line in the host's group")
    }

    @Test
    fun theProgramsKeysRunItsCommandsAsThePersonBoundThem() {
        state.open(scratch.resolve("Shopping.note").also { Files.writeString(it, "note: eggs") }.filePath)
        val keymap = state.settings.keymap
        fun press(command: Command, interfaceHasKeys: Boolean): Boolean {
            val chord = keymap.chords(command).first()
            // As the system sends it: on macOS the chord's Ctrl is Cmd, and its macOS Control is Ctrl.
            val mac = System.getProperty("os.name").startsWith("Mac")
            val control = if (mac) java.awt.event.InputEvent.META_DOWN_MASK else java.awt.event.InputEvent.CTRL_DOWN_MASK
            val modifiers = (if (chord.control) control else 0) or (if (chord.macControl) java.awt.event.InputEvent.CTRL_DOWN_MASK else 0) or
                (if (chord.shift) java.awt.event.InputEvent.SHIFT_DOWN_MASK else 0) or (if (chord.alt) java.awt.event.InputEvent.ALT_DOWN_MASK else 0)
            val event = java.awt.event.KeyEvent(object : java.awt.Component() {}, java.awt.event.KeyEvent.KEY_PRESSED, 0L, modifiers, chord.key, java.awt.event.KeyEvent.CHAR_UNDEFINED)
            return hostKey(InputRouter(state, toolkit.ui.TextFocus()) {}, event, interfaceHasKeys)
        }
        assertTrue(press(Command.SHORTCUTS, interfaceHasKeys = true))
        assertTrue(state.shortcutsOpen)
        assertTrue(press(Command.PREFERENCES, interfaceHasKeys = true))
        assertTrue(state.preferencesOpen)
        assertTrue(press(Command.CLOSE_TAB, interfaceHasKeys = false))
        assertFalse(state.preferencesOpen, "in a tab, closed as one")
        // Close takes the keys the person gave it.
        keymap.assign(Command.CLOSE_TAB, toolkit.appshell.keys.KeyChord(java.awt.event.KeyEvent.VK_Q, control = true, shift = true))
        assertTrue(press(Command.CLOSE_TAB, interfaceHasKeys = false))
        assertNull(state.front)
        keymap.resetAll()
    }

    @Test
    fun theKeyboardPageOfAProgramWithNoMainViewOffersWhereKeysAct() = runComposeUiTest {
        assertEquals(listOf(toolkit.appshell.keys.KeyScope.DOCUMENT, toolkit.appshell.keys.KeyScope.EVERYWHERE), program.keyScopes)
        assertFailsWith<IllegalArgumentException> { HostSettings(null, Command.STANDARD, EditorProgram("cad", "CAD", mainView = "the model view") {}.keyScopes) }
        setContent { EditorTheme { Box(Modifier.size(700.dp, 600.dp)) { toolkit.appshell.PreferencesContent(hostPreferencesPages(state, program), hostPreferencesPages(state, program).single { it.title == "Keyboard" }, Modifier) {} } } }
        waitForIdle()
        // Opening a command's "where" lists the program's scopes by name.
        onAllNodesWithText("Everywhere")[0].performClick()
        waitForIdle()
        onAllNodesWithText("In a document's tab")[0].assertExists()
    }
}
