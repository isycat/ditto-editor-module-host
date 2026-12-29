@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.DesktopNativeMainThread
import androidx.compose.ui.window.WindowGraphics
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.rawValue
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.windows.*
import toolkit.ui.host.InterfaceDevice

/**
 * A window of which the processor draws only what changed shows nothing old, whatever Windows does to it: seen on the
 * screen, and held against the same content drawn whole, as it is once the window was another size.
 */
class KeptPictureTest {
    /** What changes: everything of the content that moves or changes colour goes by it. */
    private var step by mutableIntStateOf(0)
    private var byProcessor = 0
    private var byOpenGl = 0
    private var hwnd = 0L

    @Composable
    private fun Content() = Box(Modifier.fillMaxSize().background(Color(0xff202028))) {
        for (i in 0 until 24) Box(Modifier.offset((i % 6 * 60 + 8).dp, (i / 6 * 50 + 8).dp).size(50.dp, 40.dp).background(Color(0xff305070 + i * 0x050301)))
        // One that moves, seen through; one that changes colour; one in a layer that moves, with a shadow.
        Box(Modifier.offset((step * 37 % 300).dp, (step * 23 % 180).dp).size(70.dp, 45.dp).background(Color(0x80ff8040)))
        Box(Modifier.offset(100.dp, 120.dp).size(30.dp).background(if (step % 2 == 0) Color.Green else Color.Magenta))
        Box(
            Modifier.size(60.dp, 40.dp).graphicsLayer {
                translationX = (step * 41 % 280).toFloat()
                translationY = (step * 31 % 170).toFloat()
                shadowElevation = 6f
            }.background(Color(0xffe0e0ff)),
        )
        // The window's corner, wherever it is.
        Box(Modifier.align(Alignment.BottomEnd).size(12.dp).background(Color.Red))
    }

