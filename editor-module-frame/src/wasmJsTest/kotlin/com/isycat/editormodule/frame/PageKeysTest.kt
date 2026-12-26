@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.host.systemHost
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.w3c.dom.HTMLElement
import org.w3c.dom.events.Event
import org.w3c.dom.events.KeyboardEvent
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyHold
import toolkit.files.FilePath
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A modifier key alone as the browser tells of it, whatever Compose hears: its letting go too while text is typed. */
class PageKeysTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val said = ArrayList<String>()

    /** Whether the page kept the key from the browser. */
    private fun send(type: String, key: String, code: String, keyCode: Int, alt: Boolean, to: HTMLElement): Boolean {
        return !to.dispatchEvent(keyEvent(type, key, code, keyCode, alt))
    }

    private fun alt(down: Boolean, to: HTMLElement = document.body!!) = send(if (down) "keydown" else "keyup", "Alt", "AltLeft", 18, down, to)

    @Test
    fun theBrowsersOwnKeysAreHeardAndAFieldBesideTheEditorKeepsIts() {
        val state = object : HostDocuments("Notes", HostExtensions.of(emptyList()), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = systemHost) {
            override fun holdOf(command: Command) = KeyHold({ said += "pressed" }, { said += "cancelled" }) { said += "released" }
        }
        state.settings.keymap.assign(Command.SHORTCUTS, KeyChord.alone(KeyCodes.ALT))
        val stop = PageKeys(InputRouter(state, TextFocus()) {}).listen()
        val field = document.createElement("input") as HTMLElement
        document.body!!.appendChild(field)
        try {
            assertTrue(alt(true))
            assertTrue(alt(false))
            assertEquals(listOf("pressed", "released"), said)
            said.clear()
            alt(true)
            assertFalse(send("keydown", "x", "KeyX", 88, alt = true, document.body!!), "the other key is still the page's")
            alt(false)
            assertEquals(listOf("pressed", "cancelled"), said)
            said.clear()
            alt(true)
            window.dispatchEvent(Event("blur"))
            assertFalse(alt(false))
            assertEquals(listOf("pressed", "cancelled"), said)
            said.clear()
            assertFalse(alt(true, field))
            assertFalse(alt(false, field))
            assertEquals(emptyList(), said)
        } finally {
            stop()
            field.remove()
        }
        assertFalse(alt(true), "no longer listening")
        assertEquals(emptyList(), said)
    }
}

private fun keyEvent(type: String, key: String, code: String, keyCode: Int, alt: Boolean): KeyboardEvent =
    js("new KeyboardEvent(type, { key: key, code: code, keyCode: keyCode, altKey: alt, bubbles: true, cancelable: true })")
