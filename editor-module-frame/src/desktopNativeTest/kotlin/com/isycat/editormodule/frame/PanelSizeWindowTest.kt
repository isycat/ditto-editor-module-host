package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.compose.ditto.PanelSpec
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.ui.LocalWindowPointer
import toolkit.ui.TextFocus
import toolkit.ui.WindowPointer
import kotlin.math.abs
import kotlin.native.Platform
import kotlin.native.OsFamily
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The panels over a document sized by their edges with the system's own mouse, in a native program's window: pressed on
 * the line itself, 3 pixels outside it and 3 within, with the pointer's arrows over it, and kept for the next start
 * (EDITOR-ALIGN-39).
 */
class PanelSizeWindowTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private var places by mutableStateOf(PanelPlaces(listOf("a"), emptyList()))
    private var inside: Rect? = null
    private var density = 1f
    private lateinit var pointer: WindowPointer

    private inner class Sheet(state: HostDocuments) : EditorDocument by NoteModule.Note(state.documentContext, FilePath.of("/tmp/sheet.note"), "", false) {
        override val editor: String get() = "sheet"

        @Composable
        override fun Content(modifier: Modifier) = Box(modifier.background(GROUND)) {
            density = LocalDensity.current.density
            key(places) {
                PanelArea(places, listOf(PanelSpec("a", "Panel") { Box(Modifier.fillMaxWidth().height(60.dp).onGloballyPositioned { inside = it.boundsInWindow() }) }), Modifier.fillMaxSize())
            }
        }
    }

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(5_000) { while (!ready()) delay(10) } ?: error("no $what in 5 s: content at $inside, pointer ${TestMouse.pointer()} ${TestMouse.sizes()} in ${pointer.contentOnScreen()}, ${places.saved}")
    }

    /** The arrows that should have shown and did not: told at the end, so that one run tells of the sizes too. */
    private val unseen = mutableListOf<String>()

    private suspend fun arrows(wanted: PointerSizes, what: String) {
        withTimeoutOrNull(1_000) { while (TestMouse.sizes().let { it != null && it != wanted }) delay(10) } ?: unseen.add(what)
    }

    private suspend fun to(x: Int, y: Int, held: Boolean = false) {
        val corner = checkNotNull(pointer.contentOnScreen()).topLeft
        IntOffset(corner.x + x, corner.y + y).let { if (held) TestMouse.drag(it) else TestMouse.put(it) }
        delay(30)
    }

    /** Pressed at [x], [y] and moved, with [wanted] shown all along where that is given. */
    private suspend fun drag(x: Int, y: Int, dx: Int, dy: Int, wanted: PointerSizes? = null, what: String = "") {
        TestMouse.left(true)
        delay(30)
        for (step in 1..4) {
            to(x + dx * step / 4, y + dy * step / 4, held = true)
            if (wanted != null) arrows(wanted, "arrows while dragged, step $step, $what")
        }
        TestMouse.left(false)
        delay(30)
    }

    /** The panel as it is drawn: its sides by what it holds, 12 from each, and its foot in the window's picture; null for that where the system gives no picture. */
    private fun left() = (inside!!.left - 12 * density).toInt()
    private fun right() = (inside!!.right + 12 * density).toInt()
    private fun drawnFoot(): Int? {
        val picture = NativeDesktop.captureWindow()
        val x = inside!!.center.x.toInt()
        // Without green, which the light of an edge under the pointer has.
        fun ground(y: Int) = picture.getColor(x, y).let { (it shr 16 and 0xFF) > 0x90 && (it shr 8 and 0xFF) < 0x40 && (it and 0xFF) > 0x90 }
        if (!ground(picture.height - 40)) return null
        // A Mac's picture has the title bar over the content.
        val over = if (mac) picture.height - checkNotNull(pointer.contentOnScreen()).height else 0
        return (inside!!.top.toInt() + over until picture.height).first(::ground) - over
    }

    /** Runs a window with one document, whose panels are kept in [directory], through [steps]. */
    private fun shown(directory: FilePath, steps: suspend (OwnWindow) -> Unit) {
        var failure: Throwable? = null
        var done = false
        val state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), Preferences(directory), platform = testPlatform())
        state.show(Sheet(state))
        val keys = InputRouter(state, TextFocus()) {}
        runWindow("Panels", DpSize(900.dp, 500.dp), null) { window ->
            pointer = checkNotNull(LocalWindowPointer.current)
            EditorWindow(state, EditorProgram("notes", "Notes") {}, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {})
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        waitFor("panel") { inside != null && runCatching { NativeDesktop.captureWindow() }.isSuccess && pointer.contentOnScreen() != null }
                        TestMouse.overOthers(checkNotNull(pointer.contentOnScreen()).center)?.let { println("over the test's window: $it") }
                        delay(500)
                        steps(window)
                        done = true
                    } catch (thrown: Throwable) {
                        failure = thrown
                    } finally {
                        TestMouse.left(false)
                        endWindow(window.quit)
                    }
                }
            }
        }
        failure?.let { throw it }
        assertTrue(done, "the test ran to its end")
    }

    @Test
    fun everyEdgeIsTakenOnItsLineAndBesideIt() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        shown(Disk.temporaryDirectory("panel-sizes")) {
            for ((where, saved) in listOf("left" to "Left|||false||a|a", "right" to "Right|||false||a|a", "floating" to "Left|300|60|false||a|a")) for (off in listOf(0, 3, -3)) {
                val said = "$where, pressed $off from the line, at $density"
                inside = null
                places = PanelPlaces(listOf("a"), emptyList(), saved)
                waitFor("the $where panel") { inside != null }
                delay(100)
                // The line of the free edge is the first column of pixels outside the panel.
                val sign = if (where == "right") -1 else 1
                val x = if (sign > 0) right() + off else left() - 1 - off
                val y = inside!!.center.y.toInt()
                val wide = right() - left()
                val by = (40 * density).toInt()
                to(x, y)
                arrows(PointerSizes.ACROSS, "sideways arrows, $said")
                drag(x, y, by * sign, 0)
                waitFor("wider panel, $said") { abs(right() - left() - wide - by) <= 2 }

                val foot = drawnFoot() ?: (inside!!.bottom + 12 * density).toInt()
                val middle = inside!!.center.x.toInt()
                to(middle, foot + off)
                arrows(PointerSizes.UP_DOWN, "up and down arrows, $said")
                drag(middle, foot + off, 0, by)
                waitFor("higher panel, $said") { drawnFoot().let { if (it == null) height() != null else abs(it - foot - by) <= 2 } }
                // Its edge is where it is drawn now: taken there again.
                to(middle, foot + by + off)
                arrows(PointerSizes.UP_DOWN, "arrows on the new edge, $said")
                val before = height()!!
                drag(middle, foot + by + off, 0, by)
                waitFor("panel higher again, $said") { abs(height()!! - before - 40) <= 2 }
                println("$said: ok, foot drawn ${drawnFoot()}, sizes ${places.width(Edge.Left)} ${places.width(Edge.Right)} ${height()}")
            }
            assertEquals(emptyList(), unseen)
        }
    }

    /** Beside the heading, which has the hand, and far past the widest and the narrowest a panel gets, where the edge stays behind. */
    @Test
    fun arrowsStayThroughTheWholeDrag() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        shown(Disk.temporaryDirectory("panel-arrows")) {
            for (start in listOf(220, 288, 500)) for ((what, down) in listOf("beside the heading" to -20, "below it" to 20)) for (by in listOf(380, -380)) {
                val said = "$what, from $start by $by, at $density"
                inside = null
                places = PanelPlaces(listOf("a"), emptyList(), "width|Left|$start.0\nLeft|||false||a|a")
                waitFor("the panel, $said") { inside != null }
                delay(100)
                val x = right() + 3
                val y = (inside!!.top + down * density).toInt()
                to(x, y)
                arrows(PointerSizes.ACROSS, "sideways arrows, $said")
                // Within the window: outside it the system has its own pointer.
                val room = checkNotNull(pointer.contentOnScreen()).width - 10 - x
                drag(x, y, (by * density).toInt().coerceIn(20 - x, room), 0, PointerSizes.ACROSS, said)
                val wanted = if (by > 0) 560f else 220f
                waitFor("panel at its limit, $said") { abs(places.width(Edge.Left).value - wanted) < 1 }
                println("$said: ok")
            }
            assertEquals(emptyList(), unseen)
        }
    }

    @Test
    fun sizesAreThereAgainAtTheNextStart() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        val directory = Disk.temporaryDirectory("panel-sizes-kept")
        shown(directory) {
            val x = right()
            val y = inside!!.center.y.toInt()
            to(x, y)
            drag(x, y, (40 * density).toInt(), 0)
            waitFor("wider column") { places.width(Edge.Left) > 320.dp }
            // Kept once the drag rests; other systems' windows put what they show away as they end, which keeps it at once.
            if (mac) delay(1_000)
        }
        places = PanelPlaces(listOf("a"), emptyList())
        inside = null
        shown(directory) { assertEquals(328f, places.width(Edge.Left).value, 1.5f) }
    }

    /** The height the panel was dragged to, of its line in [PanelPlaces.saved]. */
    private fun height(): Float? = places.saved.lines().map { it.split('|') }.first { it.size == 7 }[4].toFloatOrNull()

    private companion object {
        @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
        val mac = Platform.osFamily == OsFamily.MACOSX

        val GROUND = Color(0xFFFF00FF)
    }
}
