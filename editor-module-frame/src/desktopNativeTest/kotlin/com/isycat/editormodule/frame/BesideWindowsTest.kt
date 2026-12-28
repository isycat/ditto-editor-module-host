package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.PanelSide
import com.isycat.editormodule.host.Dock
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.LocalTextFocus
import toolkit.ui.LocalWindowPointer
import toolkit.ui.PointerHold
import toolkit.ui.WindowPointer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** What a native program's [EditorWindow] opens beside its window: a panel out of its docks, and a document's tab off its bar. */
class BesideWindowsTest {
    private val LocalWord = compositionLocalOf { "none" }

    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    /** What the panel read as it was composed, and where it lies in its window. */
    private var read = ""
    private var lies = Rect.Zero
    private var pointer: WindowPointer? = null

    /** Whether the panel asks something in a dialog of its own. */
    private var asks by mutableStateOf(false)

    private inner class Tray : EditorExtension {
        override val id = "tray"
        override val name = "Tray"
        override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

        override fun install(host: EditorExtensionHost) {
            host.panel(object : EditorPanel<PanelPlace> {
                override val id = "TRAY"
                override val title = "Tray"
                override val icon = toolkit.ui.Icons.File
                override val side = PanelSide.LEFT

                @Composable
                override fun Content(place: PanelPlace, modifier: Modifier) {
                    val word = LocalWord.current
                    remember(word) { read = word }
                    pointer = LocalWindowPointer.current
                    if (asks) LocalFrameWindows.current.Dialog("Sure?", DpSize(200.dp, 150.dp), Color.Black, resizable = false, onClose = { asks = false }, onPreviewKey = { false }) {
                        Box(it.background(Color.Green))
                    }
                    Box(modifier.onGloballyPositioned { lies = it.boundsInRoot() }.background(Color.Blue))
                }
            })
        }
    }

    private lateinit var state: HostDocuments
    private val docks get() = state.docks
    private val tray get() = docks.panels.single()

