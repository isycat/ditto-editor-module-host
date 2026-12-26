package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyHold
import toolkit.files.FilePath
import toolkit.ui.LocalWindowPointer
import toolkit.ui.TextFocus
import toolkit.ui.WindowPointer
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals

/** Alt alone bound to a command, pressed on the system's own keyboard in a native window: what the command hears, and that typing goes on after it. */
class LoneModifierWindowTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private var typed by mutableStateOf("")
    private val said = ArrayList<String>()

    @Test
    fun aCommandHearsAltAloneAndTypingGoesOnAfterIt() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        val state = object : HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = testPlatform()) {
            override fun holdOf(command: Command) =
                if (command == Command.SHORTCUTS) KeyHold({ said += "pressed" }, { said += "cancelled" }) { said += "released" } else null
        }
        state.settings.keymap.assign(Command.SHORTCUTS, KeyChord.alone(KeyCodes.ALT))
        val program = EditorProgram("notes", "Notes") {
            Column(Modifier.fillMaxSize()) {
                BasicText("Write below", Modifier.height(30.dp))
                BasicTextField(typed, { typed = it }, Modifier.fillMaxWidth().height(60.dp))
            }
        }
        val keys = InputRouter(state, TextFocus()) {}
        lateinit var pointer: WindowPointer
        runWindow("Alt", DpSize(1000.dp, 500.dp), null) { window ->
            pointer = checkNotNull(LocalWindowPointer.current)
            EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {})
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        waitFor("the window") { window.texts().any { it.text == "Write below" } && pointer.contentOnScreen() != null }
                        // The keyboard comes with the window, once the system has it there.
                        delay(500)
                        awaitKeyboard()
                        val area = pointer.contentOnScreen()!!
                        val pixels = pictured { NativeDesktop.captureWindow() }.width.toFloat() / area.width
                        val words = window.texts().first { it.text == "Write below" }.bounds
                        fun place(at: Offset) = area.topLeft + IntOffset((at.x / pixels).roundToInt(), (at.y / pixels).roundToInt())

                        suspend fun hears(what: String, vararg expected: String, act: suspend () -> Unit) {
                            said.clear()
                            act()
                            withTimeoutOrNull(5_000) { while (said.size < expected.size) delay(5) }
                            // Nothing more comes, nor the end twice.
                            delay(200)
                            assertEquals(expected.toList(), said.toList(), what)
                        }
                        suspend fun click(at: IntOffset) {
                            TestMouse.put(at)
                            delay(100)
                            TestMouse.left(true)
                            delay(50)
                            TestMouse.left(false)
                            delay(100)
                        }
                        suspend fun tap(key: (Boolean) -> Unit) {
                            key(true)
                            delay(50)
                            key(false)
                            delay(50)
                        }

                        // In the field, just under the words.
                        click(place(Offset(words.left + 20f, words.bottom + 20f)))
                        tap(TestKeys::q)
                        waitFor("the first letter") { typed == "q" }
                        hears("Alt alone", "pressed", "released") { tap(TestKeys::alt) }
                        // Windows' own menu, opened by a lone Alt, would take this letter.
                        tap(TestKeys::q)
                        waitFor("the letter after Alt") { typed == "qq" }
                        hears("Alt+Q", "pressed", "cancelled") {
                            TestKeys.alt(true)
                            delay(50)
                            tap(TestKeys::q)
                            TestKeys.alt(false)
                        }
                        hears("Alt+Shift", "pressed", "cancelled") {
                            TestKeys.alt(true)
                            delay(50)
                            tap(TestKeys::shift)
                            TestKeys.alt(false)
                        }
                        hears("Shift, then Alt") {
                            TestKeys.shift(true)
                            delay(50)
                            tap(TestKeys::alt)
                            TestKeys.shift(false)
                        }
                        if (TestKeys.mouseWithAlt) hears("Alt and the wheel", "pressed", "cancelled") {
                            TestKeys.alt(true)
                            delay(50)
                            TestKeys.wheel()
                            delay(100)
                            TestKeys.alt(false)
                        }
                        if (TestKeys.mouseWithAlt) hears("Alt and a click", "pressed", "cancelled") {
                            TestKeys.alt(true)
                            delay(50)
                            click(TestMouse.pointer())
                            TestKeys.alt(false)
                        }
                        hears("AltGr") { if (TestKeys.altGraph(true)) { delay(50); tap(TestKeys::q); TestKeys.altGraph(false) } }
                        hears("Alt alone again", "pressed", "released") { tap(TestKeys::alt) }
                        said.clear()
                        TestKeys.alt(true)
                        waitFor("the press before the grab") { said == listOf("pressed") }
                        if (TestKeys.grab(true)) hears("the window manager's taking the keyboard", "cancelled") {}
                        TestKeys.alt(false)
                        TestKeys.grab(false)
                        delay(200)
                        hears("Alt alone after it", "pressed", "released") { tap(TestKeys::alt) }
                        said.clear()
                        TestKeys.alt(true)
                        waitFor("the press") { said == listOf("pressed") }
                        if (TestKeys.away()) hears("the keyboard's going to another window", "cancelled") {}
                        TestKeys.alt(false)
                        done = true
                    } catch (thrown: Throwable) {
                        failure = thrown
                    } finally {
                        TestKeys.alt(false)
                        endWindow(window.quit)
                    }
                }
            }
        }
        failure?.let { throw it }
        assertEquals(true, done, "the test ran")
    }

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s: typed '$typed', heard $said")
    }
}
