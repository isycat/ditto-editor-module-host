package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.PanelSide
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext
import toolkit.appshell.keys.KeyDeclaration
import toolkit.files.FilePath
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A panel hears its own keys while it shows, wherever the keyboard is ([EditorPanel.keyActions]). */
class PanelKeysTest {
    private val context = KeyContext("test.files", "Files")
    private val find = KeyChord(KeyCodes.F, control = true, shift = true)
    private val delete = KeyChord(KeyCodes.DELETE)
    private val heard = mutableListOf<String>()
    private var able = true

    private inner class Files(vararg keys: KeyChord) : EditorPanel<PanelPlace> {
        private val declared = keys.map { KeyDeclaration("test.files.$it", "Files $it", "", context, listOf(it)) }
        override val id = "files"
        override val title = "Files"
        override val icon = toolkit.ui.Icons.Directory
        override val side = PanelSide.LEFT
        override fun keyActions(place: PanelPlace) = declared.map { KeyAction(it, enabled = { able }) { heard += "panel" } }

        @Composable
        override fun Content(place: PanelPlace, modifier: Modifier) {}
    }

    private fun documents(panel: Files): HostDocuments {
        val host = MemoryHost()
        host.files.files[file] = "first".encodeToByteArray()
        val erase = KeyDeclaration("test.erase", "Erase", "", KeyContext("test.lines", "Lines"), listOf(delete))
        val lines = LineModule("test.lines", read = { context, at -> context.files.read(at).decodeToString() }, write = { _, _, _ -> }) { listOf(KeyAction(erase) { heard += "document" }) }
        val panels = object : EditorExtension {
            override val id = "test.panels"
            override val name = "Panels"
            override val apiVersion = EditorModuleApi.VERSION
            override fun install(host: EditorExtensionHost) = host.panel(panel)
        }
        return HostDocuments("Lines", HostExtensions.of(listOf(lines, panels)), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = host)
    }

    private val file = FilePath.of("/notes/today.line")

    @Test
    fun aPanelThatShowsHearsItsKeysWithNoDocumentBesideOneAndUnderPreferences() = runTest {
        val documents = documents(Files(find))
        val keys = InputRouter(documents, TextFocus()) {}
        assertTrue(keys.only(find), "with nothing open")
        documents.open(file)
        assertTrue(keys.only(find), "beside a document")
        documents.keysToFront = false
        assertTrue(keys.only(find), "with the editing keys elsewhere")
        documents.openPreferences()
        assertTrue(keys.only(find), "under Preferences")
        assertEquals(4, heard.size)
    }

    @Test
    fun aFieldTypedInKeepsTheKeysThatEditInItAndLeavesThePanelItsOthers() = runTest {
        val documents = documents(Files(find, delete))
        val keys = InputRouter(documents, TextFocus()) {}
        keys.text.entered(Any())
        assertTrue(keys.only(find))
        assertFalse(keys.only(delete), "Delete is the field's")
        assertEquals(listOf("panel"), heard)
    }

    @Test
    fun theDocumentInFrontHearsAKeyBeforeAPanelBesideIt() = runTest {
        val documents = documents(Files(delete))
        documents.open(file)
        val keys = InputRouter(documents, TextFocus()) {}
        assertTrue(keys.only(delete))
        documents.keysToFront = false
        assertTrue(keys.only(delete), "and the panel where the document has not the editing keys")
        assertEquals(listOf("document", "panel"), heard)
    }

    @Test
    fun aPanelsKeyIsItsOwnBeforeTheProgramsCommandUnlessItCannotAct() = runTest {
        val shortcuts = documents(Files()).settings.keymap.chords(Command.SHORTCUTS).first()
        val documents = documents(Files(shortcuts))
        val keys = InputRouter(documents, TextFocus()) {}
        assertTrue(keys.only(shortcuts))
        assertEquals(listOf("panel"), heard)
        assertFalse(documents.shortcutsOpen)
        able = false
        assertTrue(keys.only(shortcuts))
        assertTrue(documents.shortcutsOpen)
    }

    @Test
    fun aPanelPutAwayHearsNothing() = runTest {
        val documents = documents(Files(find))
        val keys = InputRouter(documents, TextFocus()) {}
        documents.docks.showPane(Pane.LEFT, false)
        assertFalse(keys.only(find))
        documents.docks.showPane(Pane.LEFT, true)
        assertTrue(keys.only(find))
    }
}
