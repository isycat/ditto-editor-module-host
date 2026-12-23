@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import com.isycat.editormodule.host.EditorProgram
import kotlinx.browser.document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.w3c.dom.HTMLElement
import toolkit.ui.showWebApp
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A program on the host shown under a page's loading note: the note goes once the program is drawn, not at the page's limit. */
class LoadingNoteTest {
    @Test
    fun theNoteGoesOnceTheProgramIsDrawn() = runTest {
        val app = (document.createElement("div") as HTMLElement).apply { id = "app"; setAttribute("style", "width: 640px; height: 480px") }
        val note = (document.createElement("div") as HTMLElement).apply { id = "note"; textContent = "Starting\u2026" }
        document.body!!.append(app, note)
        try {
            showWebApp("app") { BrowserEditor(EditorProgram("noted", "Noted") {}, emptyList()) }
            assertFalse(note.hasAttribute("hidden"), "over the page while it starts")
            // In real time: well within the 20 seconds after which the page shows whatever there is.
            withContext(Dispatchers.Default) {
                var waited = 0
                while (!note.hasAttribute("hidden") && waited < 12_000) {
                    delay(100)
                    waited += 100
                }
            }
            assertTrue(note.hasAttribute("hidden"), "still there after 12 seconds: ${note.textContent}")
        } finally {
            app.remove()
            note.remove()
        }
    }
}
