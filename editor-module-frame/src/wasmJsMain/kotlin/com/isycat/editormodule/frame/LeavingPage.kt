package com.isycat.editormodule.frame

import kotlinx.browser.window
import org.w3c.dom.events.Event

/** While asked to ([ask]), the page asks before it closes or goes elsewhere: the browser's own question, as unsaved work needs. */
internal class LeavingPage {
    private val asks: (Event) -> Unit = { event -> event.preventDefault() }

    private var asking = false

    fun ask(asks: Boolean) {
        if (asks == asking) return
        asking = asks
        if (asks) window.addEventListener("beforeunload", this.asks) else window.removeEventListener("beforeunload", this.asks)
    }
}
