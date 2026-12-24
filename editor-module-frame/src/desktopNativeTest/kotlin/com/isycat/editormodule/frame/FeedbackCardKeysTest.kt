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
                    EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = searching, onSearched = { searching = false }, onPreviewKey = { !keys.binds(it) && reporter.key(it) })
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
    fun whatIsTypedInTheCardIsTheCards() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, scope, platform = testPlatform())
        state.settings.keymap.assign(Command.SHORTCUTS, KeyChord(KeyCodes.A + ('e' - 'a')))
        val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }
        val keys = InputRouter(state, TextFocus()) {}
        val reporter = BugReporter(
            scope,
            capture = { org.jetbrains.skia.Bitmap().apply { allocN32Pixels(40, 30) } },
            filer = { error("nothing is filed") },
            source = { BugSource("notes", "1", "Notes") },
        )
        val scene = ImageComposeScene(1100, 700, Density(1f)) {
            EditorTheme {
                Box(Modifier.fillMaxSize()) {
                    EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}, onPreviewKey = { !keys.binds(it) && reporter.key(it) })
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
            press(Key.F12)
            val draft = assertNotNull(reporter.draft, "F12 opens the card")
            for (letter in "ewe") press(if (letter == 'e') Key.E else Key.W, letter.code)
            assertEquals("ewe", draft.description)
            assertFalse(state.shortcutsOpen, "nothing opens behind the card")
            press(Key.Escape)
            assertNull(reporter.draft)
            press(Key.E, 'e'.code)
            assertTrue(state.shortcutsOpen, "the key is the program's again")
        } finally {
            scene.close()
        }
    }
}
