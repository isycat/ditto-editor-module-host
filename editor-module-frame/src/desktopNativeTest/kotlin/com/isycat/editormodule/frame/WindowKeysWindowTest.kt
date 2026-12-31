package com.isycat.editormodule.frame

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.ui.TextFocus
import kotlin.native.Platform
import kotlin.native.OsFamily
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What [WindowKeysTest] checks, in a native window, driven by pointer and keys: the window's keys, a mixed number clicked into, and a value typed as its tab closes. */
class WindowKeysWindowTest {
    private val state = HostDocuments("Drawings", HostExtensions.of(emptyList()), Log(), noDialogs, CoroutineScope(Dispatchers.Unconfined), platform = testPlatform())
    private val a = Drawing("a").also(state::show)
    private val b = Drawing("b").also(state::show)
    private val c = Drawing("c").also(state::show)

    private suspend fun OwnWindow.waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s: at \"${c.at}\", ${c.width}, ${c.height}, in front ${state.front?.title}, ${texts().map { it.text }}")
    }

    private fun OwnWindow.at(text: String): Offset = texts().first { it.text == text }.bounds.center

    private fun OwnWindow.key(key: Key) {
        stagedInput().key(key, true)
        stagedInput().key(key, false)
    }

    /** A Mac's Command, but with Tab, which goes by Control there too. */
    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    private fun OwnWindow.ctrl(keys: List<Key>) {
        val held = if (Platform.osFamily == OsFamily.MACOSX && Key.Tab !in keys) Key.MetaLeft else Key.CtrlLeft
        stagedInput().key(held, true)
        keys.forEach { key(it) }
        stagedInput().key(held, false)
    }

    @Test
    fun theWindowsKeysAndWhatIsTyped() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        val program = EditorProgram("drawings", "Drawings") { toolkit.ui.Label("Start") }
        val keys = InputRouter(state, TextFocus()) {}
        runWindow("Drawings", DpSize(1100.dp, 700.dp), null) { window ->
            EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {})
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        window.waitFor("panels") { window.texts().any { it.text == "Mixed" } && window.texts().any { it.text == "Width" } }
                        window.works()
                        done = true
                    } catch (thrown: Throwable) {
                        failure = thrown
                    } finally {
                        endWindow(window.quit)
                    }
                }
            }
        }
        failure?.let { throw it }
        assertTrue(done, "the test ran to its end")
    }

    private suspend fun OwnWindow.works() {
        // A click in the middle of the view, then the keys.
        stagedInput().click(Offset(550f, 500f))
        c.view.requestFocus()
        waitFor("the view") { c.at == "view" }
        key(Key.Tab)
        waitFor("the panels' going") { c.places.hidden && texts().none { it.text == "Mixed" } }
        key(Key.Tab)
        waitFor("the panels back") { !c.places.hidden && texts().any { it.text == "Mixed" } }
        key(Key.F6)
        // Its heading comes first, then its field.
        key(Key.Tab)
        waitFor("the right panel") { c.at == "right" }
        delay(SETTLES)
        key(Key.F6)
        waitFor("the title bar") { c.at == "" }
        key(Key.F6)
        // Its heading comes first, then its field.
        key(Key.Tab)
        waitFor("the left panel") { c.at == "left" }
        delay(SETTLES)
        key(Key.F6)
        waitFor("the view again") { c.at == "view" }

        stagedInput().click(at("Mixed"))
        waitFor("the keyboard in the mixed number") { c.at == "right" }
        // The field stands in the resting number's place a frame later.
        delay(SETTLES)
        stagedInput().type("12")
        waitFor("what was typed") { texts().any { it.text == "12" } }
        key(Key.Enter)
        waitFor("its number") { c.height == 12.0 }

        ctrl(listOf(Key.Tab, Key.Tab))
        waitFor("the tab used two before") { state.front === a }
        ctrl(listOf(Key.Tab))
        waitFor("the one before it") { state.front === c }

        c.dirty = false
        // Asked again until its fields are there: a tab is in front before they are.
        waitFor("the width") { (c.at == "left").also { if (!it) c.left.requestFocus() } }
        delay(SETTLES)
        assertEquals("left", c.at, "the keyboard stays where it was put")
        stagedInput().type("7")
        waitFor("the typed width") { texts().any { it.text == "7" } }
        assertEquals(1.0, c.width, "typed, not kept")
        ctrl(listOf(Key.W))
        waitFor("the question before it closes") { state.asking != null }
        assertEquals(7.0, c.width)
        assertFalse(c.closed)
        assertEquals(listOf<EditorDocument>(c), state.asking?.documents)
        state.cancelAsked()
    }

    private companion object {
        /** A number field entered by the keyboard stands in the resting number's place a frame later, and has the keyboard only then: longer on a busy machine. */
        const val SETTLES = 400L
    }
}
