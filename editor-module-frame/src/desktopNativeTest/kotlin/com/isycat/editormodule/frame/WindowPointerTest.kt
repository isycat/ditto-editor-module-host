package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.ui.LocalWindowPointer
import toolkit.ui.PointerHold
import toolkit.ui.WindowPointer
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The pointer held by a view in a native window, the mouse moved and pressed as the system has it of a real one. */
class WindowPointerTest {
    private lateinit var pointer: WindowPointer
    private var hold: PointerHold? = null
    private var moved = IntOffset.Zero
    private var lost = 0
    private var pressed = 0
    private var released = 0
    private var pressedAt = Offset.Unspecified

    /** The interface's pixels in one of the desktop's units. */
    private var pixels = 1f
    private var dialog by mutableStateOf(false)

    private fun take(at: Offset? = null) {
        hold = pointer.hold(at, onLetGo = { lost++ }) { dx, dy -> moved += IntOffset(dx.toInt(), dy.toInt()) }
    }

    private fun run(test: suspend (IntRect) -> Unit) {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        runWindow("Look", DpSize(480.dp, 360.dp), null) { window ->
            pointer = checkNotNull(LocalWindowPointer.current)
            Box(
                Modifier.fillMaxSize().background(Color.Red).pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            when (event.type) {
                                // As flying through a scene does.
                                PointerEventType.Press -> {
                                    pressed++
                                    pressedAt = event.changes.first().position
                                    if (hold?.held != true) take()
                                }
                                PointerEventType.Release -> {
                                    released++
                                    hold?.letGo()
                                }
                            }
                        }
                    }
                },
            )
            if (dialog) LocalFrameWindows.current.Dialog("Over it", DpSize(200.dp, 150.dp), Color.Black, resizable = false, onClose = { dialog = false }, onPreviewKey = { false }) {
                Box(it)
            }
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        waitFor("frame") { runCatching { NativeDesktop.captureWindow() }.isSuccess && pointer.contentOnScreen() != null }
                        // The keyboard comes with the window, once the system has it there.
                        delay(500)
                        awaitKeyboard()
                        val area = assertNotNull(pointer.contentOnScreen())
                        pixels = (pictured { NativeDesktop.captureWindow() }.width / area.width).coerceAtLeast(1).toFloat()
                        test(area)
                        done = true
                    } catch (thrown: Throwable) {
                        failure = thrown
                    } finally {
                        TestMouse.right(false)
                        endWindow(window.quit)
                    }
                }
            }
        }
        failure?.let { throw it }
        assertTrue(done, "the test ran")
    }

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) }
            ?: error("no $what in 10 s: held ${hold?.held}, moved $moved, lost $lost, pressed $pressed, released $released, pointer ${TestMouse.pointer()} in ${pointer.contentOnScreen()}")
    }

    private fun assertSeen(seen: Boolean) = TestMouse.seen()?.let { assertEquals(seen, it, "the pointer seen") }

    @Test
    fun theMouseGoesOnPastTheScreensEdgeWhileItsButtonIsHeld() = run { area ->
        val home = area.topLeft + IntOffset(area.width / 4, area.height / 3)
        TestMouse.put(home)
        delay(100)
        TestMouse.right(true)
        waitFor("hold") { hold?.held == true }
        assertSeen(false)
        // Farther than any screen, and past two edges at once.
        repeat(30) {
            TestMouse.move(300, -200)
            delay(2)
        }
        waitFor("motion") { moved == IntOffset(9000, -6000) }
        delay(100)
        assertEquals(home, TestMouse.pointer(), "it rests where it was")
        assertEquals(1, pressed)
        TestMouse.right(false)
        waitFor("release") { released == 1 }
        assertEquals(false, hold?.held)
        assertEquals(home, TestMouse.pointer(), "let go, it is where it was")
        assertSeen(true)
        TestMouse.move(20, 10)
        delay(200)
        assertEquals(IntOffset(9000, -6000), moved, "nothing is told once it is let go of")
        assertEquals(0, lost, "the view let go itself")
    }

    @Test
    fun aPointerOutsideTheWindowRestsInItAndGoesBack() = run { area ->
        val home = IntOffset(area.right + 40, area.bottom + 30)
        TestMouse.put(home)
        take()
        assertEquals(true, hold?.held)
        delay(100)
        assertEquals(area.center, TestMouse.pointer())
        TestMouse.move(-7, 5)
        waitFor("motion") { moved == IntOffset(-7, 5) }
        hold!!.letGo()
        assertEquals(home, TestMouse.pointer())
        hold!!.letGo()
        delay(100)
        assertEquals(0, lost)
        // Taken again at once, and by another: the first is told.
        take()
        val first = hold!!
        take()
        waitFor("the first let go of") { lost == 1 }
        assertEquals(false to true, first.held to hold!!.held)
    }

    @Test
    fun itRestsWhereTheViewSaysAndGoesBack() = run { area ->
        val home = area.topLeft + IntOffset(30, 30)
        TestMouse.put(home)
        // The interface's pixels: the desktop's, but on macOS, whose desktop is in points.
        take(at = Offset(100f * pixels, 80f * pixels))
        waitFor("rest") { TestMouse.pointer() == area.topLeft + IntOffset(100, 80) }
        TestMouse.move(400, 0)
        waitFor("motion") { moved == IntOffset(400, 0) }
        delay(100)
        assertEquals(area.topLeft + IntOffset(100, 80), TestMouse.pointer())
        TestMouse.right(true)
        waitFor("press") { pressed == 1 }
        assertEquals(Offset(100f * pixels, 80f * pixels), pressedAt, "a press comes where it rests")
        TestMouse.right(false)
        waitFor("release") { released == 1 }
        assertEquals(home, TestMouse.pointer())
    }

    @Test
    fun aPressThatBringsTheWindowForwardHolds() = run { area ->
        if (!TestMouse.keyboardAway()) return@run println("skipped: the keyboard stays")
        val home = area.topLeft + IntOffset(area.width / 2, area.height / 2)
        TestMouse.put(home)
        delay(100)
        TestMouse.right(true)
        waitFor("hold") { hold?.held == true }
        TestMouse.move(50, 0)
        // Longer than a window waits for the keyboard without a press.
        delay(1200)
        assertEquals(true to IntOffset(50, 0), hold?.held to moved)
        TestMouse.right(false)
        waitFor("release") { released == 1 }
        assertEquals(0, lost)
        // Without a press, a window the keyboard is not in does not keep the pointer.
        TestMouse.keyboardAway()
        take()
        if (hold != null) waitFor("letting go") { hold?.held == false }
    }

    @OptIn(ExperimentalNativeApi::class, NativeRuntimeApi::class)
    @Test
    fun nothingOfTheViewIsKeptOnceItLetsGo() = run {
        // In a function of its own, so that nothing here still refers to it.
        fun taken(): WeakReference<Any> {
            val shown = Any()
            assertNotNull(pointer.hold(onLetGo = { shown.hashCode() }) { _, _ -> shown.hashCode() }).letGo()
            return WeakReference(shown)
        }
        val shown = taken()
        // A system's own thread hears of it a moment later.
        waitFor("the view's leaving") {
            GC.collect()
            shown.get() == null
        }
    }

    @Test
    fun aWindowThatLosesTheKeyboardLetsGo() = run { area ->
        // Where no window manager runs, nothing moves the keyboard to a dialog.
        if (!maximises()) return@run println("skipped: no window manager")
        val home = area.topLeft + IntOffset(30, 30)
        TestMouse.put(home)
        take()
        assertEquals(true, hold?.held)
        dialog = true
        waitFor("letting go") { lost == 1 }
        assertEquals(false, hold!!.held)
        assertEquals(home, TestMouse.pointer())
        assertSeen(true)
        TestMouse.move(5, 5)
        delay(100)
        assertEquals(IntOffset.Zero, moved, "told of nothing")
        dialog = false
        waitFor("the dialog's closing") { NativeDialogs.windows.isEmpty() }
    }
}
