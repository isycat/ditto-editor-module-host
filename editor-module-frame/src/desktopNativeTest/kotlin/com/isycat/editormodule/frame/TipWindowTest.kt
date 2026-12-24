package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.ui.HoverTip
import toolkit.ui.LocalWindowPointer
import toolkit.ui.TipText
import toolkit.ui.WindowPointer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A tip in a native window, the mouse resting where the system has it: it goes with the document it belongs to (EDITOR-73). */
class TipWindowTest {
    private lateinit var pointer: WindowPointer

    /** Whether the document the tip belongs to is the one in front; else it is kept composed, unplaced. */
    private var front by mutableStateOf(true)

    /** How many tips show. */
    private var tips = 0

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s: $tips tips, pointer ${TestMouse.pointer()} in ${pointer.contentOnScreen()}")
    }

    /**
     * Rests the pointer at [at] until the tip shows, moved a little again where none has come in 2 s: macOS now and then
     * tells a window that has just come nothing of the pointer's first moves.
     */
    private suspend fun restUntilTip(what: String, at: IntOffset) {
        var nudge = 0
        withTimeoutOrNull(10_000) {
            while (tips == 0) {
                TestMouse.put(at + IntOffset(nudge % 2 * 4, 0))
                nudge++
                withTimeoutOrNull(2_000) { while (tips == 0) delay(5) }
            }
        }
        waitFor(what) { tips == 1 }
    }

    @Test
    fun aTipGoesAsAnotherDocumentComesToTheFront() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        runWindow("Tips", DpSize(480.dp, 360.dp), null) { window ->
            pointer = checkNotNull(LocalWindowPointer.current)
            Layout({
                HoverTip(tip = {
                    DisposableEffect(Unit) {
                        tips++
                        onDispose { tips-- }
                    }
                    TipText("Saves it")
                }) { Box(Modifier.fillMaxSize().background(Color.Red)) }
                Box(Modifier.fillMaxSize().background(Color.Blue))
            }) { documents, constraints ->
                val shown = documents[if (front) 0 else 1].measure(constraints)
                layout(constraints.maxWidth, constraints.maxHeight) { shown.place(0, 0) }
            }
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        waitFor("frame") { runCatching { NativeDesktop.captureWindow() }.isSuccess && pointer.contentOnScreen() != null }
                        delay(500)
                        val area = assertNotNull(pointer.contentOnScreen())
                        // Moved in the window, as a hand comes to rest there.
                        TestMouse.put(area.center - IntOffset(40, 40))
                        delay(100)
                        restUntilTip("tip", area.center)
                        // As by a key: the pointer does not move.
                        front = false
                        waitFor("end of the tip") { tips == 0 }
                        delay(1000)
                        assertEquals(0, tips, "nor does it come back")
                        front = true
                        delay(100)
                        restUntilTip("tip once the document is in front again", area.center + IntOffset(20, 20))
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
        assertTrue(done, "the test ran")
    }
}
