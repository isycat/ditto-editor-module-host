package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.PanelSide
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.host.PANELS
import com.isycat.editormodule.host.Pane
import com.isycat.editormodule.host.hostMenu
import com.isycat.editormodule.host.hostSearchables
import com.isycat.editormodule.host.perform
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.files.FilePath
import toolkit.files.filePath
import toolkit.text.Catalog
import toolkit.text.English
import toolkit.text.Languages
import toolkit.text.loc
import toolkit.text.messageId
import toolkit.ui.EditorTheme
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A panel's show command: in the keymap with the panel's keys, in the View menu, and taking the keyboard to the panel and back. */
@OptIn(ExperimentalTestApi::class)
class PanelCommandsTest {
    private val scratch = Files.createTempDirectory("panel-commands")
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val alt7 = KeyChord(KeyCodes.DIGIT_7, alt = true)

    private val outline = object : EditorPanel<PanelPlace> {
        override val id = "OUTLINE"
        override val title = "Outline"
        override val icon: ImageVector get() = Icons.File
        override val side get() = PanelSide.LEFT
        override val showKeys get() = listOf(alt7)

        @Composable
        override fun Content(place: PanelPlace, modifier: Modifier) {
            BasicTextField("", {}, Modifier.testTag("filter"))
        }
    }
    private open class Said(override val id: String, override val title: String, override val side: PanelSide) : EditorPanel<PanelPlace> {
        override val icon: ImageVector get() = Icons.File

        @Composable
        override fun Content(place: PanelPlace, modifier: Modifier) = toolkit.ui.Label("$title here")
    }

    /** One that belongs to the shopping list and does not show with nothing in front. */
    private val prices = object : Said("PRICES", "Prices", PanelSide.RIGHT) {
        override val showsAlone get() = false
        override fun showsBeside(front: EditorDocument) = front.title.startsWith("Shopping")
    }

    /** One docked in the middle, and one with nothing in it that takes the keyboard. */
    private val world = Said("WORLD", "World", PanelSide.MIDDLE)
    private val numbers = Said("NUMBERS", "Numbers", PanelSide.RIGHT)

    /** One that shows beside the shopping list alone. */
    private val list = object : Said("LIST", "List", PanelSide.RIGHT) {
        override fun showsBeside(front: EditorDocument) = front.title.startsWith("Shopping")
        override fun showsBesidePanel(middle: EditorPanel<*>) = false
    }
    private val module = object : EditorExtension {
        override val id = "test.outline"
        override val name = "Outline"
        override val apiVersion = EditorModuleApi.VERSION
        override fun install(host: EditorExtensionHost) {
            host.panel(outline)
            host.panel(world)
            host.panel(numbers)
            host.panel(list)
        }
    }
    private val extensions = HostExtensions.of(listOf(NoteModule(), module))
    private val state = HostDocuments(
        "Notes", extensions, Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
        settings = HostSettings(null, Command.STANDARD + extensions.panelCommands, EditorProgram.SCOPES), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }
    private val command = extensions.panelCommands.first()

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    @Test
    fun theCommandIsInTheKeymapWithThePanelsKeys() {
        assertEquals("panel-outline", command.id)
        assertEquals("Outline", command.title)
        assertEquals(PANELS, command.heading)
        assertEquals(listOf(alt7), state.settings.keymap.chords(command))
        assertEquals(command, state.settings.keymap.command(alt7))
    }

    @Test
    fun theViewMenuListsEachPanelWithItsKeyAndQuickSearchFindsIt() {
        val view = hostMenu(state, program) {}.single { it.label == PANELS }
        assertEquals(listOf("Outline", "World", "Numbers"), view.children!!.map { it.label }, "not the list, with no document open that it shows beside")
        val entry = view.children!!.first()
        assertEquals("Outline", entry.label)
        assertEquals(state.settings.keymap.label(command), entry.shortcut)
        assertTrue(hostSearchables(state, program) {}.any { it.title == "Outline" })
    }