    private fun Bitmap.middle() = Color(getColor(width / 2, height * 3 / 4))
    private fun Color.near(other: Color) = abs(red - other.red) + abs(green - other.green) + abs(blue - other.blue) < 0.2f

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) }
            ?: error("no $what in 10 s: ${NativeDialogs.besides.map { it.place() }}, ${state.windows.windows.size} windows, ${docks.detached.size} panels out")
    }

    private fun shows(color: Color) = NativeDialogs.besides.singleOrNull()?.let { runCatching { it.capture() }.getOrNull() }?.middle()?.near(color) == true

    private suspend fun picture(name: String, of: Bitmap) =
        testPlatform().files.write(pictureDirectory().resolve("beside-$name.png"), Image.makeFromBitmap(of).encodeToData(EncodedImageFormat.PNG)!!.bytes)

    private suspend fun notes(vararg names: String) {
        val files = testPlatform().files
        files.makeDirectories(pictureDirectory())
        for (name in names) {
            val note = pictureDirectory().resolve("$name.note")
            files.write(note, "note: eggs milk".encodeToByteArray())
            state.open(note)
            waitFor(name) { state.documents.any { it.file == note } }
        }
    }

    @Composable
    private fun Editor() {
        // Its own run's: on macOS a run's composition lives on after it, and would open the next one's windows a second time.
        val state = remember { this@BesideWindowsTest.state }
        val program = remember { EditorProgram("notes", "Notes", startTab = false, loneTabs = true) { toolkit.ui.Label("Start a note") } }
        CompositionLocalProvider(LocalWord provides "one") {
            EditorTheme {
                val text = checkNotNull(LocalTextFocus.current)
                val keys = remember { InputRouter(state, text) {} }
                EditorWindow(state, program, LocalFrameWindows.current, keys, composeKeys = true, search = {}, searching = false, onSearched = {})
            }
        }
    }

    private fun run(before: HostDocuments.() -> Unit = {}, content: @Composable (OwnWindow) -> Unit = { Editor() }, top: Int = 60, test: suspend (OwnWindow) -> Unit) {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        state = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule(), Tray())), Log(), dialogs, CoroutineScope(NativeDesktop.mainThread), platform = testPlatform())
        state.before()
        runWindow("Program", DpSize(700.dp, 500.dp), null, place = WindowPlace(60, top, 700, 500)) { window ->
            content(window)
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        waitFor("first frame") { runCatching { NativeDesktop.captureWindow() }.isSuccess }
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
        assertTrue(done, "the test ran to its end")
    }

    @Test
    fun aPanelOutOfItsDockHasAWindowUntilThatCloses() = run {
        waitFor("the panel in its dock") { read == "one" }
        read = ""
        docks.detach(tray)
        waitFor("its window") { shows(Color.Blue) }
        picture("panel", pictured { NativeDialogs.besides.single().capture() })
        picture("main", pictured { NativeDesktop.captureWindow() })
        assertEquals("one", read, "composed with what the program provides")
        // A view in it holds the mouse pointer there.
        val own = checkNotNull(systemPointer.contentOnScreen(NativeDialogs.besides.single().parent))
        assertEquals(own, pointer?.contentOnScreen())
        var hold: PointerHold? = null
        waitFor("the pointer held in it") { hold = pointer?.hold(null, {}) { _, _ -> }; hold != null }
        val held = TestMouse.pointer()
        hold?.letGo()
        assertTrue(held.x in own.left..own.right && held.y in own.top..own.bottom, "$held in $own")
        // What it asks is over it, and goes with it.
        asks = true
        waitFor("its question") { NativeDialogs.windows.size == 1 }
        val over = assertNotNull(NativeDialogs.besides.single().place())
        val question = assertNotNull(NativeDialogs.windows.single().place())
        assertTrue(abs(2 * question.x + question.width - 2 * over.x - over.width) <= 4, "$question in the middle of $over")
        docks.attach(tray)
        waitFor("its closing") { NativeDialogs.besides.isEmpty() }
        assertEquals(Dock.LEFT, docks.dockOf(tray))
        // Docked again, it asks from the main window.
        waitFor("its question there") { NativeDialogs.windows.size == 1 }
        asks = false
        waitFor("the question's closing") { NativeDialogs.windows.isEmpty() }
    }

    @Test
    fun aPanelsWindowOpensWhereItStoodTheRunBefore() {
        val stood = com.isycat.editormodule.host.FloatingPlace(220, 140, 480, 360)
        var kept = ""
        fun near(at: WindowPlace?) = at != null && abs(at.x - stood.x) <= 2 && abs(at.y - stood.y) <= 2 && abs(at.width - stood.width) <= 2 && abs(at.height - stood.height) <= 2
        run({
            docks.detach(tray)
            docks.places[tray] = stood
        }) {
            waitFor("its window") { shows(Color.Blue) }
            waitFor("its place") { near(NativeDialogs.besides.single().place()) }
            docks.places.clear()
            kept = docks.save()
        }
        run({ docks.load(kept) }) {
            waitFor("its window again") { shows(Color.Blue) }
            waitFor("its place again") { near(NativeDialogs.besides.single().place()) }
            // One that stood on a screen no longer there is on this one.
            docks.attach(tray)
            waitFor("its closing") { NativeDialogs.besides.isEmpty() }
            docks.places[tray] = stood.copy(x = 30_000)
            docks.detach(tray)
            waitFor("its window once more") { shows(Color.Blue) }
            val at = assertNotNull(NativeDialogs.besides.single().place())
            assertTrue(at.x < 10_000, "in sight: $at")
        }
    }

    @Test
    fun aMaximisedPanelsWindowIsKeptSo() {
        val stood = com.isycat.editormodule.host.FloatingPlace(220, 140, 480, 360, maximised = true)
        run({
            docks.detach(tray)
            docks.places[tray] = stood
        }) {
            waitFor("its window") { shows(Color.Blue) }
            if (!maximises()) return@run println("not tested: nothing here maximises a window")
            waitFor("its maximising") { NativeDialogs.besides.single().place()?.maximised == true }
            val widths = ArrayList<Int>()
            repeat(3) {
                widths += pictured { NativeDialogs.besides.single().capture() }.width
                delay(200)
            }
            val at = assertNotNull(NativeDialogs.besides.single().place())
            assertTrue(widths.last() > stood.width * 3 / 2, "as wide as the screen: $widths at $at")
            assertTrue(abs(at.width - stood.width) <= 2 && abs(at.x - stood.x) <= 2, "it goes back to where it was: $at")
        }
    }

    @Test
    fun aTabsWindowIsTheOneInUseUntilItCloses() = run {
        notes("Shopping", "Work")
        val work = checkNotNull(state.front)
        state.tearOff(work, IntOffset(300, 150))
        waitFor("its window") { NativeDialogs.besides.size == 1 }
        val torn = state.windows.windows.single()
        delay(300)
        // X11 has no picture of a window that is not whole on the screen.
        runCatching { NativeDialogs.besides.single().capture() }.getOrNull()?.let { picture("tab", it) }
        assertSame(torn, state.active)
        assertEquals(listOf(work), state.documentsIn(torn))
        assertEquals(1, state.documentsIn(null).size)
        val at = assertNotNull(NativeDialogs.besides.single().place())
        assertTrue(at.x >= 0 && at.y >= 0, "in sight: $at")
        assertTrue(300 in at.x..at.x + at.width && 150 in at.y..at.y + at.height, "its tab is where the pointer let go: $at")
        if (maximises()) {
            NativeDesktop.raiseWindow()
            waitFor("the main window's being in use") { state.active == null }
            NativeDialogs.besides.single().raise()
            waitFor("its being in use") { state.active === torn }
        }
        // A dialog over it takes the input of every window, and gives it back.
        asks = true
        waitFor("the dialog") { NativeDialogs.windows.size == 1 }
        asks = false
        waitFor("its closing") { NativeDialogs.windows.isEmpty() }
        state.closeWindow(torn)
        waitFor("its closing") { NativeDialogs.besides.isEmpty() }
        assertEquals(2, state.documentsIn(null).size)
        assertSame(work, state.frontOf(null))
    }

    @Test
    fun aTabLetGoAtAnEdgeOpensItsWindowInSight() {
        val screen = Bounds(0, 30, 1600, 970)
        fun opens(x: Int, y: Int, width: Int = 1200, on: Bounds = screen) =
            BesideLook("Work", DpSize(width.dp, 800.dp), null, null, IntOffset(x, y), IntOffset(TORN_GRIP_X, TORN_GRIP_Y), true, Color.Black, Color.White, Color.Gray)
                .bounds(1f, emptyList()) { on }
        assertEquals(Bounds(300 - TORN_GRIP_X, 150 - TORN_GRIP_Y, 1200, 800), opens(300, 150))
        assertEquals(Bounds(0, 130, 1200, 800), opens(60, 150))
        assertEquals(Bounds(400, 200, 1200, 800), opens(1590, 990))
        // On a second screen beside it, and one larger than its screen.
        assertEquals(Bounds(1600, 0, 1200, 800), opens(1610, 5, on = Bounds(1600, 0, 1920, 1080)))
        assertEquals(Bounds(0, 30, 1600, 800), opens(800, 40, width = 2000))
    }

    @Test
    fun aProgramFindsItsOtherWindowsAndTheirPictures() = run { window ->
        assertTrue(window.others().isEmpty())
        notes("Shopping", "Work")
        docks.detach(tray)
        waitFor("the panel's window") { shows(Color.Blue) }
        state.tearOff(checkNotNull(state.front), null)
        waitFor("the tabs' window") { window.others().size == 2 }
        delay(300)
        // Under the other one until then.
        window.others().first().raise()
        waitFor("the panel's own picture") { window.others().first().capture().middle().near(Color.Blue) }
        asks = true
        waitFor("all three") { window.others().size == 3 }
        val (panels, tabs, dialog) = window.others()
        assertEquals("Tray", panels.title)
        assertSame(tray, panels.shows)
        assertSame(state.windows.windows.single(), tabs.shows)
        assertNull(dialog.shows)
        assertEquals(NativeDialogs.besides.first().place(), panels.place())
        asks = false
        docks.attach(tray)
        waitFor("their closing") { window.others().map { it.shows } == listOf(tabs.shows) }
        assertNull(panels.place())
        assertTrue(runCatching { panels.capture() }.isFailure, "no picture of a closed one")
    }

    @Test
    fun theyCloseWithTheProgram() = run {
        notes("Shopping")
        state.tearOff(checkNotNull(state.front), null)
        docks.detach(tray)
        waitFor("both") { NativeDialogs.besides.size == 2 }
        // The window closes with them open; runWindow returns once none is left.
    }

    @Test
    fun theyWaitUntilTheirContentIsSeen() {
        var ahead by mutableStateOf<NextWindow?>(null)
        run({ docks.detach(tray) }, content = { Box(Modifier.fillMaxSize().background(Color.Red)) }) { window ->
            ahead = window.prepare("Editor", DpSize(700.dp, 500.dp)) { Editor() }
            delay(700)
            assertTrue(NativeDialogs.besides.isEmpty(), "nothing opens beside what the person sees")
            ahead!!.become()
            waitFor("the panel's window") { shows(Color.Blue) }
        }
    }

    /** The left button held from [from] to [to], as a hand drags. */
    private suspend fun drag(from: IntOffset, to: IntOffset) {
        TestMouse.put(from)
        delay(100)
        TestMouse.left(true)
        try {
            delay(100)
            for (step in 1..10) {
                TestMouse.drag(IntOffset(from.x + (to.x - from.x) * step / 10, from.y + (to.y - from.y) * step / 10))
                delay(20)
            }
            delay(50)
        } finally {
            TestMouse.left(false)
        }
        delay(50)
    }

    /** The place in the main window [x], [y] of its content's own pixels, on the screen. */
    private fun onScreen(x: Float, y: Float): IntOffset = onScreen(NativeDesktop.mainParent(), x, y)

    private fun onScreen(window: Long, x: Float, y: Float): IntOffset {
        val at = checkNotNull(systemPointer.contentOnScreen(window))
        val scale = systemPointer.pixels(window)
        return IntOffset((at.left + x / scale).roundToInt(), (at.top + y / scale).roundToInt())
    }

    @Test
    fun aPanelsTabLetGoOutsideTheWindowFloatsThere() = run {
        waitFor("the panel in its dock") { lies.width > 0 }
        delay(300)
        val scale = systemPointer.pixels(NativeDesktop.mainParent()).toFloat()
        val main = assertNotNull(NativeDesktop.place())
        // As large as it was the last time: whole on a small screen beside the main window, as macOS makes one that is not.
        docks.places[tray] = com.isycat.editormodule.host.FloatingPlace(0, 0, 200, 300)
        val to = IntOffset(main.x + main.width + 90, 200)
        drag(onScreen(lies.left + 40 * scale, lies.top - 12 * scale), to)
        waitFor("its window") { shows(Color.Blue) }
        val at = assertNotNull(NativeDialogs.besides.single().place())
        assertEquals(IntSize(200, 300), IntSize(at.width, at.height))
        assertTrue(to.x - at.x in 40..200 && to.y - at.y in 5..60, "the pointer has its title bar: $at at $to")
        // Resting where it was let go, it opens nothing: on macOS a window's green button opens a menu, which holds the whole program.
        delay(2_500)
    }

    @Test
    fun aDocumentsTabGoesToAWindowOfItsOwnAndBack() = run { own ->
        notes("Shopping", "Work")
        delay(400)
        picture("bar", pictured { NativeDesktop.captureWindow() })
        val shopping = state.documents.first()
        val main = assertNotNull(NativeDesktop.place())
        val tab = own.texts().first { it.text == "Shopping.note" }.bounds.center.let { onScreen(it.x, it.y) }
        drag(tab, IntOffset(main.x + 200, main.y + main.height + 60))
        waitFor("its window") { NativeDialogs.besides.size == 1 && state.windows.windows.size == 1 }
        assertEquals(listOf(shopping), state.documentsIn(state.windows.windows.single()))
        delay(500)
        // By its tab in that window, onto the main window's bar.
        val window = NativeDialogs.besides.single()
        uncover(window.parent)
        delay(300)
        val its = own.others().single().texts().first { it.text == "Shopping.note" }.bounds.center
        drag(onScreen(window.parent, its.x, its.y), IntOffset(tab.x + 10, tab.y))
        // Let go off the main window's bar, it goes to a window of its own anew.
        waitFor("its closing, let go at ${tab.x + 10}, ${tab.y} with the pointer at ${TestMouse.pointer()}") { NativeDialogs.besides.isEmpty() }
        assertNull(state.windows.windows.firstOrNull())
        assertEquals(2, state.documentsIn(null).size)
        assertSame(shopping, state.frontOf(null))
    }

    @Test
    // Low enough that its bar is well below that of the tab's window, which on a small screen fills that from the top: a
    // tab let go within a bar's height of its own bar stays there.
    fun aStagedHandDragsATabOutAndBack() = run(top = 120) { window ->
        notes("Shopping", "Work")
        waitFor("the tab") { window.texts().any { it.text == "Shopping.note" } }
        val before = TestMouse.pointer()
        val shopping = state.documents.first()
        val bar = window.texts().first { it.text == "Shopping.note" }.bounds.center
        val hand = window.stagedInput()
        val below = Offset(bar.x + 60, window.semanticsOwners.first().rootSemanticsNode.size.height + 80f)
        hand.press(bar)
        for (step in 1..10) hand.move(bar + (below - bar) * (step / 10f)).also { delay(20) }
        hand.release(below)
        waitFor("its window") { window.others().size == 1 && window.others().single().texts().any { it.text == "Shopping.note" } }
        val torn = window.others().single()
        assertEquals(listOf(shopping), state.documentsIn(state.windows.windows.single()))
        waitFor("the window in use") { state.active === state.windows.windows.single() }
        // Pressed in its own window, its button held, it is told of on the main one.
        val its = torn.texts().first { it.text == "Shopping.note" }.bounds.center
        torn.stagedInput().press(its)
        for (step in 1..5) torn.stagedInput().move(its + Offset(0f, step * 20f)).also { delay(20) }
        for (step in 5 downTo 0) hand.move(bar + Offset(20f, step * 20f)).also { delay(20) }
        hand.release(bar + Offset(20f, 0f))
        waitFor("its closing") { window.others().isEmpty() }
        assertEquals(2, state.documentsIn(null).size)
        assertSame(shopping, state.frontOf(null))
        assertEquals(before, TestMouse.pointer(), "the system's pointer")
    }

    /** Windows alone has the caption off a window of tabs: elsewhere the X is the system's own. */
    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    @Test
    fun theXInItsOwnTitleBarClosesThatWindowAlone() = run { window ->
        if (Platform.osFamily != OsFamily.WINDOWS) return@run
        notes("Shopping", "Work")
        val shopping = state.documents.first()
        state.tearOff(shopping, null)
        waitFor("its window") { window.others().singleOrNull()?.texts()?.any { it.text == "Shopping.note" } == true }
        delay(300)
        val torn = window.others().single()
        torn.stagedInput().click(Offset(torn.semanticsOwners.first().rootSemanticsNode.size.width - 15f, 12f))
        waitFor("its closing") { window.others().isEmpty() }
        assertEquals(2, state.documentsIn(null).size)
        assertSame(shopping, state.frontOf(null))
        delay(300)
        assertTrue(window.texts().any { it.text == "Work.note" }, "the program's window stays")
    }

    @Test
    fun aWindowUnderADialogHasAWholePicture() = run { window ->
        notes("Shopping")
        waitFor("the note") { window.texts().any { it.text == "note: eggs milk" } }
        delay(300)
        // The tray's, blue, under the dialog.
        fun Bitmap.tray() = Color(getColor(width / 4, height * 3 / 4))
        assertTrue(window.capture().tray().near(Color.Blue), "the tray in sight")
        asks = true
        waitFor("the dialog") { window.others().size == 1 }
        delay(300)
        val under = window.capture()
        val over = window.others().single().capture()
        picture("under-dialog", under)
        picture("dialog", over)
        assertTrue(under.tray().near(Color.Blue), "the tray under the dialog, not ${under.tray()}")
        assertTrue(over.middle().near(Color.Green), "the dialog's own picture")
        delay(300)
        assertTrue(window.capture().tray().near(Color.Blue), "again")
    }

    @Test
    fun theKeyboardShortcutsShowInTheWindowThemselves() = run { window ->
        notes("Shopping")
        waitFor("the note") { window.texts().any { it.text == "note: eggs milk" } }
        delay(300)
        val hand = window.stagedInput()
        hand.key(Key.F1, true)
        hand.key(Key.F1, false)
        waitFor("the shortcuts") { window.texts().any { it.text == "Select all" } }
        delay(300)
        picture("shortcuts", window.capture())
        assertTrue(window.others().isEmpty(), "no window of their own")
        hand.key(Key.Escape, true)
        hand.key(Key.Escape, false)
        waitFor("their closing") { !state.shortcutsOpen && window.texts().none { it.text == "Select all" } }
    }
}
