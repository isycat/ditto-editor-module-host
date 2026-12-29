@file:OptIn(ExperimentalWasmJsInterop::class, ExperimentalComposeUiApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.systemHost
import kotlinx.browser.document
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.w3c.dom.HTMLElement
import toolkit.files.FilePath
import toolkit.ui.EditorPopup
import toolkit.ui.EditorTheme
import toolkit.ui.model.DocumentHistory
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** An editor that is an element of the page, in a program's tab: over the canvas in its place, and under what the program opens. */
class EmbeddedElementTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val state = HostDocuments("Notes", HostExtensions.of(emptyList()), Log(), dialogs, CoroutineScope(Dispatchers.Main), platform = systemHost)
    private val page = (document.createElement("div") as HTMLElement).also {
        // Not at the page's corner: the element's place is the canvas's.
        it.style.cssText = "position:fixed;left:30px;top:20px;width:900px;height:600px"
        document.body!!.appendChild(it)
    }

    private class Embedded(name: String) : EditorDocument {
        val surface = ElementSurface((document.createElement("div") as HTMLElement).also { it.tabIndex = 0 })
        val element get() = surface.element
        var popupAt by mutableStateOf<IntOffset?>(null)
        override val file = FilePath.of("/$name")
        override val title = name
        override val dirty = false
        override val undo: DocumentHistory? = null
        override fun takeKeyboard() = surface.focus()
        override fun close() = surface.close()

        @Composable
        override fun Content(modifier: Modifier) {
            EmbeddedElement(surface, modifier)
            popupAt?.let { at -> EditorPopup(at = at) { Box(Modifier.size(80.dp)) } }
        }

        val shows get() = element.isConnected && element.style.visibility == "visible"
    }

    private suspend fun until(what: String, holds: () -> Boolean) = withContext(Dispatchers.Default) {
        repeat(400) {
            if (holds()) return@withContext
            delay(25)
        }
        throw AssertionError("$what: never")
    }

    private suspend fun shown(name: String = "a.embedded"): Embedded {
        ComposeViewport(page) { EditorTheme { BrowserScreen(state, EditorProgram("notes", "Notes") {}) } }
        val document = Embedded(name)
        state.show(document)
        until("it shows") { document.shows }
        return document
    }

    @AfterTest
    fun away() = page.remove()

    @Test
    fun itStandsInItsTabAndGoesWithIt() = runTest {
        val first = shown()
        val at = first.element.getBoundingClientRect()
        assertTrue(at.top > 20 + 20, "under the title bar: ${at.top}")
        assertTrue(abs(at.bottom - 620) < 40 && abs(at.right - 930) < 40 && at.left >= 30, "over the canvas's rest: ${at.left} ${at.right} ${at.bottom}")
        assertEquals(first.element, topmost(at.left + at.width / 2, at.top + at.height / 2), "nothing of the page's is over it")
        val second = Embedded("b.embedded")
        state.show(second)
        until("the tab in front shows alone") { second.shows && !first.shows }
        state.close(second)
        until("the one before shows again, the closed one gone") { first.shows && !second.element.isConnected }
    }

    @Test
    fun itGivesWayToWhatOpensOverIt() = runTest {
        val document = shown()
        state.preferencesOpen = true
        until("Preferences is over it") { !document.shows }
        state.preferencesOpen = false
        until("it comes back") { document.shows }
        document.popupAt = IntOffset(300, 300)
        until("a menu is over it") { !document.shows }
        document.popupAt = null
        until("it comes back") { document.shows }
    }

    @Test
    fun aKeyItLeavesIsTheProgramsAndItsOwnIsNot() = runTest {
        val document = shown()
        document.takeKeyboard()
        assertEquals(document.element, kotlinx.browser.document.activeElement)
        // The module's own hearing is inside the element, before the program's.
        val inside = kotlinx.browser.document.createElement("span") as HTMLElement
        document.element.appendChild(inside)
        inside.addEventListener("keydown", { event -> event.preventDefault() })
        press(inside, "w", "KeyW", 87, control = true)
        assertEquals(1, state.documents.size, "a key the module takes is its own")
        assertTrue(press(document.element, "x", "KeyX", 88), "a key nobody has a use for is left to the browser")
        assertFalse(press(document.element, "w", "KeyW", 87, control = true), "the program closed the tab")
        until("its tab closed") { state.documents.isEmpty() }
        until("the element went") { !document.element.isConnected }
    }
}

private fun topmost(x: Double, y: Double): HTMLElement? = js("document.elementFromPoint(x, y)")

/** Whether the key was left to the browser. */
private fun press(to: HTMLElement, key: String, code: String, keyCode: Int, control: Boolean = false): Boolean =
    js("to.dispatchEvent(new KeyboardEvent('keydown', { key: key, code: code, keyCode: keyCode, ctrlKey: control, bubbles: true, cancelable: true }))")
