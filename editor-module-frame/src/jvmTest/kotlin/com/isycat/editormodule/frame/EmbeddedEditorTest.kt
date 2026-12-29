package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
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
import toolkit.ui.EditorPopup
import toolkit.ui.EditorTheme
import toolkit.ui.model.DocumentHistory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * An editor embedded in a program of one window ([LayerWindows], a native program's): it shows in its tab, and gives way
 * to what opens over it, as the system draws it over every layer.
 */
@OptIn(ExperimentalTestApi::class)
class EmbeddedEditorTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }

    /** A document drawn by another runtime: where it was last put, and how often it was given the keyboard. */
    private class Embedded : EditorDocument {
        var place: EditorBounds? = null
        var focused = 0
        var popupAt by mutableStateOf<IntOffset?>(null)
        lateinit var keys: EmbeddedKeyHandler
        private val surface = EditorSurface { place = it }
        override val file = FilePath.of("/a.embedded")
        override val title = "a.embedded"
        override val dirty = false
        override val undo: DocumentHistory? = null
        override fun takeKeyboard() {
            focused++
        }

        @Composable
        override fun Content(modifier: Modifier) {
            keys = LocalEmbeddedKeyHandler.current
            EmbeddedEditor(surface, modifier)
            popupAt?.let { at -> EditorPopup(at = at) { Box(Modifier.size(80.dp)) } }
        }
    }

    private fun embedded(test: ComposeUiTest.(Embedded) -> Unit) = runComposeUiTest {
        val document = Embedded()
        val keys = InputRouter(state, toolkit.ui.TextFocus()) {}
        setContent {
            CompositionLocalProvider(LocalEditorParent provides { 42L }) {
                EditorTheme {
                    Box(Modifier.size(1100.dp, 700.dp)) {
                        EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {})
                    }
                }
            }
        }
        state.show(document)
        waitForIdle()
        test(document)
    }

    @Test
    fun showsInItsTabWhileNothingIsOverIt() = embedded { document ->
        assertNotNull(document.place, "nothing is asked and nothing is open, so the editor shows")
    }

    @Test
    fun givesWayToADialogAndComesBack() = embedded { document ->
        val at = document.place
        state.preferencesOpen = true
        waitForIdle()
        assertNull(document.place, "Preferences is over it")
        state.preferencesOpen = false
        waitForIdle()
        assertEquals(at, document.place)
    }

    @Test
    fun givesWayToAPopupOverItAlone() = embedded { document ->
        val at = assertNotNull(document.place)
        document.popupAt = IntOffset(at.x + at.width / 2, at.y + at.height / 2)
        waitForIdle()
        assertNull(document.place, "a menu over the editor shows, not the editor over the menu")
        document.popupAt = null
        waitForIdle()
        assertEquals(at, document.place)
        document.popupAt = IntOffset(0, 0)
        waitForIdle()
        if (at.x >= 80 || at.y >= 80) assertEquals(at, document.place, "a popup beside the editor leaves it")
    }

    @Test
    fun aKeyItLeavesIsTheProgramsAndOneTheProgramHasNoUseForIsNot() = embedded { document ->
        assertEquals(false, document.keys.pressed(KeyChord(KeyCodes.F12, control = true, alt = true), preview = false))
        val close = assertNotNull(state.settings.keymap.chords(Command.CLOSE_TAB).firstOrNull())
        assertEquals(true, document.keys.pressed(close, preview = false))
        waitForIdle()
        assertEquals(emptyList(), state.documents.toList(), "its tab closed by the key pressed in it")
    }

    @Test
    fun getsTheKeyboardBackAfterWhatItsKeyOpened() = embedded { document ->
        val before = document.focused
        val preferences = assertNotNull(state.settings.keymap.chords(Command.PREFERENCES).firstOrNull())
        assertEquals(true, document.keys.pressed(preferences, preview = true))
        waitForIdle()
        assertEquals(true, state.preferencesOpen)
        assertEquals(before, document.focused)
        state.preferencesOpen = false
        waitForIdle()
        assertEquals(before + 1, document.focused)
    }
}
