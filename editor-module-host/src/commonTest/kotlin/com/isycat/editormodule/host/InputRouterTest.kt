package com.isycat.editormodule.host

import com.isycat.editormodule.Log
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

/** A window's keys go in one order on every target, and a field typed in in one window has no say over another's. */
class InputRouterTest {
    private val delete = KeyChord(KeyCodes.DELETE)
    private var deleted = 0
    private val erase = KeyDeclaration("test.erase", "Erase", "Erases the line", KeyContext("test.lines", "Lines"), listOf(delete))

    private suspend fun documents(): HostDocuments {
        val host = MemoryHost()
        val file = FilePath.of("/notes/today.line")
        host.files.files[file] = "first".encodeToByteArray()
        val module = LineModule("test.keys", read = { context, at -> context.files.read(at).decodeToString() }, write = { _, _, _ -> }) {
            listOf(KeyAction(erase) { deleted++ })
        }
        val documents = HostDocuments("Lines", HostExtensions.of(listOf(module)), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = host)
        documents.open(file)
        return documents
    }

    @Test
    fun aFieldTypedInInOneWindowLeavesAnotherWindowsTextKeysToIt() = runTest {
        val documents = documents()
        val a = InputRouter(documents, TextFocus()) {}
        val b = InputRouter(documents, TextFocus()) {}
        val field = Any()
        a.text.entered(field)
        assertFalse(a.only(delete), "window A's field has Delete")
        assertEquals(0, deleted)
        assertTrue(b.only(delete), "window B's document takes Delete")
        assertEquals(1, deleted)
        assertFalse(TextFocus.typing, "the keys are in B's window, where nothing is typed in")
        assertFalse(a.first(delete))
        assertTrue(TextFocus.typing, "and back in A's")
    }

    @Test
    fun beforeWhatHasTheKeyboardOnlyTheProgramsOwnCommandsAreTaken() = runTest {
        val documents = documents()
        val keys = InputRouter(documents, TextFocus()) {}
        assertFalse(keys.first(delete), "a focused panel sees Delete first")
        assertEquals(0, deleted)
        assertTrue(keys.last(delete), "the document takes what nothing took")
        assertEquals(1, deleted)
        val shortcuts = documents.settings.keymap.chords(com.isycat.editormodule.Command.SHORTCUTS).first()
        assertTrue(keys.first(shortcuts), "the program's own command acts whatever has the keyboard")
        assertTrue(documents.shortcutsOpen)
    }
}