    @Test
    fun aProgramsOwnViewMenuListsThePanelsFirstInAnyLanguage() {
        val program = EditorProgram("notes", "Notes", menu = { listOf(MenuItem("Tools".loc), MenuItem("View".loc, children = listOf(MenuItem("Reset layout")))) }) {}
        fun check(view: String) {
            val menu = hostMenu(state, program) {}
            assertEquals(1, menu.count { it.label == view }, "one $view menu")
            assertEquals(listOf("Outline", "World", "Numbers", null, "Reset layout"), menu[2].children!!.map { it.label })
            assertEquals(1, hostSearchables(state, program) {}.count { it.title == "Outline" })
        }
        check("View")
        try {
            Languages.current = Catalog.of("de", listOf("${messageId("View", null)} = Ansicht\n"))
            check("Ansicht")
        } finally {
            Languages.current = English
        }
    }

    @Test
    fun aPanelOfOneDocumentBringsThatDocumentForward() = runComposeUiTest {
        fun entry() = hostMenu(state, program) {}.single { it.label == PANELS }.children!!.singleOrNull { it.label == "List" }
        fun open(name: String) = state.open(scratch.resolve("$name.note").also { Files.writeString(it, "note: eggs") }.filePath)
        val command = extensions.panelCommands[3]
        open("Diary")
        assertEquals(null, entry(), "not listed with no document open that it shows beside")
        assertFalse(perform(state, command))
        for (name in listOf("Shopping", "Shopping more", "Diary")) open(name)
        state.show(state.documents.single { it.title.startsWith("Shopping.") })
        state.show(state.documents.single { it.title.startsWith("Diary") })
        setContent { EditorTheme { Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, program, null, {}) } } }
        entry()!!.action()
        waitForIdle()
        assertEquals("Shopping.note", state.front?.title, "the one turned to last of those it shows beside")
        onNodeWithText("List here").assertExists()
        assertEquals("LIST", state.docks.keyboardIn?.name)
        // From the view in the middle, by its command.
        state.showPanel(state.docks.panels[1])
        waitForIdle()
        onNodeWithText("List here").assertDoesNotExist()
        assertTrue(perform(state, command))
        waitForIdle()
        assertEquals("Shopping.note", state.front?.title)
        onNodeWithText("List here").assertExists()
    }

    @Test
    fun aPanelsTopRowIsThePanelsForTheKeyboardAndStandsOverItsContent() = runComposeUiTest {
        val shelf = object : Said("SHELF", "Shelf", PanelSide.BOTTOM) {
            override fun topRow(place: PanelPlace): @Composable RowScope.() -> Unit = { BasicTextField("", {}, Modifier.testTag("search")) }
        }
        val extensions = HostExtensions.of(listOf(object : EditorExtension {
            override val id = "test.shelf"
            override val name = "Shelf"
            override val apiVersion = EditorModuleApi.VERSION
            override fun install(host: EditorExtensionHost) = host.panel(shelf)
        }))
        val state = HostDocuments(
            "Notes", extensions, Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
            settings = HostSettings(null, Command.STANDARD + extensions.panelCommands, EditorProgram.SCOPES), platform = DesktopHost(Dispatchers.Unconfined),
        )
        setContent { EditorTheme { Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, program, null, {}) } } }
        assertTrue(perform(state, extensions.panelCommands.single()))
        waitForIdle()
        onNodeWithTag("search").assertIsFocused()
        assertEquals("SHELF", state.docks.keyboardIn?.name)
        assertTrue(onNodeWithTag("search").getUnclippedBoundsInRoot().bottom <= onNodeWithText("Shelf here").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun aPanelThatDoesNotShowAloneComesWithItsDocument() {
        val extensions = HostExtensions.of(listOf(NoteModule(), object : EditorExtension {
            override val id = "test.prices"
            override val name = "Prices"
            override val apiVersion = EditorModuleApi.VERSION
            override fun install(host: EditorExtensionHost) {
                host.panel(numbers)
                host.panel(prices)
            }
        }))
        val state = HostDocuments(
            "Notes", extensions, Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
            settings = HostSettings(null, Command.STANDARD + extensions.panelCommands, EditorProgram.SCOPES), platform = DesktopHost(Dispatchers.Unconfined),
        )
        fun open(name: String) = state.open(scratch.resolve("$name.note").also { Files.writeString(it, "note: eggs") }.filePath)
        fun shown() = state.docks.panels.filter(state.docks::visible).map { it.name }
        assertEquals(listOf("NUMBERS"), shown(), "nothing in front")
        open("Shopping")
        assertEquals(listOf("NUMBERS", "PRICES"), shown())
        open("Diary")
        assertEquals(listOf("NUMBERS"), shown())
        // Asked for by its command, it comes with its document.
        assertTrue(perform(state, extensions.panelCommands[1]))
        assertEquals("Shopping.note", state.front?.title)
        assertEquals(listOf("NUMBERS", "PRICES"), shown())
    }

    @Test
    fun theKeyGivesThePanelTheKeyboardThenHidesIt() = runComposeUiTest {
        state.open(scratch.resolve("Shopping.note").also { Files.writeString(it, "note: eggs") }.filePath)
        state.docks.showPane(Pane.LEFT, false)
        setContent { EditorTheme { Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, program, null, {}) } } }
        waitForIdle()
        onNodeWithTag("filter").assertDoesNotExist()
        val router = InputRouter(state, toolkit.ui.TextFocus()) {}
        assertTrue(router.first(alt7), "the key acts whatever has the keyboard")
        waitForIdle()
        assertTrue(state.docks.paneShown(Pane.LEFT))
        onNodeWithTag("filter").assertIsFocused()
        assertEquals(state.docks.panels.first(), state.docks.keyboardIn)
        // Again, with the keyboard in the panel: it hides, the keyboard back with the document.
        assertTrue(perform(state, command))
        waitForIdle()
        assertFalse(state.docks.paneShown(Pane.LEFT))
        onNodeWithTag("filter").assertDoesNotExist()
        // Shown and in front, but the keyboard elsewhere: the key gives it the keyboard, never hides it.
        state.docks.showPane(Pane.LEFT, true)
        waitForIdle()
        onNodeWithTag("filter").assertIsNotFocused()
        assertTrue(perform(state, command))
        waitForIdle()
        assertTrue(state.docks.paneShown(Pane.LEFT))
        onNodeWithTag("filter").assertIsFocused()
    }

    @Test
    fun aPanelWithNothingThatTakesTheKeyboardTakesItItselfSoItsKeyHidesItToo() = runComposeUiTest {
        val command = extensions.panelCommands[2]
        state.docks.showPane(Pane.RIGHT, false)
        setContent { EditorTheme { Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, program, null, {}) } } }
        assertTrue(perform(state, command))
        waitForIdle()
        assertTrue(state.docks.paneShown(Pane.RIGHT))
        assertEquals("NUMBERS", state.docks.keyboardIn?.name)
        assertTrue(perform(state, command))
        waitForIdle()
        assertFalse(state.docks.paneShown(Pane.RIGHT))
        assertEquals(null, state.docks.keyboardIn)
    }

    @Test
    fun aPanelInTheMiddleComesInFrontOfTheDocumentAndStays() = runComposeUiTest {
        state.open(scratch.resolve("Shopping.note").also { Files.writeString(it, "note: eggs") }.filePath)
        setContent { EditorTheme { Box(Modifier.size(1100.dp, 640.dp)) { HostScreen(state, program, null, {}) } } }
        val command = extensions.panelCommands[1]
        repeat(2) {
            assertTrue(perform(state, command))
            waitForIdle()
            assertEquals("WORLD", state.middle?.name)
            assertEquals(null, state.front)
            onNodeWithText("World here").assertExists()
        }
    }
}
