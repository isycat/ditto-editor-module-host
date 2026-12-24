package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.ui.LocalWindowPointer
import toolkit.ui.PointerHold
import toolkit.ui.WindowPointer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A native window driven by its program's own check ([StagedInput]), and the texts it shows, the system's pointer staying where it is. */
class StagedInputTest {
    private var typed by mutableStateOf("")
    private var menu by mutableStateOf(false)
    private var dialog by mutableStateOf(false)
    private var answer by mutableStateOf("")
    private var saved = 0
    private var pointer: WindowPointer? = null
    private var hold: PointerHold? = null
    private var turned = Offset.Zero

    private fun run(test: suspend (OwnWindow) -> Unit) {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        runWindow("Staged", DpSize(400.dp, 400.dp), null) { window ->
            pointer = LocalWindowPointer.current
            Column(
                Modifier.fillMaxSize().background(Color.White).onPreviewKeyEvent {
                    (it.type == KeyEventType.KeyDown && it.key == Key.S && it.isCtrlPressed).also { saves -> if (saves) saved++ }
                },
            ) {
                BasicTextField(typed, { typed = it }, Modifier.fillMaxWidth().height(40.dp))
                Box(
                    Modifier.fillMaxWidth().height(60.dp).pointerInput(Unit) {
                        awaitEachGesture {
                            val event = awaitPointerEvent()
                            if (event.type != PointerEventType.Press) return@awaitEachGesture
                            if (event.buttons.isSecondaryPressed) menu = true else hold = pointer?.hold(null, {}) { x, y -> turned += Offset(x, y) }
                        }
                    },
                ) {
                    BasicText("Hold here")
                    if (menu) Popup { BasicText("Rename", Modifier.background(Color.Yellow)) }
                }
                LazyColumn(Modifier.fillMaxWidth().height(100.dp)) { items(200) { BasicText("Row $it", Modifier.height(20.dp)) } }
            }
            if (dialog) LocalFrameWindows.current.Dialog("Name?", DpSize(300.dp, 200.dp), Color.White, resizable = false, onClose = { dialog = false }, onPreviewKey = { false }) {
                BasicTextField(answer, { answer = it }, it.background(Color.White))
            }
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        waitFor("the first texts") { window.shows("Hold here") }
                        test(window)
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

    private fun OwnWindow.shows(text: String) = texts().any { it.text == text }

    private fun OwnWindow.at(text: String): Offset = assertNotNull(texts().find { it.text == text }, "\"$text\" among ${texts().map { it.text }}").bounds.center

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s: typed \"$typed\", answered \"$answer\", saved $saved, turned $turned")
    }

    @Test
    fun itTypesPressesAndTurnsTheWheelAndThePointerStays() = run { window ->
        val before = TestMouse.pointer()
        val hand = window.stagedInput()
        hand.click(Offset(20f, 10f))
        hand.type("Größe 😀")
        waitFor("text in the field") { typed == "Größe 😀" }
        waitFor("the field's text among the window's") { window.shows("Größe 😀") }
        hand.key(Key.Backspace, true)
        hand.key(Key.Backspace, false)
        waitFor("the last character's going") { typed == "Größe " }
        hand.key(Key.CtrlLeft, true)
        hand.key(Key.S, true, "s")
        hand.key(Key.S, false)
        hand.key(Key.CtrlLeft, false)
        waitFor("the shortcut") { saved == 1 }
        assertEquals("Größe ", typed, "a shortcut types nothing")
        hand.key(Key.S, true, "s")
        hand.key(Key.S, false)
        waitFor("the letter with no Ctrl held") { typed == "Größe s" }

        hand.click(window.at("Hold here"), PointerButton.Secondary)
        waitFor("the menu's text") { window.shows("Rename") }
        assertEquals("Rename", window.texts().last().text, "what is over the rest comes last")

        assertTrue(window.shows("Row 0") && !window.shows("Row 100"), "only the rows in sight")
        hand.wheel(window.at("Row 2"), Offset(0f, 5f))
        waitFor("rows further down") { !window.shows("Row 0") && window.texts().any { it.text.startsWith("Row ") } }
        assertEquals(before, TestMouse.pointer(), "the system's pointer")
    }

    @Test
    fun aViewHoldsItsPointerAndTheSystemsStaysFree() = run { window ->
        val before = TestMouse.pointer()
        val hand = window.stagedInput()
        val at = window.at("Hold here")
        hand.press(at)
        waitFor("the pointer held") { hold?.held == true }
        hand.move(at + Offset(500f, -30f))
        val pixels = systemPointer.pixels(NativeDesktop.mainParent()).toFloat()
        waitFor("how far it went") { turned == Offset(500f, -30f) / pixels }
        assertEquals(before, TestMouse.pointer(), "the system's pointer")
        assertTrue(TestMouse.seen() != false, "the system's pointer is seen")
        hand.release(at)
        hold!!.letGo()
        hand.click(Offset(20f, 10f))
        hand.type("a")
        waitFor("text after it was let go") { typed == "a" }
    }

    @Test
    fun itReachesADialogAndAHiddenWindow() = run { window ->
        val hand = window.stagedInput()
        dialog = true
        waitFor("the dialog") { window.others().size == 1 }
        val over = window.others().single()
        val its = over.stagedInput()
        its.click(Offset(40f, 40f))
        its.type("Ada")
        waitFor("the dialog's text") { answer == "Ada" && over.texts().any { it.text == "Ada" } }
        assertTrue(!window.shows("Ada"), "a window tells its own texts alone")
        dialog = false
        waitFor("the dialog's closing") { window.others().isEmpty() }
        assertTrue(over.texts().isEmpty())
        window.visible = false
        delay(300)
        hand.click(Offset(20f, 10f))
        hand.type("unseen")
        waitFor("text in the hidden window") { typed == "unseen" }
    }
}
