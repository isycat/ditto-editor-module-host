@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, androidx.compose.ui.InternalComposeUiApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.DesktopNativePen
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.posix.getenv
import platform.posix.memset
import platform.windows.*
import kotlin.concurrent.Volatile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A pen of Windows' own making on a real native window: a stroke reaches the interface once, as a stylus's, and a press on
 * the tab bar's empty part moves the window. The JVM window's is toolkit.ui.host.PenWindowTest. It moves the system's
 * pointer, so it runs only where nobody sits at the screen (TOOLKIT_PRIVATE_DISPLAY), as on the build machine.
 */
class NativePenWindowTest {
    /** One pointer event as the interface had it. */
    private data class Had(val type: PointerEventType, val whose: PointerType, val pressure: Float, val samples: Int?)

    @Volatile
    private var had = listOf<Had>()

    /** Whether a press starts the system's move of the window. */
    @Volatile
    private var moves = false

    @Test
    fun aSyntheticPenDrawsAndMovesTheWindow() {
        if (getenv("TOOLKIT_PRIVATE_DISPLAY")?.toKString() != "1") return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        var window: HWND? = null
        var controls: toolkit.ui.WindowControls? = null
        ComposeNativeFrames().window("Pen", DpSize(640.dp, 480.dp), null, {}, { window = it.id.toLong().toCPointer() }) { quit ->
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.first()
                            had = had + Had(event.type, change.type, change.pressure, (event.nativeEvent as? DesktopNativePen)?.samples?.size)
                            if (moves && event.type == PointerEventType.Press) controls?.move()
                        }
                    }
                },
            )
            LaunchedEffect(Unit) {
                try {
                    withFrameNanos {}
                    val shown = window!!
                    controls = Win32TitleBar.install(shown)
                    SetWindowPos(shown, HWND_TOPMOST, 100, 100, 0, 0, SWP_NOSIZE.toUInt())
                    // Off the window's thread, which the system's move holds until the pen lifts.
                    withContext(Dispatchers.Default) {
                        val pen = Pen()
                        try {
                            draws(pen)
                            moves = true
                            movesWindow(pen, shown)
                        } finally {
                            pen.close()
                        }
                    }
                    done = true
                } catch (thrown: Throwable) {
                    failure = thrown
                } finally {
                    quit()
                }
            }
        }
        failure?.let { throw it }
        assertTrue(done, "the pen was read")
    }

    private suspend fun draws(pen: Pen) {
        comes(pen, 300, 300)
        pen.say(300, 300, touches = true, pressure = 256)
        for (step in 1..10) {
            pen.say(300 + step * 5, 300 + step * 3, touches = true, pressure = 256 + step * 64)
            delay(8)
        }
        pen.say(350, 330, touches = false)
        waitFor("release") { had.any { it.type == PointerEventType.Release } }
        // What follows, were anything sent twice.
        delay(300)
        val had = had
        assertEquals(1, had.count { it.type == PointerEventType.Press }, "one press of one touch: $had")
        assertEquals(1, had.count { it.type == PointerEventType.Release }, "one release: $had")
        val stroke = had.subList(had.indexOfFirst { it.type == PointerEventType.Press }, had.indexOfFirst { it.type == PointerEventType.Release } + 1)
        assertTrue(stroke.all { it.whose == PointerType.Stylus && it.samples != null }, "the stroke is a stylus's alone: $stroke")
        assertEquals(0.25f, stroke.first().pressure)
        assertEquals(896 / 1024f, stroke.maxOf { it.pressure })
    }

    private suspend fun movesWindow(pen: Pen, window: HWND) {
        val before = place(window)
        had = listOf()
        comes(pen, 300, 300)
        pen.say(300, 300, touches = true, pressure = 512)
        waitFor("press") { had.any { it.type == PointerEventType.Press } }
        // Held a while where it landed, still told of: Windows may press the mouse only as the pen moves.
        repeat(40) {
            pen.say(300, 300, touches = true, pressure = 512)
            delay(16)
        }
        for (step in 1..20) {
            pen.say(300 + step * 5, 300 + step * 3, touches = true, pressure = 512)
            delay(16)
        }
        pen.say(400, 360, touches = false)
        delay(500)
        val after = place(window)
        assertTrue(after.first - before.first > 50 && after.second - before.second > 30, "moved from $before to $after; the interface had $had")
    }

    /** The pen in the air, told of again and again, as a real one is: Windows takes one it hears no more of for gone. */
    private suspend fun comes(pen: Pen, x: Int, y: Int) = waitFor("pen in the air") {
        pen.say(x, y, touches = false)
        had.any { it.samples != null }
    }

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(30_000) { while (!ready()) delay(10) } ?: error("no $what in 30 s; the interface had $had")
    }

    private fun place(window: HWND): Pair<Int, Int> = memScoped {
        val rect = alloc<RECT>()
        GetWindowRect(window, rect.ptr)
        rect.left to rect.top
    }

    /** A pen of Windows' own making (CreateSyntheticPointerDevice, Windows 10 1809). */
    private class Pen {
        private fun user32(name: String) = checkNotNull(GetProcAddress(GetModuleHandleW("user32.dll"), name)) { "User32 has no $name" }

        private val inject = user32("InjectSyntheticPointerInput").reinterpret<CFunction<(COpaquePointer?, COpaquePointer, UInt) -> Int>>()
        private val device = checkNotNull(
            user32("CreateSyntheticPointerDevice").reinterpret<CFunction<(Int, UInt, Int) -> COpaquePointer?>>()(PEN, 1u, FEEDBACK_NONE),
        ) { "Windows makes no synthetic pen" }
        private var touched = false

        fun say(x: Int, y: Int, touches: Boolean, pressure: Int = 0) = memScoped {
            // POINTER_TYPE_INFO: its type, then a POINTER_PEN_INFO.
            val typed = allocArray<ByteVar>(SIZE)
            memset(typed, 0, SIZE.toULong())
            fun put(offset: Int, value: Int) { (typed + offset)!!.reinterpret<IntVar>().pointed.value = value }
            put(0, PEN)
            put(8, PEN)
            val change = if (touches && !touched) DOWN else if (!touches && touched) UP else UPDATE
            put(20, IN_RANGE or (if (touches) IN_CONTACT else 0) or change)
            put(40, x)
            put(44, y)
            put(108, HAS_PRESSURE)
            put(112, pressure)
            touched = touches
            check(inject(device, typed, 1u) != 0) { "Windows took no synthetic pen's input: ${GetLastError()}" }
        }

        fun close() {
            user32("DestroySyntheticPointerDevice").reinterpret<CFunction<(COpaquePointer?) -> Unit>>()(device)
        }

        private companion object {
            const val PEN = 3
            const val FEEDBACK_NONE = 3
            const val SIZE = 160
            const val IN_RANGE = 0x2
            const val IN_CONTACT = 0x4
            const val DOWN = 0x10000
            const val UPDATE = 0x20000
            const val UP = 0x40000
            const val HAS_PRESSURE = 1
        }
    }
}
