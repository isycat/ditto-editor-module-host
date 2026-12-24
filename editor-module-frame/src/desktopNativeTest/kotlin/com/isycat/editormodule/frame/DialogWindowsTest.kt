package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.skia.Bitmap
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What a native program opens through [LocalFrameWindows], as the system has it: a window of its own over the program's. */
class DialogWindowsTest {
    private val LocalWord = compositionLocalOf { "none" }

    private var word by mutableStateOf("one")
    private var open by mutableStateOf(false)
    private var second by mutableStateOf(false)
    private var closeAsked = 0

    /** What each dialog's content read, and that it left. */
    private val events = ArrayList<String>()

    @Composable
    private fun Dialogs() {
        val windows = LocalFrameWindows.current
        if (open) windows.Dialog("Settings", SIZE, Color.Black, resizable = true, onClose = { closeAsked++; open = false }, onPreviewKey = { false }) { modifier ->
            val read = LocalWord.current
            remember(read) { events += "settings $read" }
            DisposableEffect(Unit) { onDispose { events += "settings gone" } }
            Box(modifier.background(Color.Blue))
            if (second) LocalFrameWindows.current.Dialog("Sure?", DpSize(300.dp, 200.dp), Color.Black, resizable = false, onClose = { second = false }, onPreviewKey = { false }) {
                Box(it.background(Color.Green))
            }
        }
    }

    private fun Bitmap.middle() = Color(getColor(width / 2, height * 3 / 4))

    /** By its right bottom corner, which no dialog here covers: X11 has no picture of what another window covers. */
    private fun Bitmap.corner() = Color(getColor(width - 5, height - 5))
    private fun Color.near(other: Color) = abs(red - other.red) + abs(green - other.green) + abs(blue - other.blue) < 0.2f

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s: $events, ${NativeDialogs.windows.map { it.place() }}")
    }

    private fun shows(window: Int, color: Color) = NativeDialogs.windows.getOrNull(window)?.let { runCatching { it.capture() }.getOrNull() }?.middle()?.near(color) == true

    private fun run(place: WindowPlace? = null, test: suspend (OwnWindow) -> Unit) {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        runWindow("Program", DpSize(640.dp, 480.dp), null, place = place) { window ->
            Box(Modifier.fillMaxSize().background(Color.Red))
            CompositionLocalProvider(LocalWord provides word) { Dialogs() }
            LaunchedEffect(Unit) {
                // Outlives the window's content, as a test of its closing does.
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        waitFor("first frame") { runCatching { NativeDesktop.captureWindow() }.getOrNull()?.corner()?.near(Color.Red) == true }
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
        assertTrue(done, "the test ran to its end: $events")
    }

    @Test
    fun aDialogIsAWindowOfItsOwn() = run { window ->
        open = true
        waitFor("dialog") { shows(0, Color.Blue) }
        assertTrue(pictured { NativeDesktop.captureWindow() }.corner().near(Color.Red), "the program's window shows its own content")
        assertEquals(listOf("settings one"), events, "composed with what the program provides")
        val place = assertNotNull(NativeDialogs.windows.single().place())
        val inside = pictured { NativeDialogs.windows.single().capture() }
        println("dialog at $place, its content ${inside.width}x${inside.height}")
        // Its frame is part of the size asked for, as AWT's is: whatever the scale, its content is no larger.
        assertEquals(SIZE.width.value / SIZE.height.value, place.width / place.height.toFloat(), 0.02f, "$place")
        assertTrue(inside.width <= place.width * 2 && inside.height <= place.height * 2)
        word = "two"
        waitFor("the program's change") { "settings two" in events }
        assertNotNull(window.place())
        open = false
        waitFor("its closing") { NativeDialogs.windows.isEmpty() }
        // On macOS, whose dialogs' windows are kept for the next ones, its content leaves with a frame after the window went.
        waitFor("its content's leaving") { events.last() == "settings gone" }
        assertTrue(pictured { NativeDesktop.captureWindow() }.corner().near(Color.Red), "the program's window is still there")
        // And another time.
        open = true
        waitFor("the dialog again") { shows(0, Color.Blue) }
        assertEquals(place, NativeDialogs.windows.single().place(), "in the same place")
    }

    @Test
    fun aDialogsOwnDialogClosesWithIt() = run {
        open = true
        second = true
        waitFor("both") { shows(0, Color.Blue) && shows(1, Color.Green) }
        second = false
        waitFor("the second's closing") { NativeDialogs.windows.size == 1 }
        second = true
        waitFor("both again") { shows(1, Color.Green) }
        open = false
        waitFor("both closing") { NativeDialogs.windows.isEmpty() }
    }

    @Test
    fun aDialogClosesWithTheProgram() = run {
        open = true
        waitFor("dialog") { shows(0, Color.Blue) }
        // The window closes with it open; runWindow returns once neither is left.
    }

    @Test
    fun aDialogOpensInTheMiddleOfItsWindow() = run(WindowPlace(40, 60, 700, 560)) { window ->
        open = true
        waitFor("dialog") { shows(0, Color.Blue) }
        val over = assertNotNull(window.place())
        val dialog = assertNotNull(NativeDialogs.windows.single().place())
        println("dialog at $dialog over $over")
        assertTrue(abs(2 * dialog.x + dialog.width - 2 * over.x - over.width) <= 4, "$dialog in the middle of $over across")
        assertTrue(abs(2 * dialog.y + dialog.height - 2 * over.y - over.height) <= 4, "$dialog in the middle of $over down")
    }

    @Test
    fun aDialogIsWholeOnTheScreenItsWindowIsPartlyOff() = run { window ->
        NativeDesktop.change(WindowChange(0, 0, WindowPlace(-400, 60, 700, 560), ownCaption = false, centred = false)) {}
        // As its system has moved it.
        withTimeoutOrNull(2_000) { while (window.place()!!.x > -200) delay(20) }
        val over = assertNotNull(window.place())
        // Some window managers keep a window on the screen: then there is nothing to see here.
        if (over.x > -200) return@run println("not tested: the window stands at $over")
        open = true
        waitFor("dialog") { shows(0, Color.Blue) }
        val dialog = assertNotNull(NativeDialogs.windows.single().place())
        println("dialog at $dialog over $over")
        assertTrue(dialog.x in 0..20, "$dialog at the screen's edge over $over")
    }

    private companion object {
        val SIZE = DpSize(500.dp, 400.dp)
    }
}
