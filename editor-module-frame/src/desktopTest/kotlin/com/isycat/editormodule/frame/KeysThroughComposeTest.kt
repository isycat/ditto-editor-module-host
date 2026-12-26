package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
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
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A window whose keys come through Compose alone (a native program's, a page's) hears each, whatever has the keyboard. */
@OptIn(InternalComposeUiApi::class)
class KeysThroughComposeTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    @Test
    fun aKeyPressedWhileNothingHasTheKeyboardReachesTheProgram() {
        val state = HostDocuments(
            "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = testPlatform(),
        )
        state.settings.keymap.assign(Command.SHORTCUTS, KeyChord(KeyCodes.F1 + 8))
        val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }
        val keys = InputRouter(state, TextFocus()) {}
        val scene = ImageComposeScene(1100, 700, Density(1f)) {
            EditorTheme {
                Box(Modifier.fillMaxSize()) {
                    EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {})
                }
            }
        }
        try {
            scene.render(0L)
            scene.sendKeyEvent(KeyEvent(Key.F9, KeyEventType.KeyDown))
            assertTrue(state.shortcutsOpen, "the shortcuts' key opens them with nothing focused")
        } finally {
            scene.close()
        }
    }

    @Test
    fun altAloneIsEndedByTheMouseAndRunsItsCommandAsItIsLetGo() {
        val state = HostDocuments(
            "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = testPlatform(),
        )
        state.settings.keymap.assign(Command.SHORTCUTS, KeyChord.alone(KeyCodes.ALT))
        val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }
        val keys = InputRouter(state, TextFocus()) {}
        val scene = ImageComposeScene(1100, 700, Density(1f)) {
            EditorTheme {
                Box(Modifier.fillMaxSize()) {
                    EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {})
                }
            }
        }
        fun alt(down: Boolean) = scene.sendKeyEvent(KeyEvent(Key.AltLeft, if (down) KeyEventType.KeyDown else KeyEventType.KeyUp, isAltPressed = down))
        fun mouse(type: PointerEventType, scroll: Offset = Offset.Zero) = scene.sendPointerEvent(type, Offset(550f, 400f), scroll)
        try {
            scene.render(0L)
            mouse(PointerEventType.Move)
            assertTrue(alt(true), "taken from the system")
            mouse(PointerEventType.Scroll, Offset(0f, 1f))
            assertTrue(alt(false))
            assertFalse(state.shortcutsOpen, "Alt with the wheel is not Alt alone")
            alt(true)
            mouse(PointerEventType.Press)
            mouse(PointerEventType.Release)
            alt(false)
            assertFalse(state.shortcutsOpen, "nor with a click")
            alt(true)
            assertFalse(state.shortcutsOpen)
            alt(false)
            assertTrue(state.shortcutsOpen)
            scene.render(1L)
            // They lie over the window now, and the key does nothing behind them.
            alt(true)
            alt(false)
            assertTrue(state.shortcutsOpen)
        } finally {
            scene.close()
        }
    }
}
