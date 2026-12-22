package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.TextFocus
import kotlin.test.Test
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
}
