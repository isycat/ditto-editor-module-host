@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import toolkit.ui.EditorTheme
import com.isycat.editormodule.Command
import com.isycat.editormodule.frame.x11.toolkit_x11_values
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.appshell.keys.Keymap
import toolkit.ui.WindowControls
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A native window whose own title bar stands in the place of its window manager's (EDITOR-247). */
class NativeTitleBarWindowTest {
    private lateinit var controls: WindowControls

    /** A window beside the main one, open while [torn], and the controls it is given. */
    private val look = BesideLook("Torn out", DpSize(400.dp, 300.dp), null, WindowPlace(300, 300, 400, 300, false), null, IntOffset.Zero, true, Color.Black, Color.White, Color.Black)
    private var torn by mutableStateOf(false)
    private var given: WindowControls? = null
    private var beside: OpenBeside? = null

    private fun place(): WindowPlace = checkNotNull(NativeDesktop.place())

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(5_000) { while (!ready()) delay(10) } ?: error("not $what in 5 s: pointer at ${TestMouse.pointer()}, window at ${place()}, maximised ${controls.maximised}")
    }

    /** What the window manager has around the window: across and down. */
    private fun around(): IntOffset = NativeDesktop.captureWindow().let { IntOffset(place().width - it.width, place().height - it.height) }

    private fun run(test: suspend (OwnWindow) -> Unit) {
        var failure: Throwable? = null
        var done = false
        val at = WindowPlace(200, 150, 900, 500, false)
        runWindow("Browser", DpSize(900.dp, 500.dp), null, ownCaption = true, place = at) { window ->
            window.controls?.let { controls = it }
            EditorTheme {
                Column(Modifier.fillMaxSize().background(Color(0xFF1E1E24))) {
                    StartTitleBar("Example", rememberStartBar(), Keymap(Command.STANDARD), menu = { emptyList() }, onClose = window.quit, controls = window.controls, startTab = false)
                    Box(Modifier.fillMaxSize())
                }
            }
            if (torn) {
                // As the frame opens a tab's window: its content is composed anew with this one's locals.
                val opened = remember { OpenBeside(look, "tab") }
                opened.TakesLocals()
                SideEffect { opened.content = { given = it } }
                DisposableEffect(Unit) {
                    beside = opened
                    NativeDialogs.open(opened)
                    onDispose { NativeDialogs.close(opened) }
                }
            }
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        withTimeoutOrNull(5_000) { while (!onScreen()) delay(10) }
                        delay(500)
                        assertTrue(maximises(), "a window manager runs")
                        assertEquals(IntOffset.Zero, around(), "no caption of the window manager's above the window's own bar")
                        assertNotNull(window.controls)
                        assertEquals(at, place(), "it opens where it was told")
                        test(window)
                        done = true
                    } catch (thrown: Throwable) {
                        failure = thrown
                    } finally {
                        TestMouse.left(false)
                        window.quit()
                    }
                }
            }
        }
        failure?.let { throw it }
        assertTrue(done)
    }

    /** What the window manager made of the main window (WM_STATE): a compositor may keep a minimised one on the server's screen. */
    private fun state(): Int = memScoped {
        val values = allocArray<LongVar>(2)
        if (toolkit_x11_values(NativeDesktop.mainId, "WM_STATE", values, 2) == 2) values[0].toInt() else 0
    }

    /** Presses the first button at [from] and moves it by [by] in steps, as a hand does. */
    private suspend fun drag(from: IntOffset, by: IntOffset) {
        TestMouse.put(from)
        delay(100)
        TestMouse.left(true)
        delay(100)
        for (step in 1..20) {
            TestMouse.put(IntOffset(from.x + by.x * step / 20, from.y + by.y * step / 20))
            delay(20)
        }
        delay(200)
        TestMouse.left(false)
    }

    @Test
    fun itsBarMovesTheWindow() = run {
        val from = place()
        drag(IntOffset(from.x + BAR.x, from.y + BAR.y), IntOffset(120, 90))
        waitFor("moved") { place().let { abs(it.x - from.x - 120) < SLOP && abs(it.y - from.y - 90) < SLOP } }
        assertEquals(from.width to from.height, place().let { it.width to it.height })
        // The release went to the window manager: the bar hears the next press as a new one.
        delay(600)
        val now = place()
        drag(IntOffset(now.x + BAR.x, now.y + BAR.y), IntOffset(-100, -60))
        waitFor("moved again") { place().let { abs(it.x - now.x + 100) < SLOP && abs(it.y - now.y + 60) < SLOP } }
    }

    @Test
    fun itsEdgesResizeIt() = run {
        val from = place()
        drag(IntOffset(from.x + from.width - 2, from.y + 250), IntOffset(80, 0))
        waitFor("wider") { abs(place().width - from.width - 80) < 20 }
        val wide = place()
        assertEquals(from.x to from.height, wide.x to wide.height)
        drag(IntOffset(wide.x + 2, wide.y + wide.height - 3), IntOffset(-60, 50))
        waitFor("larger by its corner") { place().let { abs(it.width - wide.width - 60) < 20 && abs(it.height - wide.height - 50) < 20 } }
    }

    @Test
    fun itMaximisesAndGoesBack() = run {
        val from = place()
        controls.toggleMaximised()
        waitFor("maximised") { controls.maximised && place().maximised }
        assertEquals(IntOffset.Zero, IntOffset(NativeDesktop.captureWindow().width - NativeDesktop.contentSize(WindowChange(1, 1, place(), true, false)).width, 0))
        controls.toggleMaximised()
        waitFor("back") { !controls.maximised && place() == from }
    }

    @Test
    fun maximisedItComesOffAsItsBarIsDragged() = run {
        val from = place()
        controls.toggleMaximised()
        waitFor("maximised") { controls.maximised && NativeDesktop.captureWindow().width > from.width }
        delay(300)
        drag(IntOffset(900, BAR.y), IntOffset(60, 200))
        waitFor("off") { !controls.maximised && place().let { !it.maximised && it.width == from.width } }
        delay(300)
        val pointer = TestMouse.pointer()
        val now = place()
        assertTrue(pointer.x in now.x..now.x + now.width && pointer.y - now.y in 0..40, "the pointer has hold of its bar: $pointer, $now")
    }

    @Test
    fun itMinimises() = run {
        controls.minimise()
        waitFor("away") { state() == ICONIC }
        NativeDesktop.raiseWindow()
        waitFor("on the screen again") { state() == NORMAL && onScreen() }
        assertEquals(IntOffset.Zero, around())
    }

    @Test
    fun aWindowBesideItHasItsOwnBarToo() = run {
        repeat(3) {
            given = null
            torn = true
            withTimeoutOrNull(5_000) { while (given == null) delay(10) }
            delay(400)
            val own = assertNotNull(given)
            val window = assertNotNull(beside?.window)
            assertEquals(WindowPlace(300, 300, 400, 300, false), window.place())
            assertEquals(400 to 300, window.capture().let { it.width to it.height })
            own.toggleMaximised()
            waitFor("maximised beside") { own.maximised }
            assertEquals(false, controls.maximised, "the main window is not")
            torn = false
            waitFor("closed") { beside?.window == null }
        }
    }

    private companion object {
        /** An empty part of the bar. */
        val BAR = IntOffset(250, 20)

        /** How far a press goes before it drags the bar, and a step of the hand. */
        const val SLOP = 30

        const val NORMAL = 1
        const val ICONIC = 3
    }
}
