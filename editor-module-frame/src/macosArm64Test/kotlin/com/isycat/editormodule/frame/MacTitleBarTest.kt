@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.AppKit.NSAppearanceNameDarkAqua
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowCloseButton
import platform.AppKit.NSWindowMiniaturizeButton
import platform.AppKit.NSWindowZoomButton
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.Theme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A native program's window on macOS has one title bar, the program's, with the system's buttons on it ([MacCaption]). */
class MacTitleBarTest {
    private object NoFiles : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private var pressed = 0
    private var sign = Rect.Zero

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s")
    }

    private fun run(test: suspend (NSWindow) -> Unit) {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        val state = HostDocuments("Notes", HostExtensions.of(emptyList()), Log(), NoFiles, CoroutineScope(NativeDesktop.mainThread), platform = testPlatform())
        val program = EditorProgram(
            "notes", "Notes", icon = toolkit.ui.Icons.File, start = { toolkit.ui.Label("Start a note") },
            barStart = { Box(Modifier.size(40.dp, 24.dp).onGloballyPositioned { sign = it.boundsInRoot() }.background(Color.Green).clickable { pressed++ }) },
        )
        runWindow("Program", DpSize(900.dp, 500.dp), null, ownCaption = true, place = WindowPlace(80, 80, 900, 500)) { window ->
            EditorTheme {
                val colors = Theme.colors
                SideEffect { window.colourFrame(colors.header, colors.text, colors.border) }
                HostScreen(state, program, window.controls, onSearch = {})
            }
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        waitFor("title bar") { sign != Rect.Zero }
                        test(assertNotNull(MacPointer.window(NativeDesktop.mainParent())))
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

    /** Keeps the window's picture, in which the program's sign stands where the program has it. */
    private suspend fun picture(name: String) {
        val seen = NativeDesktop.captureWindow()
        testPlatform().files.write(pictureDirectory().resolve("mac-title-bar-$name.png"), Image.makeFromBitmap(seen).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        for (y in listOf(sign.top + 2, sign.bottom - 3)) {
            val color = seen.getColor(sign.center.x.toInt(), y.toInt())
            // The screen's own colours are not quite the program's.
            assertTrue((color shr 8 and 0xff) > 200 && (color shr 16 and 0xff) < 140 && (color and 0xff) < 100, "$name: the sign is drawn where it is, at $y: ${color.toUInt().toString(16)}")
        }
    }

    /** Each of the system's buttons' middle, from the window's left and top. */
    private fun buttons(window: NSWindow) = listOf(NSWindowCloseButton, NSWindowMiniaturizeButton, NSWindowZoomButton).map { kind ->
        val button = assertNotNull(window.standardWindowButton(kind))
        val high = window.frame.useContents { size.height }
        button.convertRect(button.bounds, toView = null).useContents { (origin.x + size.width / 2) to high - (origin.y + size.height / 2) }
    }

    private fun assertOnTheBar(window: NSWindow, said: String) {
        val at = buttons(window)
        assertTrue(at.all { abs(it.second - 20.0) <= 1.0 }, "$said: in the middle of a bar 40 high: $at")
        assertTrue(at.first().first in 12.0..22.0 && at.last().first in 55.0..68.0, "$said: at the left: $at")
    }

    @Test
    fun theWindowsOnlyBarIsTheProgramsWithTheSystemsButtonsOnIt() = run { window ->
        val content = assertNotNull(window.contentView).frame.useContents { size.height }
        assertEquals(window.frame.useContents { size.height }, content, "the content goes up to the window's top")
        assertEquals(NSAppearanceNameDarkAqua, window.appearance?.name)
        // Laid out by the system since, once and again.
        delay(500)
        picture("opened")
        assertOnTheBar(window, "as it opens")
        NativeDesktop.entitle("Shopping.note, Notes")
        delay(300)
        assertOnTheBar(window, "titled anew")
        NativeDesktop.change(WindowChange(0, 0, WindowPlace(80, 80, 700, 420), ownCaption = true, centred = false)) {}
        delay(300)
        picture("smaller")
        assertOnTheBar(window, "smaller")
    }

    @Test
    fun aPressInTheBarIsTheProgramsAndADragOfItsEmptyPartMovesTheWindow() = run { window ->
        waitFor("the keyboard") { takesKeyboard() }
        fun place() = NativeDesktop.standing(window)
        val scale = window.backingScaleFactor
        fun at(x: Float, y: Float) = IntOffset(place().x + (x / scale).roundToInt(), place().y + (y / scale).roundToInt())
        suspend fun click(to: IntOffset) {
            TestMouse.put(to)
            delay(100)
            TestMouse.left(true)
            delay(50)
            TestMouse.left(false)
        }
        val before = place()
        click(at(sign.center.x, sign.center.y))
        waitFor("press on the program's sign") { pressed == 1 }
        // The free part of the bar, left of the sign.
        val from = at(sign.left - 60 * scale.toFloat(), sign.center.y)
        TestMouse.put(from)
        delay(100)
        TestMouse.left(true)
        for (step in 1..12) {
            delay(30)
            TestMouse.drag(from + IntOffset(step * 5, step * 4))
        }
        delay(100)
        TestMouse.left(false)
        waitFor("move of the window from $before") { place().x > before.x + 20 && place().y > before.y + 15 }
        // The interface knows the button is up again: the next press is one.
        delay(500)
        click(at(sign.center.x, sign.center.y))
        waitFor("press after the move") { pressed == 2 }
    }
}
