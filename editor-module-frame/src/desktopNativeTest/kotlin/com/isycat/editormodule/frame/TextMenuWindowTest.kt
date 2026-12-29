package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoTheme
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Scheme
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The menu a right press opens on a field in a native window, whose Compose has none of its own there (EDITOR-ALIGN-37). */
class TextMenuWindowTest {
    private var name by mutableStateOf("Alpha")
    private var width by mutableStateOf(125.0)
    private var chosen by mutableStateOf(emptySet<String>())

    private fun OwnWindow.at(text: String): Offset = assertNotNull(texts().find { it.text == text }, "\"$text\" among ${texts().map { it.text }}").bounds.center

    private suspend fun OwnWindow.waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s: $name, $width, ${texts().map { it.text }}")
    }

    private suspend fun OwnWindow.open(text: String) {
        stagedInput().click(at(text), PointerButton.Secondary)
        waitFor("menu on $text") { shows("Select all") }
    }

    private suspend fun OwnWindow.choose(entry: String) {
        stagedInput().click(at(entry))
        waitFor("end of the menu") { !shows("Select all") }
    }

    private fun OwnWindow.shows(text: String) = texts().any { it.text == text }

    private fun OwnWindow.key(key: Key) {
        stagedInput().key(key, true)
        stagedInput().key(key, false)
    }

    @Test
    fun aRightPressOpensTheMenuWhoseEntriesEditTheField() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        runWindow("Fields", DpSize(500.dp, 400.dp), null) { window ->
            DittoTheme(Scheme.Dark) {
                Column(Modifier.fillMaxSize().background(Ditto.colors.surface).padding(20.dp), Arrangement.spacedBy(12.dp)) {
                    Field(name, { name = it }, "Name")
                    NumberField(width, { width = it }, "Width")
                    Tree(listOf(TreeItem("a", "Shaft"), TreeItem("b", "Bore")), chosen, { chosen = it }, menu = { listOf(MenuItem("Hide") {}) })
                }
            }
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        window.waitFor("fields") { window.shows("Alpha") && window.shows("125") }
                        window.edits()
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

    private suspend fun OwnWindow.edits() {
        open("Alpha")
        assertTrue(listOf("Cut", "Copy", "Paste").all { shows(it) }, "all four")
        choose("Select all")
        open("Alpha")
        choose("Cut")
        key(Key.Enter)
        waitFor("the text cut and kept") { name == "" }
        // A number at rest is entered with all of it selected.
        open("125")
        choose("Paste")
        // No number: refused, and Escape puts the old one back.
        waitFor("the text pasted") { shows("Alpha") }
        key(Key.Escape)
        waitFor("the number back") { shows("125") }
        open("125")
        key(Key.Escape)
        waitFor("the menu closed by Escape") { !shows("Select all") }
        // A tree that had not the keyboard has it once its menu is shut.
        stagedInput().click(at("Shaft"), PointerButton.Secondary)
        waitFor("the tree's menu") { shows("Hide") }
        key(Key.Escape)
        waitFor("the tree's menu closed") { !shows("Hide") }
        key(Key.DirectionDown)
        waitFor("the row below") { chosen == setOf("b") }
    }
}
