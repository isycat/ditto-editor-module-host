package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.FileDocumentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A key nothing in the interface took reaches the document in front first, as an editor with keys of its own hears it. */
class KeyLeftTest {
    private class Heard : EditorExtension {
        override val id = "test.heard"
        override val name = "Heard"
        override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

        override fun install(host: EditorExtensionHost) = host.files(object : FileDocumentType {
            override val id = "test.heard.file"
            override val name = "heard"
            override val icon = toolkit.ui.Icons.File
            override val extensions = listOf("heard")

            override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument = HeardDocument(file)
        })
    }

    private class HeardDocument(override val file: FilePath) : EditorDocument {
        val keys = mutableListOf<Int>()
        override val title get() = file.name
        override val dirty = false
        override val undo: toolkit.ui.model.DocumentHistory? = null


        // Takes Escape alone, as a menu of its own closes by it.
        override fun keyLeft(event: KeyEvent): Boolean {
            val key = event.key.nativeKeyCode
            keys += key
            return key == java.awt.event.KeyEvent.VK_ESCAPE
        }

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    // As the host's window wraps a key it hands its hook.
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun pressed(code: Int) = KeyEvent(
        androidx.compose.ui.input.key.Key(code),
        androidx.compose.ui.input.key.KeyEventType.KeyDown,
        nativeEvent = java.awt.event.KeyEvent(object : java.awt.Component() {}, java.awt.event.KeyEvent.KEY_PRESSED, 0L, 0, code, java.awt.event.KeyEvent.CHAR_UNDEFINED),
    )

    @Test
    fun theWindowsHookHandsAKeyNothingTookToTheDocumentInFrontFirst() {
        val documents = HostDocuments("Heard", HostExtensions.of(listOf(Heard())), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        val hook = hostKeys(InputRouter(documents, toolkit.ui.TextFocus()) {})
        assertFalse(hook(pressed(java.awt.event.KeyEvent.VK_ESCAPE)), "with no document, nothing takes it")
        documents.open(FilePath.of("/a.heard"))
        val document = documents.front as HeardDocument
        assertTrue(hook(pressed(java.awt.event.KeyEvent.VK_ESCAPE)))
        assertFalse(hook(pressed(java.awt.event.KeyEvent.VK_B)), "one it does not take goes on to the program's commands")
        assertEquals(listOf(java.awt.event.KeyEvent.VK_ESCAPE, java.awt.event.KeyEvent.VK_B), document.keys)
    }
}
