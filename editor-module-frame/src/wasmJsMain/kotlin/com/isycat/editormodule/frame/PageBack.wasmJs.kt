@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.browser.window
import org.w3c.dom.events.Event

@Composable
internal actual fun PageBack(enabled: Boolean, onBack: () -> Unit) {
    val back by rememberUpdatedState(onBack)
    if (enabled) DisposableEffect(Unit) {
        val heard = { back() }
        BackEntry.take(heard)
        onDispose { BackEntry.letGo(heard) }
    }
}

/**
 * The entry a page adds to the browser's history for its Back to come to, one at a time: Back leaves it and is told. Let go
 * before that, the page leaves it by itself, or the next Back would do nothing. The browser does so a moment later, and an
 * entry taken meanwhile is added only then.
 */
internal object BackEntry {
    private var heard: (() -> Unit)? = null
    private var added = false
    private var leaving = false
    private val popped: (Event) -> Unit = { popped() }

    fun take(back: () -> Unit) {
        heard = back
        if (!leaving) add()
    }

    fun letGo(back: () -> Unit) {
        if (heard !== back) return
        heard = null
        if (!added) return
        added = false
        leaving = true
        window.history.back()
    }

    private fun add() {
        if (added) return
        window.addEventListener("popstate", popped)
        window.history.pushState(null, "")
        added = true
    }

    private fun popped() {
        if (leaving) {
            leaving = false
            if (heard != null) return add()
        } else if (added) {
            added = false
            heard?.invoke()
        }
        if (!added) window.removeEventListener("popstate", popped)
    }
}
