@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.ui.FileDialogs
import toolkit.ui.FilePicker
import toolkit.ui.FilesInWindow
import toolkit.ui.LocalFileDialogs
import toolkit.ui.FrontFileDialogs
import toolkit.ui.SystemFileDialogs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** Whether a test may open windows here: where nobody sits at the screen (TOOLKIT_PRIVATE_DISPLAY), and on Linux, whose build has a display of its own. */
internal expect fun mayOpenWindows(): Boolean

/** Ends the run of the window, and lets the tests go on: on macOS quitting would end their process. */
internal expect fun endWindow(quit: () -> Unit)

/**
 * What [take] makes of a window's picture. macOS' window server now and then has none for a moment of a window that
 * shows, on a busy machine: asked again until it has.
 */
internal suspend fun <T> pictured(take: () -> T): T {
    val asked = TimeSource.Monotonic.markNow()
    while (true) {
        val taken = runCatching(take)
        if (taken.exceptionOrNull() !is IllegalStateException || asked.elapsedNow() > 2.seconds) return taken.getOrThrow()
        delay(20)
    }
}

/** One window that becomes another ([OwnWindow.become]), as the system has it. */
class WindowBecomesTest {
    private val events = ArrayList<String>()

    /** Where each content was told it stands, as it was first composed. */
    private val coming = HashMap<String, WindowPlace?>()

    /** The file dialogs each content is given. */
    private val dialogs = HashMap<String, FileDialogs>()

    /** A content all of [color], saying when it comes and goes and each size it is laid out at. */
    @Composable
    private fun Plain(name: String, color: Color, sizes: MutableList<IntSize> = ArrayList()) {
        remember { events += "$name made" }
        dialogs[name] = LocalFileDialogs.current
        DisposableEffect(Unit) { onDispose { events += "$name gone" } }
        Box(Modifier.fillMaxSize().background(color).onSizeChanged { sizes += it })
    }

    private fun seen(): Pair<Color, IntSize> {
        val picture = NativeDesktop.captureWindow()
        return picture.middle() to IntSize(picture.width, picture.height)
    }

    /** Its colour in the middle, below a caption it may have. */
    private fun org.jetbrains.skia.Bitmap.middle() = Color(getColor(width / 2, height * 3 / 4))

    private fun Color.near(other: Color) = kotlin.math.abs(red - other.red) + kotlin.math.abs(green - other.green) + kotlin.math.abs(blue - other.blue) < 0.2f

