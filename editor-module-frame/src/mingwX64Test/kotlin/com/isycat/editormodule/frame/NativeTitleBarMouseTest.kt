@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowGraphics
import com.isycat.editormodule.Command
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import platform.posix.getenv
import platform.posix.system
import platform.windows.*
import toolkit.appshell.keys.Keymap
import toolkit.ui.EditorTheme
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A native window's own title bar on Windows under the system's mouse, as [Win32TitleBar] has it: what a caption of the system's does, it does.
 * The mouse is moved and pressed off the window's thread, which the system's own move holds until the button goes up.
 */
class NativeTitleBarMouseTest {
    /** A window's whole rectangle, or its content's, in the screen's pixels. */
    private data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top

        fun near(other: Area, by: Int) = abs(left - other.left) <= by && abs(top - other.top) <= by && abs(right - other.right) <= by && abs(bottom - other.bottom) <= by
    }

    private lateinit var hwnd: HWND

    private fun whole(): Area = memScoped { alloc<RECT>().also { GetWindowRect(hwnd, it.ptr) }.let { Area(it.left, it.top, it.right, it.bottom) } }

    private fun content(): Area = memScoped {
        val size = alloc<RECT>().also { GetClientRect(hwnd, it.ptr) }
        val at = alloc<POINT>()
        ClientToScreen(hwnd, at.ptr)
        Area(at.x, at.y, at.x + size.right, at.y + size.bottom)
    }

    /** What the screen has free of the taskbar. */
    private fun work(): Area = memScoped { alloc<RECT>().also { SystemParametersInfoW(SPI_GETWORKAREA.convert(), 0u, it.ptr, 0u) }.let { Area(it.left, it.top, it.right, it.bottom) } }

    private fun maximised() = IsZoomed(hwnd) != 0

    private fun px(dp: Int) = dp * Win32TitleBar.dpi(hwnd) / 96

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(5_000) { while (!ready()) delay(10) } ?: error("not $what in 5 s: the window ${whole()}, its content ${content()}, maximised ${maximised()}, on ${work()}")
    }

    /** Where nothing moves any more. */
    private suspend fun settled(): Area {
        var last = whole()
        var since = 0
        while (since < 15) {
            delay(20)
            val now = whole()
            since = if (now == last) since + 1 else 0
            last = now
        }
        return last
    }

    /** As a mouse's own input, which the system's move reads, where only setting the pointer's place is none. */
    private fun point(x: Int, y: Int) {
        val across = GetSystemMetrics(SM_CXSCREEN)
        val down = GetSystemMetrics(SM_CYSCREEN)
        val toX = (x.coerceIn(0, across - 1) * 65536L + across / 2) / across
        val toY = (y.coerceIn(0, down - 1) * 65536L + down / 2) / down
        mouse_event((MOUSEEVENTF_MOVE or MOUSEEVENTF_ABSOLUTE).convert(), toX.toUInt(), toY.toUInt(), 0u, 0u)
    }

    /** The pointer at rest there: under Wine an earlier place of a drag may come back once. */
    private suspend fun rest(x: Int, y: Int) {
        repeat(10) {
            point(x, y)
            delay(150)
            val at = TestMouse.pointer()
            if (abs(at.x - x) <= 1 && abs(at.y - y) <= 1) return
        }
        error("the pointer is at ${TestMouse.pointer()}, not at $x, $y")
    }

    private suspend fun drag(fromX: Int, fromY: Int, toX: Int, toY: Int) {
        rest(fromX, fromY)
        TestMouse.left(true)
        delay(150)
        for (step in 1..30) {
            point(fromX + (toX - fromX) * step / 30, fromY + (toY - fromY) * step / 30)
            delay(16)
        }
        // A snap is offered once the pointer rests at the screen's edge.
        delay(700)
        TestMouse.left(false)
    }

    private suspend fun doubleClick(x: Int, y: Int) {
        rest(x, y)
        repeat(2) {
            TestMouse.left(true)
            delay(40)
            TestMouse.left(false)
            delay(60)
        }
    }

    /** A point on the bar's empty part, between its menu and its search box: with so short a name also where the window fills half the screen. */
    private fun bar(): Pair<Int, Int> = content().let { it.left + px(120) to it.top + px(20) }

    /** What the screen shows on a grid over the content below its bar, a place in from each side: all of it the content's own colour, else where not. */
    private fun unpainted(): List<String> {
        val area = content()
        val screen = GetDC(null)
        try {
            val top = area.top + px(60)
            return (0..8).flatMap { across ->
                (0..6).mapNotNull { down ->
                    val x = area.left + 6 + (area.width - 13) * across / 8
                    val y = top + (area.bottom - 7 - top) * down / 6
                    GetPixel(screen, x, y).takeIf { it != GROUND_ON_SCREEN }?.let { "$x,$y #${it.toString(16)}" }
                }
            }
        } finally {
            ReleaseDC(null, screen)
        }
    }

    private suspend fun assertPainted(state: String) {
        // A frame or two may still come after the size.
        withTimeoutOrNull(3_000) { while (unpainted().isNotEmpty()) delay(50) }
        unpainted().let { assertTrue(it.isEmpty(), "$state, not painted in ${it.size} of 63 places of ${content()}: ${it.take(12)}") }
    }

    private suspend fun paintsAtEverySize() {
        assertPainted("as it opened")
        repeat(2) {
            bar().let { (x, y) -> doubleClick(x, y) }
            waitFor("maximised") { maximised() }
            settled()
            assertPainted("maximised")
            delay(600)
            bar().let { (x, y) -> doubleClick(x, y) }
            waitFor("back") { !maximised() }
            settled()
            assertPainted("put back")
            delay(600)
        }
    }

    @Test
    fun itIsPaintedAtEverySizeByTheProcessor() = run { paintsAtEverySize() }

    private fun run(ownCaption: Boolean = true, test: suspend () -> Unit) {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        runWindow("Browser", DpSize(800.dp, 400.dp), null, ownCaption = ownCaption) { window ->
            EditorTheme {
                Column(Modifier.fillMaxSize().background(Color(0xFF1E1E24))) {
                    StartTitleBar("E", rememberStartBar(), Keymap(Command.STANDARD), menu = { emptyList() }, onClose = window.quit, controls = window.controls, startTab = false)
                    Box(Modifier.fillMaxSize())
                }
            }
            LaunchedEffect(Unit) {
                hwnd = checkNotNull(NativeDesktop.mainParent().toCPointer())
                CoroutineScope(Dispatchers.Default).launch {
                    try {
                        waitFor("shown") { IsWindowVisible(hwnd) != 0 }
                        // A program's first window takes its time to its first frames.
                        delay(1_500)
                        SetWindowPos(hwnd, HWND_TOPMOST, px(150), px(120), 0, 0, SWP_NOSIZE.convert())
                        settled()
                        test()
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
        assertTrue(done, "the test ran to its end")
    }

    /** The content fills what the taskbar leaves of the screen, its bar whole at the top. */
    private fun assertFills() = assertTrue(content().near(work(), 1), "maximised, the content is ${content()} on ${work()}")

    @Test
    fun aDragMovesItAndADoubleClickAfterItMaximisesIt() = run {
        val from = settled()
        bar().let { (x, y) -> drag(x, y, x + px(120), y + px(80)) }
        val moved = settled()
        assertEquals(from.width to from.height, moved.width to moved.height)
        assertTrue(abs(moved.left - from.left - px(120)) < px(30) && abs(moved.top - from.top - px(80)) < px(30), "moved from $from to $moved")
        bar().let { (x, y) -> doubleClick(x, y) }
        waitFor("maximised by the first double click after a drag") { maximised() }
        settled()
        assertFills()
        delay(600)
        bar().let { (x, y) -> doubleClick(x, y) }
        waitFor("back by another") { !maximised() }
        assertEquals(moved, settled())
        assertEquals(content().top, whole().top, "its caption is still off")
    }

    @Test
    fun itsTopEdgeAndCornerResizeIt() = run {
        val from = settled()
        drag(from.left + from.width / 2, from.top + 1, from.left + from.width / 2, from.top + 1 - px(60))
        val taller = settled()
        assertTrue(abs(from.top - taller.top - px(60)) <= 3 && taller.bottom == from.bottom && taller.width == from.width, "by the top edge from $from to $taller")
        val left = content().left
        drag(left + 2, taller.top + 1, left + 2 + px(50), taller.top + 1 + px(40))
        val smaller = settled()
        assertTrue(abs(smaller.top - taller.top - px(40)) <= 3 && abs(smaller.left - taller.left - px(50)) <= 3, "by its corner from $taller to $smaller")
        assertTrue(smaller.bottom == taller.bottom && smaller.right == taller.right, "by its corner from $taller to $smaller")
        assertEquals(content().top, whole().top, "its caption is still off")
    }

    /** What the system makes of a window whose bar is dragged to the screen's top, then to its left side, and pulled away from each. */
    private suspend fun snaps(): List<Pair<String, Area>> {
        val told = ArrayList<Pair<String, Area>>()
        fun tell(what: String, at: Area) { told += "$what${if (maximised()) ", maximised" else ""}" to at }
        bar().let { (x, y) -> drag(x, y, x, 0) }
        tell("dropped at the top", settled())
        bar().let { (x, _) -> drag(x, content().top + px(20), x + px(40), px(220)) }
        tell("pulled off the top", settled())
        bar().let { (x, y) -> drag(x, y, 0, px(300)) }
        tell("dropped at the left", settled())
        bar().let { (x, y) -> drag(x, y, x + px(200), y + px(150)) }
        tell("pulled off the left", settled())
        return told
    }

    @Test
    fun itSnapsAsAWindowWithTheSystemsCaptionDoes() {
        setting(SPI_SETWINARRANGING, 1)
        lateinit var plain: List<Pair<String, Area>>
        lateinit var own: List<Pair<String, Area>>
        // The system's caption is above the content: the plain window's is pressed there.
        run(ownCaption = false) { plain = plainSnaps() }
        run { own = snaps().also { assertEquals(content().top, whole().top, "its caption is still off") } }
        if (!mayOpenWindows()) return
        println("snapped, the system's caption: $plain")
        println("snapped, the program's bar: $own")
        if ("maximised" !in plain[0].first) return println("skipped: this Windows snaps no window")
        assertEquals(plain.map { it.first }, own.map { it.first })
        // Within its frame: the plain window's top one is part of its caption.
        assertTrue(plain[0].second.near(own[0].second, px(10)), "at the top $own, not as $plain")
        assertTrue(plain[2].second.near(own[2].second, px(10)), "at the left $own, not as $plain")
        assertEquals(own[1].second.width to own[1].second.height, own[3].second.width to own[3].second.height, "its usual size again, each time: $own")
    }

    /** As [snaps], by the system's caption, above the content. */
    private suspend fun plainSnaps(): List<Pair<String, Area>> {
        val told = ArrayList<Pair<String, Area>>()
        fun tell(what: String, at: Area) { told += "$what${if (maximised()) ", maximised" else ""}" to at }
        fun caption() = content().let { it.left + px(250) to (it.top - px(12)).coerceAtLeast(1) }
        caption().let { (x, y) -> drag(x, y, x, 0) }
        tell("dropped at the top", settled())
        caption().let { (x, y) -> drag(x, y, x + px(40), px(220)) }
        tell("pulled off the top", settled())
        caption().let { (x, y) -> drag(x, y, 0, px(300)) }
        tell("dropped at the left", settled())
        caption().let { (x, y) -> drag(x, y, x + px(200), y + px(150)) }
        tell("pulled off the left", settled())
        return told
    }

    private fun setting(which: Int, to: Int) = memScoped {
        if (!mayOpenWindows()) return@memScoped
        SystemParametersInfoW(which.convert(), to.convert(), null, 0u)
    }

    /**
     * The scale of the display under it changes while it is open: the system tells the window the same as when it comes to a screen with another
     * scale, of which a machine with one display has none.
     */
    @Test
    fun itFollowsAnotherScale() {
        val script = getenv("TOOLKIT_SCALING_SCRIPT")?.toKString() ?: return println("skipped: no script to change the display's scale")
        var usual = 0
        fun scale(percent: Int) = assertEquals(0, system("pwsh -File \"$script\" -Percent $percent"), "the display's scale is $percent %")
        try {
            run {
                val before = content()
                val dpi = Win32TitleBar.dpi(hwnd)
                usual = dpi * 100 / 96
                val percent = if (dpi == 96) 150 else 100
                scale(percent)
                waitFor("told of the scale") { Win32TitleBar.dpi(hwnd) == percent * 96 / 100 }
                settled()
                val after = content()
                assertTrue(abs(after.width - before.width * percent * 96 / 100 / dpi) <= 2 && abs(after.height - before.height * percent * 96 / 100 / dpi) <= 2, "from $before at $dpi to $after at $percent %")
                assertEquals(after.top, whole().top, "its caption is still off")
                // Its bar and its edge are where the new scale has them.
                val from = whole()
                bar().let { (x, y) -> drag(x, y, x + px(60), y + px(40)) }
                val moved = settled()
                assertTrue(abs(moved.left - from.left - px(60)) < px(30) && abs(moved.top - from.top - px(40)) < px(30), "moved from $from to $moved")
                // The deepest pixel the edge has at this scale.
                val depth = (4 * Win32TitleBar.dpi(hwnd) + 48) / 96 - 1
                drag(moved.left + moved.width / 2, moved.top + depth, moved.left + moved.width / 2, moved.top + depth - px(40))
                val taller = settled()
                assertTrue(abs(moved.top - taller.top - px(40)) <= 3 && taller.bottom == moved.bottom, "by the top edge from $moved to $taller")
                bar().let { (x, y) -> doubleClick(x, y) }
                waitFor("maximised") { maximised() }
                settled()
                assertFills()
            }
        } finally {
            if (usual != 0) scale(usual)
        }
    }

    /** Last here: once a test has asked for OpenGL, it draws every window of the process. */
    @Test
    fun itIsPaintedAtEverySizeByOpenGl() {
        if (mayOpenWindows()) WindowGraphics.need()
        run { paintsAtEverySize() }
    }

    private companion object {
        /** The content's colour as Windows tells a pixel's, blue first. */
        const val GROUND_ON_SCREEN = 0x241E1Eu

        const val SPI_SETWINARRANGING = 0x0083
    }
}
