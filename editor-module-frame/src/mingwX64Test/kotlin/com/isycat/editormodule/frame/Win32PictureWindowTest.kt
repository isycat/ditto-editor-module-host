@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowGraphics
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.cinterop.toCPointer
import kotlinx.coroutines.delay
import org.jetbrains.skia.Bitmap
import platform.windows.*

/** A native window's picture on Windows is what the window draws, whatever Windows' own picture of it holds. */
class Win32PictureWindowTest {
    private var color by mutableStateOf(Color.Red)
    private val hwnd: HWND get() = NativeDesktop.mainParent().toCPointer()!!

    @Test
    fun drawnByWhatTheMachineHas() = shows()

    @Test
    fun drawnThroughOpenGl() {
        if (mayOpenWindows()) WindowGraphics.need()
        shows(openGl = true)
    }

    private fun shows(openGl: Boolean = false) {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        runWindow("Pictured", DpSize(420.dp, 300.dp), icon = null) { window ->
            Box(Modifier.fillMaxSize().background(color)) { Box(Modifier.size(30.dp).background(Color.Blue)) }
            LaunchedEffect(Unit) {
                try {
                    delay(1000)
                    if (openGl) assertTrue(WindowGraphics.comes, "OpenGL draws it")
                    check(window)
                    done = true
                } catch (thrown: Throwable) {
                    failure = thrown
                } finally {
                    endWindow(window.quit)
                }
            }
        }
        failure?.let { throw it }
        assertTrue(done, "the test ran to its end")
    }

    private suspend fun check(window: OwnWindow) {
        // At once, no frame waited for.
        color = Color.Green
        window.capture().isWindow(Color.Green, "in sight")
        delay(300)
        println("Windows' own picture in sight: ${ofWindows()}")

        val over = CreateWindowExW((WS_EX_TOPMOST or WS_EX_NOACTIVATE or WS_EX_TOOLWINDOW).toUInt(), "STATIC", "", WS_POPUP or WS_VISIBLE.toUInt(), 0, 0, 3000, 2000, null, null, null, null)
        try {
            color = Color.Yellow
            window.capture().isWindow(Color.Yellow, "covered")
        } finally {
            DestroyWindow(over)
        }

        val child = CreateWindowExW(0u, "STATIC", "", WS_CHILD.toUInt() or WS_VISIBLE.toUInt() or SS_WHITERECT.toUInt(), 100, 60, 80, 50, hwnd, null, null, null)
        try {
            UpdateWindow(child)
            delay(300)
            val picture = window.capture()
            picture.isWindow(Color.Yellow, "with a child window")
            // Where Windows' picture is not the window (all black under Wine), the child is left out rather than taken from it.
            val right = ofWindows().getOrNull() == listOf(0, 255, 255)
            println("Windows' own picture with a child window is the window: $right")
            assertEquals((if (right) Color.White else Color.Yellow).toArgb(), picture.getColor(140, 85), "the child window's place")
            assertEquals(Color.Yellow.toArgb(), picture.getColor(190, 85), "beside it")
        } finally {
            DestroyWindow(child)
        }

        window.visible = false
        delay(500)
        color = Color.Magenta
        println("Windows' own picture off the screen: ${ofWindows()}")
        window.capture().isWindow(Color.Magenta, "off the screen")
        window.visible = true
        delay(500)
        color = Color.Cyan
        window.capture().isWindow(Color.Cyan, "back on it")
    }

    private fun ofWindows() = runCatching { Win32Picture.printed(hwnd) }.map { (it.pixels.size - 12).let { last -> (0..2).map { i -> it.pixels[last + i].toInt() and 255 } } }

    private fun Bitmap.isWindow(rest: Color, what: String) {
        assertEquals(Color.Blue.toArgb(), getColor(5, 5), "$what: the top left")
        assertEquals(rest.toArgb(), getColor(width - 3, height - 3), "$what: the bottom right")
        assertEquals(rest.toArgb(), getColor(width / 2, height - 20), "$what: the bottom")
    }

    private fun picture(width: Int, height: Int, color: (Int, Int) -> Int) =
        WindowPicture(width, height, ByteArray(width * height * 4) { i -> (color(i / 4 % width, i / 4 / width) shr (i % 4 * 8)).toByte() })

    @Test
    fun aChildsPlaceIsTakenOnlyFromAPictureOfTheSameWindow() {
        val area = IntRect(20, 10, 200, 40)
        val drawn = { x: Int, y: Int -> x * 2 + y * 256 }
        val behind = { x: Int, y: Int -> 0x804020 + x * y }
        fun inside(x: Int, y: Int) = x >= 20 && y in 10 until 40

        val own = picture(100, 80, drawn)
        assertTrue(own.takes(picture(100, 80) { x, y -> if (inside(x, y)) 0x123456 else drawn(x, y) }, listOf(area)))
        assertContentEquals(picture(100, 80) { x, y -> if (inside(x, y)) 0x123456 else drawn(x, y) }.pixels, own.pixels)

        val kept = picture(100, 80, drawn)
        assertFalse(kept.takes(picture(100, 80, behind), listOf(area)), "what lies behind the window")
        assertFalse(kept.takes(picture(90, 80, drawn), listOf(area)), "another size")
        assertFalse(kept.takes(picture(100, 80, drawn), listOf(IntRect(0, 0, 100, 80))), "nothing to tell by")
        assertContentEquals(picture(100, 80, drawn).pixels, kept.pixels)
    }
}