    private fun IntSize.near(other: IntSize) = kotlin.math.abs(width - other.width) <= 12 && kotlin.math.abs(height - other.height) <= 12

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!pictured(ready)) delay(5) } ?: error("no $what in 10 s; $events, at ${NativeDesktop.place()}, showing ${runCatching { seen() }}")
    }

    private fun run(files: FilesInWindow? = null, place: WindowPlace? = null, sizes: MutableList<IntSize> = ArrayList(), test: suspend (OwnWindow) -> Unit) {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        runWindow("Browser", DpSize(400.dp, 300.dp), null, place = place, files = files) { window ->
            Plain("browser", Color.Red, sizes)
            // Outlives this content, as a test of its going does.
            remember {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        // A window opened just now may have no picture yet (macOS).
                        waitFor("first frame") { runCatching { seen() }.getOrNull()?.first?.near(Color.Red) == true }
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

    /** [window] becomes a content of [color]: its own window, once that is what it shows. */
    private suspend fun become(window: OwnWindow, name: String, color: Color, size: DpSize, place: WindowPlace? = null, ownCaption: Boolean = false, sizes: MutableList<IntSize> = ArrayList()): OwnWindow {
        val given = CompletableDeferred<OwnWindow>()
        val asked = TimeSource.Monotonic.markNow()
        window.become(name, size, place, ownCaption) { own ->
            remember { coming += name to own.place() }
            Plain(name, color, sizes)
            LaunchedEffect(Unit) { given.complete(own) }
        }
        val own = withTimeout(10_000) { given.await() }
        waitFor("$name alone") { events.any { it.endsWith("gone") && events.indexOf(it) > events.indexOf("$name made") } }
        println("$name after ${asked.elapsedNow()}")
        waitFor("$name's frame") { seen().first.near(color) }
        return own
    }

    @Test
    fun aWindowBecomesAnotherOfItsOwnSize() = run { window ->
        val sizes = ArrayList<IntSize>()
        become(window, "editor", Color.Blue, DpSize(800.dp, 500.dp), sizes = sizes)
        assertEquals(listOf("browser made", "editor made", "browser gone"), events, "the new content is made once, before the old one goes")
        val scale = sizes.last().width / 800f
        assertEquals(IntSize((800 * scale).toInt(), (500 * scale).toInt()), sizes.last(), "its content's size")
        assertEquals(1, sizes.size, "laid out at its size alone: $sizes")
    }

    @Test
    fun aContentComposedAheadIsTheOneShown() = run { window ->
        val sizes = ArrayList<IntSize>()
        var own: OwnWindow? = null
        val next = window.prepare("Editor", DpSize(800.dp, 500.dp)) { given ->
            own = given
            Plain("editor", Color.Blue, sizes)
        }
        waitFor("editor laid out") { sizes.isNotEmpty() }
        delay(100)
        assertEquals(listOf("browser made", "editor made"), events, "composed beside the browser")
        assertTrue(pictured { seen() }.first.near(Color.Red) && own?.seen == false, "the browser still seen")
        assertTrue(pictured { window.capture() }.middle().near(Color.Red), "the browser's picture")
        assertFailsWith<IllegalStateException>("no picture of what does not show yet") { own!!.capture() }
        val before = assertNotNull(window.place())
        assertTrue(before.width < 800, "the browser's own size: $before")
        next.become()
        waitFor("the editor alone") { "browser gone" in events }
        waitFor("the editor's frame") { seen().first.near(Color.Blue) }
        assertEquals(listOf("browser made", "editor made", "browser gone"), events, "the same composition")
        assertEquals(1, sizes.size, "laid out once: $sizes")
        assertEquals(true, own?.seen)
        assertTrue(pictured { own!!.capture() }.middle().near(Color.Blue), "the editor's picture")
    }

    @Test
    fun aContentPreparedIsDrawnBeforeItIsAskedFor() = run { window ->
        var drawn = 0
        val next = window.prepare("Editor", DpSize(800.dp, 500.dp)) {
            Plain("editor", Color.Blue)
            Box(Modifier.fillMaxSize().drawBehind { drawn++ })
        }
        waitFor("editor made") { "editor made" in events }
        if (drawsAhead()) waitFor("editor drawn") { drawn > 0 }
        delay(200)
        assertEquals(if (drawsAhead()) 1 else 0, drawn, "drawn once ahead")
        assertTrue(pictured { seen() }.first.near(Color.Red), "the browser still seen")
        val told = CompletableDeferred<List<WindowStep>>()
        next.become { steps -> told.complete(steps) }
        val steps = withTimeout(10_000) { told.await() }
        println(steps)
        assertEquals("taken up", steps.first().name)
        assertEquals("alone", steps.last().name)
        assertEquals(steps.map { it.at }.sorted(), steps.map { it.at }, "in the order they were done")
        // Drawn ahead, it changes the window without a frame under the old content first.
        val names = steps.map { it.name }
        assertEquals(!drawsAhead(), "drawn" in names.take(names.indexOf("ready to change")), "$names")
        waitFor("the editor's frame") { seen().first.near(Color.Blue) }
        assertEquals(listOf("browser made", "editor made", "browser gone"), events, "the same composition")
    }

    @Test
    fun aContentLetGoOfLeaves() = run { window ->
        val next = window.prepare("Editor", DpSize(800.dp, 500.dp)) { Plain("editor", Color.Blue) }
        waitFor("editor") { "editor made" in events }
        delay(50)
        next.dispose()
        waitFor("its going") { "editor gone" in events }
        next.become()
        delay(100)
        assertTrue(pictured { seen() }.first.near(Color.Red), "the browser stays: $events")
        // One asked for at once, before any of it is composed.
        window.prepare("Second", DpSize(800.dp, 500.dp)) { Plain("second", Color.Green) }.become()
        waitFor("the second's frame") { seen().first.near(Color.Green) }
        assertEquals(1, events.count { it == "second made" }, "made once: $events")
    }

    /** Also in the moment it is composed and no frame of the window has taken it over yet. */
    @Test
    fun aContentLetGoOfLeavesWhenever() = run { window ->
        for (after in 0 until 40) {
            val next = window.prepare("Editor", DpSize(800.dp, 500.dp)) { Plain("$after", Color.Blue) }
            waitFor("$after") { "$after made" in events }
            delay(after / 2L)
            next.dispose()
            waitFor("its going, let go of ${after / 2} ms after") { "$after gone" in events }
        }
    }

    @Test
    fun aRememberedPlaceComesBack() = run { window ->
        val editor = become(window, "editor", Color.Blue, DpSize(700.dp, 500.dp))
        val place = assertNotNull(editor.place())
        assertEquals(place, coming["editor"], "known before it is seen, and not the browser's")
        val moved = place.copy(x = place.x + 40, y = place.y + 30, width = place.width - 50)
        val again = become(editor, "again", Color.Green, DpSize(10.dp, 10.dp), moved)
        assertEquals(moved, again.place())
        assertEquals(moved, coming["again"], "known before it is seen")
    }

    @Test
    fun aMaximisedPlaceComesBackMaximised() = run { window ->
        val editor = become(window, "editor", Color.Blue, DpSize(700.dp, 500.dp))
        val place = assertNotNull(editor.place()).copy(maximised = true)
        val sizes = ArrayList<IntSize>()
        val large = become(editor, "large", Color.Green, DpSize(10.dp, 10.dp), place, sizes = sizes)
        println("maximised at $sizes, ${large.place()}")
        // Without a window manager nothing maximises.
        if (!maximises()) return@run
        assertEquals(place, coming["large"], "known before it is seen")
        assertEquals(place, large.place(), "maximised, and where it goes back to")
        // X11's window managers may frame a maximised window with less, a few pixels a side.
        assertTrue(sizes.all { it.near(sizes.last()) }, "laid out at its size alone: $sizes")
        val small = become(large, "small", Color.Cyan, DpSize(10.dp, 10.dp), place.copy(maximised = false))
        assertEquals(place.copy(maximised = false), small.place())
    }

    @Test
    fun whatAProgramWaitsForBeforeItsContentIsInItsFirstComposition() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        val project = mutableStateOf("none")
        val seen = ArrayList<String>()
        var made: WindowPlace? = null
        runWindow("Editor", DpSize(400.dp, 300.dp), null, beforeContent = {
            seen += "before"
            made = NativeDesktop.place()
            // Read on another thread, once the window is already being composed.
            runBlocking { launch(Dispatchers.Default) { project.value = "read" }.join() }
        }) { window ->
            seen += project.value
            LaunchedEffect(Unit) { endWindow(window.quit) }
        }
        assertEquals(listOf("before", "read"), seen)
        assertNotNull(made, "the window is made by then")
    }

    @Test
    fun aWindowOpensWhereItStood() {
        val place = WindowPlace(130, 110, 640, 420)
        val sizes = ArrayList<IntSize>()
        run(place = place, sizes = sizes) { window ->
            waitFor("its place") { window.place() == place }
            assertEquals(1, sizes.size, "laid out at its size alone: $sizes")
        }
    }

    @Test
    fun aWindowOpensMaximisedWhereItWas() {
        val place = WindowPlace(130, 110, 640, 420, maximised = true)
        val sizes = ArrayList<IntSize>()
        run(place = place, sizes = sizes) { window ->
            println("opened at $sizes, ${window.place()}")
            // Without a window manager nothing maximises.
            if (!maximises()) return@run
            waitFor("its place") { window.place() == place }
            assertTrue(sizes.all { it.near(sizes.last()) }, "laid out at its size alone: $sizes")
            assertTrue(sizes.last().width > place.width, "as wide as the screen: $sizes")
            val small = become(window, "small", Color.Cyan, DpSize(10.dp, 10.dp), place.copy(maximised = false))
            assertEquals(place.copy(maximised = false), small.place())
        }
    }

    @Test
    fun aWindowWhosePlaceNoScreenShowsOpensOnOne() = run(place = WindowPlace(90_000, 90_000, 640, 420)) { window ->
        val at = assertNotNull(window.place())
        assertTrue(at.x < 80_000 && at.y < 80_000, "$at")
        assertEquals(IntSize(640, 420), IntSize(at.width, at.height))
    }

    @Test
    fun aHiddenWindowKeepsItsContentAndComesBackWhereItStood() = run { window ->
        val editor = become(window, "editor", Color.Blue, DpSize(700.dp, 500.dp))
        val place = assertNotNull(editor.place()).let { it.copy(x = it.x + 30, y = it.y + 20) }
        var now = become(editor, "again", Color.Green, DpSize(10.dp, 10.dp), place)
        for (maximised in listOf(false, true)) {
            if (maximised && !maximises()) break
            if (maximised) now = become(now, "large", Color.Cyan, DpSize(10.dp, 10.dp), place.copy(maximised = true))
            val made = events.toList()
            now.visible = false
            waitFor("hiding") { !onScreen() }
            delay(200)
            assertTrue(!onScreen() && !now.visible, "it stays hidden")
            assertEquals(place.copy(maximised = maximised), now.place(), "where it goes back to")
            now.visible = true
            waitFor("showing") { onScreen() }
            waitFor("its frame") { seen().first.near(if (maximised) Color.Cyan else Color.Green) }
            waitFor("its place") { now.place() == place.copy(maximised = maximised) }
            assertEquals(made, events, "the same composition")
        }
    }

    @Test
    fun aHiddenWindowThatBecomesAnotherShows() = run { window ->
        window.visible = false
        waitFor("hiding") { !onScreen() }
        delay(200)
        val editor = become(window, "editor", Color.Blue, DpSize(700.dp, 500.dp))
        assertTrue(onScreen() && editor.visible, "on the screen")
        assertEquals(listOf("browser made", "editor made", "browser gone"), events)
    }

    @Test
    fun aHiddenWindowCloses() = run { window ->
        window.visible = false
        waitFor("hiding") { !onScreen() }
        // The run ends it as it is.
    }

    @Test
    fun eachContentAsksForFilesInTheWindow() = run(FilesInWindow()) { window ->
        val directory = Disk.temporaryDirectory("window-files")
        try {
            val browsers = assertIs<FilePicker>(dialogs["browser"])
            asks(browsers, Color.Red, directory)
            become(window, "editor", Color.Blue, DpSize(700.dp, 500.dp))
            val editors = assertIs<FilePicker>(dialogs["editor"])
            assertNotSame(browsers, editors, "its own")
            asks(editors, Color.Blue, directory)
        } finally {
            Disk.delete(directory)
        }
    }

    /** [picker] draws over the window, all of [color], while it asks, and is gone once answered. */
    private suspend fun asks(picker: FilePicker, color: Color, directory: FilePath) = coroutineScope {
        val answer = async { picker.openFile("Open", directory, emptyList(), "All files") }
        waitFor("the picker") { picker.showing && !seen().first.near(color) }
        picker.cancel()
        assertNull(withTimeout(10_000) { answer.await() })
        waitFor("the window again") { seen().first.near(color) }
    }

    @Test
    fun withNoneGivenItDrawsItsFileDialogsItself() = run {
        assertNotSame<FileDialogs?>(SystemFileDialogs, dialogs["browser"])
        assertNotSame<FileDialogs?>(FrontFileDialogs, dialogs["browser"])
    }

    @Test
    fun itsCaptionComesOffAndBack() = run { window ->
        val sizes = ArrayList<IntSize>()
        val editor = become(window, "editor", Color.Blue, DpSize(700.dp, 500.dp), ownCaption = true, sizes = sizes)
        assertEquals(NativeDesktop.captionControls() != null, editor.controls != null)
        assertEquals(1, sizes.size, "laid out at its size alone: $sizes")
        val place = assertNotNull(editor.place()).copy(maximised = true)
        sizes.clear()
        val large = become(editor, "large", Color.Green, DpSize(10.dp, 10.dp), place, ownCaption = true, sizes = sizes)
        assertTrue(sizes.all { it.near(sizes.last()) }, "maximised, laid out at its size alone: $sizes")
        val back = become(large, "back", Color.Cyan, DpSize(600.dp, 400.dp))
        assertEquals(null, back.controls)
    }
}

/** Whether this system maximises windows: X11 only with a window manager. */
internal expect fun maximises(): Boolean

/** Has [window], beside the main one, stand clear of that one's tab bar, where a small screen had it over that. */
internal expect fun uncover(window: Long)

/** Whether what a window is to become is drawn before it does ([drawOffScreen]). */
internal expect fun drawsAhead(): Boolean

/** Whether the system has the program's window on the screen. */
internal expect fun onScreen(): Boolean

/** Whether the main window has the keyboard; where another program took it, macOS is asked to bring it here. */
internal expect fun takesKeyboard(): Boolean

/**
 * Waits for the main window to have the keyboard. On macOS a window without it hears no pointer pass over it and can't
 * hold one, and a program that another test ran and ended may have kept it.
 */
internal suspend fun awaitKeyboard() {
    repeat(20) {
        if (takesKeyboard()) return
        kotlinx.coroutines.delay(500)
    }
    error("the window has no keyboard in 10 s")
}