    @Test
    fun nothingOldIsLeftOnTheScreen() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        var end = {}
        CoroutineScope(DesktopNativeMainThread.dispatcher).launch {
            try {
                while (hwnd == 0L) delay(20)
                delay(1000)
                SetWindowPos(window, HWND_TOPMOST, 40, 40, 0, 0, SWP_NOSIZE.toUInt())
                assertTrue(byProcessor > 0 && byOpenGl == 0, "drawn by the processor $byProcessor times, by OpenGL $byOpenGl: is there a graphics card here?")
                run()
                done = true
            } catch (thrown: Throwable) {
                failure = thrown
            } finally {
                end()
            }
        }
        count()
        ComposeNativeFrames().window("Kept", DpSize(420.dp, 300.dp), null, {}, { hwnd = it.id.toLong() }) { quit ->
            end = { endWindow(quit) }
            Content()
        }
        failure?.let { throw it }
        assertTrue(done, "the test ran to its end")
    }

    /** Counts frames as they end, not as the content draws: one that OpenGL draws of what did not change replays it. */
    private fun count() {
        WindowGraphics.afterFrame {
            if (WindowGraphics.context == null) byProcessor++ else byOpenGl++
            count()
        }
    }

    private val window: HWND? get() = hwnd.toCPointer()

    private suspend fun run() {
        repeat(25) { change() }
        asDrawnWhole("after changes")

        val (width, height) = size()
        for ((w, h) in listOf(width + 90 to height + 60, width - 70 to height - 40, width + 31 to height - 25, width to height)) {
            resize(w, h)
            change()
            change()
            val seen = seen()
            assertEquals(0xff0000, seen.at(seen.width - 4, seen.height - 4), "the red corner after a resize to $w x $h")
            asDrawnWhole("after a resize to $w x $h")
        }

        ShowWindow(window, SW_MINIMIZE)
        delay(300)
        change()
        ShowWindow(window, SW_RESTORE)
        delay(500)
        asDrawnWhole("restored after it was minimized")
        change()
        asDrawnWhole("changed after it was restored")

        val still = seen()
        pass(changing = false)
        assertSame(still, seen(), "after another window passed over it at rest")
        pass(changing = true)
        asDrawnWhole("after another window passed over it as it changed")

        for (scale in listOf(150, 125, 100)) {
            scaled(scale)
            change()
            asDrawnWhole("at $scale%")
            change()
            asDrawnWhole("changed at $scale%")
        }

        // As a 3D view that opens asks for it.
        val before = seen()
        InterfaceDevice.sharing
        for (i in 0 until 200) if (byOpenGl == 0) delay(50)
        assertTrue(byOpenGl > 0, "OpenGL drew no frame in 10 s")
        delay(300)
        assertSame(before, seen(), "as OpenGL took over")
        val drawn = byProcessor
        repeat(5) { change() }
        asDrawnWhole("changed, drawn by OpenGL")
        assertEquals(drawn, byProcessor, "the processor drew on after OpenGL had taken over")
    }

    private suspend fun change() {
        step++
        delay(60)
    }

    /** Holds the window as it is against its content drawn whole. */
    private suspend fun asDrawnWhole(what: String) {
        delay(150)
        val seen = seen()
        val (width, height) = size()
        resize(width + 16, height + 16)
        delay(100)
        resize(width, height)
        delay(150)
        assertSame(seen(), seen, what)
        println("as drawn whole: $what, ${seen.width} x ${seen.height}")
    }

    private fun assertSame(expected: Seen, seen: Seen, what: String) {
        assertEquals(expected.width to expected.height, seen.width to seen.height, what)
        var wrong = 0
        var most = 0
        var first = ""
        for (i in expected.pixels.indices) {
            val a = expected.pixels[i]
            val b = seen.pixels[i]
            val off = maxOf(abs((a shr 16 and 255) - (b shr 16 and 255)), abs((a shr 8 and 255) - (b shr 8 and 255)), abs((a and 255) - (b and 255)))
            if (off > most) most = off
            // OpenGL and the processor round a shadow otherwise.
            if (off > 24 && wrong++ == 0) first = "${i % seen.width},${i / seen.width}"
        }
        assertTrue(wrong == 0, "$what: $wrong pixels differ, by up to $most, the first at $first")
    }

    /** Has a window of the system's own go over this one, and away. */
    private suspend fun pass(changing: Boolean) {
        val over = CreateWindowExW((WS_EX_TOPMOST or WS_EX_NOACTIVATE or WS_EX_TOOLWINDOW).toUInt(), "STATIC", "", WS_POPUP or WS_VISIBLE.toUInt(), 0, 60, 160, 160, null, null, null, null)
        try {
            for (x in 0..480 step 40) {
                SetWindowPos(over, HWND_TOPMOST, x, 60 + x / 5, 160, 160, SWP_NOACTIVATE.toUInt())
                UpdateWindow(over)
                if (changing) change() else delay(30)
            }
        } finally {
            DestroyWindow(over)
        }
        delay(200)
    }

    /** What Windows sends as the window comes to a display scaled to [percent]. */
    private suspend fun scaled(percent: Int) = memScoped {
        val dpi = (96 * percent / 100).toULong()
        val place = alloc<RECT>().apply { left = 40; top = 40; right = 40 + 440 * percent / 100; bottom = 40 + 320 * percent / 100 }
        SendMessageW(window, 0x02E0u, dpi or (dpi shl 16), place.ptr.rawValue.toLong())
        delay(150)
    }

    private fun size(): Pair<Int, Int> = memScoped {
        val at = alloc<RECT>()
        GetWindowRect(window, at.ptr)
        at.right - at.left to at.bottom - at.top
    }

    private fun resize(width: Int, height: Int) {
        SetWindowPos(window, null, 0, 0, width, height, (SWP_NOMOVE or SWP_NOZORDER or SWP_NOACTIVATE).toUInt())
    }

    private class Seen(val width: Int, val height: Int, val pixels: IntArray) {
        fun at(x: Int, y: Int) = pixels[y * width + x]
    }

    /** The window's content as it is on the screen. */
    private fun seen(): Seen = memScoped {
        val client = alloc<RECT>()
        GetClientRect(window, client.ptr)
        val corner = alloc<POINT>()
        ClientToScreen(window, corner.ptr)
        val width = client.right
        val height = client.bottom
        val screen = GetDC(null)
        val memory = CreateCompatibleDC(screen)
        val header = alloc<BITMAPINFO>()
        header.bmiHeader.apply { biSize = sizeOf<BITMAPINFOHEADER>().toUInt(); biWidth = width; biHeight = -height; biPlanes = 1u; biBitCount = 32u; biCompression = BI_RGB.toUInt() }
        val bits = alloc<COpaquePointerVar>()
        val bitmap = CreateDIBSection(screen, header.ptr, DIB_RGB_COLORS.toUInt(), bits.ptr, null, 0u)
        val old = SelectObject(memory, bitmap)
        BitBlt(memory, 0, 0, width, height, screen, corner.x, corner.y, SRCCOPY.toUInt())
        GdiFlush()
        val from = bits.value!!.reinterpret<UByteVar>()
        val pixels = IntArray(width * height) { from[it * 4].toInt() or (from[it * 4 + 1].toInt() shl 8) or (from[it * 4 + 2].toInt() shl 16) }
        SelectObject(memory, old)
        DeleteObject(bitmap)
        DeleteDC(memory)
        ReleaseDC(null, screen)
        Seen(width, height, pixels)
    }
}
