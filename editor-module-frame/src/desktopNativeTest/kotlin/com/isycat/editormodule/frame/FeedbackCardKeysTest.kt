package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Density
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.bugs.BugSource
import toolkit.files.FilePath
import toolkit.ui.BugReportLayer
import toolkit.ui.BugReporter
import toolkit.ui.EditorTheme
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a person writes in F12's card over a native program's window is the card's, also where the program has the key for its own. */
@OptIn(InternalComposeUiApi::class)
class FeedbackCardKeysTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    /** Quick search and a menu have the keyboard to themselves: F12 opens the card over them, and they are there after it. */
    @Test
    fun f12OpensTheCardOverQuickSearchAndAMenu() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, scope, platform = testPlatform())
        val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }
        val keys = InputRouter(state, TextFocus()) {}
        val reporter = BugReporter(
            scope,
            capture = { org.jetbrains.skia.Bitmap().apply { allocN32Pixels(40, 30) } },
            filer = { error("nothing is filed") },
            source = { BugSource("notes", "1", "Notes") },
        )
        var searching by mutableStateOf(false)
        val scene = ImageComposeScene(1100, 700, Density(1f)) {
            EditorTheme {
                Box(Modifier.fillMaxSize()) {
                    EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = searching, onSearched = { searching = false }, onPreviewKey = { reporter.holds(it) || !keys.binds(it) && reporter.key(it) })
                    BugReportLayer(reporter)
                }
            }
        }
        var time = 0L
        fun frames() = repeat(6) { scene.render(time).close(); time += 16_000_000 }
        fun press(key: Key, char: Int = 0) {
            scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, codePoint = char))
            scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp, codePoint = char))
            frames()
        }
        fun overIt(what: String, open: () -> Boolean) {
            frames()
            press(Key.F12)
            val draft = assertNotNull(reporter.draft, "F12 opens the card over $what")
            press(Key.W, 'w'.code)
            assertEquals("w", draft.description, "what is typed over $what is the card's")
            press(Key.Escape)
            assertNull(reporter.draft)
            assertTrue(open(), "$what is still open")
            press(Key.Escape)
            assertFalse(open(), "$what has the keyboard again")
        }
        try {
            searching = true
            overIt("quick search") { searching }
            state.menuOpen = true
            overIt("the menu") { state.menuOpen }
        } finally {
            scene.close()
        }
    }

    @Test
    fun whatIsTypedInTheCardIsTheCards() = typing { state, reporter, press, _ ->
        press(Key.F12, 0)
        val draft = assertNotNull(reporter.draft, "F12 opens the card")
        for (letter in "ewe") press(if (letter == 'e') Key.E else Key.W, letter.code)
        assertEquals("ewe", draft.description)
        assertFalse(state.shortcutsOpen, "nothing opens behind the card")
        press(Key.Escape, 0)
        assertNull(reporter.draft)
        press(Key.E, 'e'.code)
        assertTrue(state.shortcutsOpen, "the key is the program's again")
    }

    /** The window's picture takes a while: what is typed meanwhile is written in the card as it shows, before what follows. */
    @Test
    fun whatIsTypedBeforeTheCardShowsIsWrittenInIt() {
        val taken = CompletableDeferred<Unit>()
        typing(taken) { state, reporter, press, frames ->
            press(Key.F12, 0)
            assertNull(reporter.draft, "the picture is not taken yet")
            for (letter in "ewe") press(if (letter == 'e') Key.E else Key.W, letter.code)
            taken.complete(Unit)
            frames()
            assertEquals("ewe", assertNotNull(reporter.draft).description)
            press(Key.W, 'w'.code)
            assertEquals("ewew", reporter.draft?.description, "what follows goes after it")
            assertFalse(state.shortcutsOpen, "nothing opens behind the card")
        }
    }

    /** Escape typed before the card shows puts it away as it does; one whose picture fails shows without it. */
    @Test
    fun theKeysAreTheProgramsAgainWhereNoCardStays() {
        val taken = CompletableDeferred<Unit>()
        typing(taken) { state, reporter, press, frames ->
            press(Key.F12, 0)
            press(Key.W, 'w'.code)
            press(Key.Escape, 0)
            taken.complete(Unit)
            frames()
            assertNull(reporter.draft)
            press(Key.E, 'e'.code)
            assertTrue(state.shortcutsOpen)
        }
        val failing = CompletableDeferred<Unit>()
        typing(failing) { state, reporter, press, frames ->
            press(Key.F12, 0)
            press(Key.E, 'e'.code)
            assertFalse(state.shortcutsOpen)
            failing.completeExceptionally(IllegalStateException("no picture"))
            frames()
            assertEquals("e", assertNotNull(reporter.draft, "the card opens without its picture").description)
            press(Key.Escape, 0)
            assertNull(reporter.draft)
            press(Key.E, 'e'.code)
            assertTrue(state.shortcutsOpen)
        }
    }

    /** A window whose program has E for its shortcuts, its picture [taken] when a test says so, with what the test does in it. */
    private fun typing(
        taken: CompletableDeferred<Unit> = CompletableDeferred(Unit),
        test: (state: HostDocuments, reporter: BugReporter, press: (Key, Int) -> Unit, frames: () -> Unit) -> Unit,
    ) {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, scope, platform = testPlatform())
        state.settings.keymap.assign(Command.SHORTCUTS, KeyChord(KeyCodes.A + ('e' - 'a')))
        val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }
        val keys = InputRouter(state, TextFocus()) {}
        val reporter = BugReporter(
            scope,
            capture = { taken.await(); org.jetbrains.skia.Bitmap().apply { allocN32Pixels(40, 30) } },
            filer = { error("nothing is filed") },
            source = { BugSource("notes", "1", "Notes") },
        )
        val scene = ImageComposeScene(1100, 700, Density(1f)) {
            EditorTheme {
                Box(Modifier.fillMaxSize()) {
                    EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}, onPreviewKey = { reporter.holds(it) || !keys.binds(it) && reporter.key(it) })
                    BugReportLayer(reporter)
                }
            }
        }
        var time = 0L
        fun frames() = repeat(4) { scene.render(time).close(); time += 16_000_000 }
        fun press(key: Key, char: Int = 0) {
            scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, codePoint = char))
            scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp, codePoint = char))
            frames()
        }
        try {
            frames()
            test(state, reporter, { key, char -> press(key, char) }, ::frames)
        } finally {
            scene.close()
        }
    }
}
