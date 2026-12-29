package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** The file picker drawn over a window and answered with its keys, the same on every desktop. */
@OptIn(InternalComposeUiApi::class)
class FilePickerTest {
    private val root: FilePath = Disk.temporaryDirectory("sample-file-picker")

    init {
        Disk.makeDirectories(root.resolve("plants"))
        for (name in listOf("Birch.plant", "notes.txt", "oak.plant", "plants/ash.plant")) Disk.write(root.resolve(name), name.encodeToByteArray())
    }

    @AfterTest
    fun cleanUp() {
        delete(root)
    }

    private fun delete(path: FilePath) {
        if (Disk.kind(path) == FileKind.DIRECTORY) Disk.entries(path).forEach { delete(it.path) }
        Disk.delete(path)
    }

    /** A window's content, drawn frame after frame with nobody at it, its effects run by [thread] as a window's own are, never where what they waited for ended. */
    private class Drawn(thread: CoroutineScope, width: Int = 1000, height: Int = 700, themed: Boolean = true, content: @Composable () -> Unit) {
        private val scene = ImageComposeScene(width, height, Density(1f), checkNotNull(thread.coroutineContext[ContinuationInterceptor])) { if (themed) EditorTheme { Box(Modifier.fillMaxSize()) { content() } } else content() }
        private var time = 0L

        fun frame() = scene.render(time).also { time += 16_000_000 }

        suspend fun until(what: String, ready: () -> Boolean) {
            withTimeoutOrNull(10_000) {
                while (!ready()) {
                    frame().close()
                    delay(5)
                }
            } ?: error("not $what in 10 s")
            repeat(3) { frame().close() }
        }

        fun press(key: Key, char: Int = 0, alt: Boolean = false) {
            for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) scene.sendKeyEvent(KeyEvent(key, type, codePoint = char, isAltPressed = alt))
            repeat(3) { frame().close() }
        }

        /** The colour drawn at [at]. */
        fun colour(at: Offset): Int = org.jetbrains.skia.Bitmap.makeFromImage(frame()).getColor(at.x.toInt(), at.y.toInt())

        /** How far apart the lightest and darkest pixels are in the row across the window's middle where they are the least. */
        fun plainest(): Int {
            val picture = org.jetbrains.skia.Bitmap.makeFromImage(frame())
            return (100 until 600).minOf { y ->
                val greens = (400 until 600).map { x -> picture.getColor(x, y) shr 8 and 255 }
                greens.max() - greens.min()
            }
        }

        fun close() = scene.close()
    }

    /** [test] on the thread the window draws and is changed on. */
    private fun <T> atTheWindow(test: suspend CoroutineScope.() -> T): T = runBlocking { onInterfaceThread { coroutineScope(test) } }

    /** What stands behind the picker shines through its grounds, and must not be read there. */
    @Test
    fun whatIsBehindThePickerIsBlurred(): Unit = atTheWindow {
        var dialogs: FileDialogs? = null
        // As a window has it: the picker outside its content's theme.
        val drawn = Drawn(this, themed = false) {
            WindowFileDialogs {
                dialogs = LocalFileDialogs.current
                Box(Modifier.fillMaxSize().drawBehind {
                    for (stripe in 0..(size.width / STRIPE).toInt()) drawRect(if (stripe % 2 == 0) Color.White else Color.Black, Offset(stripe * STRIPE, 0f), Size(STRIPE, size.height))
                })
            }
        }
        try {
            drawn.until("composed") { dialogs != null }
            assertTrue(drawn.plainest() > 200, "the window's stripes are not to be seen before the picker is there")
            val picked = async { dialogs!!.openFile("Open", root, emptyList(), "", null) }
            val picker = assertIs<FilePicker>(dialogs)
            drawn.until("asking") { "notes.txt" in picker.state }
            // It fades in.
            repeat(40) { drawn.frame().close() }
            val seen = drawn.plainest()
            assertTrue(seen < 8, "stripes behind the picker show through it, $seen apart")
            picker.cancel()
            picked.await()
        } finally {
            drawn.close()
        }
    }

    /** Asks a window's picker with [ask] and gives the picker, showing its directory's rows, to [answer]; what was asked for. */
    private fun <T> asked(ask: suspend FileDialogs.() -> T, row: String = "Birch", answer: suspend (Drawn, FilePicker) -> Unit): T = atTheWindow {
        var dialogs: FileDialogs? = null
        val drawn = Drawn(this) {
            CompositionLocalProvider(LocalFilesInWindow provides FilesInWindow({ listOf(FilePlace("Sample", root)) })) {
                WindowFileDialogs { dialogs = LocalFileDialogs.current }
            }
        }
        try {
            drawn.until("composed") { dialogs != null }
            val picker = assertIs<FilePicker>(dialogs)
            val behind = drawn.colour(Offset(500f, 350f))
            val answered: Deferred<T> = async(Dispatchers.Default) { picker.ask() }
            drawn.until("showing its rows") { picker.showing && "being read" !in picker.state && row in picker.state }
            assertTrue(drawn.colour(Offset(500f, 350f)) != behind, "drawn over the window")
            answer(drawn, picker)
            drawn.until("answered") { answered.isCompleted }
            assertFalse(picker.showing, "gone once answered")
            assertEquals(behind, drawn.colour(Offset(500f, 350f)), "the window is seen again")
            withTimeout(1000) { answered.await() }
        } finally {
            drawn.close()
        }
    }

    @Test
    fun aFileIsChosenWithTheKeys() {
        val chosen = asked({ openFile("Open a plant", root, listOf("*.plant"), "Plants") }) { drawn, picker ->
            // The first row is the directory: into it, and back up.
            drawn.press(Key.DirectionDown)
            drawn.press(Key.Enter)
            drawn.until("in plants") { "ash.plant" in picker.state }
            drawn.press(Key.Backspace)
            drawn.until("up again") { "Birch" in picker.state }
            // It lands on the directory it came from; the plants follow it.
            drawn.press(Key.DirectionDown)
            drawn.press(Key.DirectionDown)
            drawn.press(Key.Enter)
        }
        assertEquals(root.resolve("oak.plant"), chosen)
    }

    @Test
    fun everyFileShowsWhereOneOfTheKindsIsAny() {
        asked({ openFile("Open", root, listOf("*", "*.plant"), "Plants") }) { drawn, picker ->
            assertTrue("notes.txt" in picker.state && "oak.plant" in picker.state, picker.state)
            drawn.press(Key.Escape)
        }
    }

    @Test
    fun escapeAnswersNothing() {
        assertNull(asked({ openFile("Open a plant", root, listOf("*.plant"), "Plants") }) { drawn, _ -> drawn.press(Key.Escape) })
    }

    @Test
    fun aFileIsSavedUnderTheNameTypedAndOneThereIsAskedOf() {
        val named = asked({ saveFile("Save as", root.resolve("elm.plant"), listOf("*.plant"), "Plants") }) { drawn, _ -> drawn.press(Key.Enter) }
        assertEquals(root.resolve("elm.plant"), named)
        if (ON_MAC) return // Option types letters there: the question is answered with the mouse.
        val replaced = asked({ saveFile("Save as", root.resolve("oak.plant"), listOf("*.plant"), "Plants") }) { drawn, picker ->
            drawn.press(Key.Enter)
            // The disk is looked at before it asks, and the question answers nothing by itself.
            val question = TimeSource.Monotonic.markNow()
            drawn.until("asking whether to replace it") { question.elapsedNow() > 300.milliseconds }
            assertTrue(picker.showing)
            drawn.press(Key.Y, alt = true)
        }
        assertEquals(root.resolve("oak.plant"), replaced)
    }

    /** A document that is saved as one file or as a project's directory: a file gets its ending, a directory none. */
    @Test
    fun aProjectsDirectoryIsSavedUnderItsNameAlone() {
        val kinds = listOf(com.isycat.compose.ditto.FileKind("One file", listOf(".plant")), com.isycat.compose.ditto.FileKind("Project directory (for git)", emptyList(), "A file for each part"))
        for ((kind, name) in kinds.zip(listOf("elm.plant", "elm"))) {
            val saved = asked({ saveAs("Save plant", root.resolve("elm"), kinds, kind) }, row = "plants") { drawn, _ -> drawn.press(Key.Enter) }
            assertEquals(root.resolve(name), saved?.file)
            assertSame(kind, saved?.kind)
        }
        assertNull(asked({ saveAs("Save plant", root.resolve("elm"), kinds, kinds[1]) }, row = "plants") { drawn, _ -> repeat(2) { drawn.press(Key.Escape) } })
    }

    @Test
    fun aDirectoryIsChosen() {
        if (ON_MAC) return // Option types letters there: its button is pressed with the mouse.
        assertEquals(root, asked({ chooseDirectory("Open a directory", root) }) { drawn, _ -> drawn.press(Key.C, alt = true) })
    }

    @Test
    fun aWindowGoneAnswersNothing() = atTheWindow {
        var dialogs: FileDialogs? = null
        val drawn = Drawn(this) { CompositionLocalProvider(LocalFilesInWindow provides FilesInWindow()) { WindowFileDialogs { dialogs = LocalFileDialogs.current } } }
        drawn.until("composed") { dialogs != null }
        val picker = assertIs<FilePicker>(dialogs)
        val answered = async(Dispatchers.Default) { picker.openFile("Open", root, emptyList(), "All files") }
        drawn.until("showing") { picker.showing }
        drawn.close()
        assertNull(withTimeout(5000) { answered.await() })
    }

    @Test
    fun aWindowDrawsItsOwnUnlessItsProgramWantsTheSystems() = atTheWindow {
        var dialogs: FileDialogs? = null
        val drawn = Drawn(this) { WindowFileDialogs { dialogs = LocalFileDialogs.current } }
        drawn.until("composed") { dialogs != null }
        assertIs<FilePicker>(dialogs, "with nothing asked for")
        drawn.close()
        val systems = Drawn(this) { CompositionLocalProvider(LocalFilesInWindow provides null) { WindowFileDialogs { dialogs = LocalFileDialogs.current } } }
        systems.until("composed") { dialogs === SystemFileDialogs }
        systems.close()
    }

    /** A window of a program's, [width] by [height], with the keyboard while [focused]; it keeps the dialogs it made and how often it was raised. */
    private inner class Shown(thread: CoroutineScope, width: Int, height: Int, focused: Boolean, modal: Boolean = false, seen: () -> Boolean = { true }) {
        var focused by mutableStateOf(focused)
        var raised = 0
        var dialogs: FileDialogs? = null
        val drawn = Drawn(thread, width, height) {
            val system = LocalWindowInfo.current
            val info = remember { object : WindowInfo by system { override val isWindowFocused get() = this@Shown.focused } }
            CompositionLocalProvider(LocalWindowInfo provides info) {
                WindowFileDialogs(null, remember { FileWindow(modal, seen) { raised++ } }) { dialogs = LocalFileDialogs.current }
            }
        }

        val picker get() = assertIs<FilePicker>(dialogs)

        suspend fun composed() = also { drawn.until("composed") { dialogs != null } }
    }

    /** Asks for a file from outside every window, and cancels it in [window], where it is to be asked for. */
    private suspend fun CoroutineScope.asksIn(window: Shown) {
        val answered = async(Dispatchers.Default) { FrontFileDialogs.openFile("Open", root, emptyList(), "All files") }
        window.drawn.until("asking") { window.picker.showing }
        window.picker.cancel()
        assertNull(withTimeout(5000) { answered.await() })
    }

    @Test
    fun codeOfNoWindowAsksInTheOneUsedLast() = atTheWindow {
        val main = Shown(this, 1000, 700, focused = true).composed()
        val other = Shown(this, 1000, 700, focused = false).composed()
        val ahead = Shown(this, 1000, 700, focused = false, seen = { false }).composed()
        try {
            other.focused = true
            other.drawn.until("turned to") { true }
            asksIn(other)
            assertEquals(0, other.raised, "it is in front already")
            main.focused = false
            main.drawn.until("turned from") { true }
            main.focused = true
            main.drawn.until("turned to") { true }
            asksIn(main)
        } finally {
            listOf(main, other, ahead).forEach { it.drawn.close() }
        }
    }

    /** As a frame's window is: its keys routed by a [TextFocus] of its own, within the window's theme, which the picker is outside. */
    @Test
    fun theWindowsKeysAreItsWhileItAsks() = atTheWindow {
        val keys = TextFocus()
        val elsewhere = TextFocus()
        var dialogs: FileDialogs? = null
        val drawn = Drawn(this) {
            WindowOfItsOwn {
                WindowFileDialogs {
                    dialogs = LocalFileDialogs.current
                    CompositionLocalProvider(LocalTextFocus provides keys) { EditorTheme { Box(Modifier.fillMaxSize()) } }
                    // Another window's, composed within this one's.
                    WindowOfItsOwn { CompositionLocalProvider(LocalTextFocus provides elsewhere) { EditorTheme { Box(Modifier.fillMaxSize()) } } }
                }
            }
        }
        try {
            drawn.until("composed") { dialogs != null }
            assertEquals(false, keys.behindDialog)
            val picker = assertIs<FilePicker>(dialogs)
            val answered = async(Dispatchers.Default) { picker.openFile("Open", root, emptyList(), "All files") }
            drawn.until("asking, with the window's keys") { picker.showing && keys.behindDialog }
            assertEquals(false, elsewhere.behindDialog, "another window keeps its keys")
            picker.cancel()
            withTimeout(5000) { answered.await() }
            drawn.until("gone, the keys the window's again") { !keys.behindDialog }
        } finally {
            drawn.close()
        }
    }

    /** As the card of a bug report asks for the files to go with it. */
    @Test
    fun askedByWhatIsOverTheWindowItIsDrawnOverThatAndHasTheKeys() = atTheWindow {
        var dialogs: FileDialogs? = null
        var heard = 0
        val drawn = Drawn(this) {
            WindowFileDialogs {
                dialogs = LocalFileDialogs.current
                OverWindow({ heard++; false }) { Box(Modifier.fillMaxSize().background(Color.Red)) }
            }
        }
        try {
            drawn.until("composed") { dialogs != null }
            assertEquals(Color.Red.toArgb(), drawn.colour(Offset(500f, 350f)))
            val picker = assertIs<FilePicker>(dialogs)
            val answered = async(Dispatchers.Default) { picker.openFiles("Attach files", root) }
            drawn.until("showing its rows") { picker.showing && "being read" !in picker.state }
            assertTrue(drawn.colour(Offset(500f, 350f)) != Color.Red.toArgb(), "drawn over it")
            drawn.press(Key.Escape)
            drawn.until("answered") { answered.isCompleted }
            assertEquals(0, heard, "keys are the picker's while it asks")
            assertEquals(Color.Red.toArgb(), drawn.colour(Offset(500f, 350f)))
        } finally {
            drawn.close()
        }
    }

    @Test
    fun aWindowWithNoRoomLeavesItToTheOneBefore() = atTheWindow {
        val main = Shown(this, 1000, 700, focused = true).composed()
        val panel = Shown(this, 300, 600, focused = true).composed()
        try {
            asksIn(main)
            assertEquals(1, main.raised, "it comes to the front")
        } finally {
            listOf(main, panel).forEach { it.drawn.close() }
        }
    }

    @Test
    fun aSmallDialogJustAnsweredIsWaitedOut() = atTheWindow {
        val main = Shown(this, 1000, 700, focused = true).composed()
        val question = Shown(this, 440, 200, focused = true, modal = true).composed()
        try {
            val answered = async(Dispatchers.Default) { FrontFileDialogs.chooseDirectory("Open a directory", root) }
            delay(50)
            assertFalse(main.picker.showing, "the question is in the way")
            question.drawn.close()
            main.drawn.until("asking") { main.picker.showing }
            main.picker.cancel()
            assertNull(withTimeout(5000) { answered.await() })
        } finally {
            main.drawn.close()
        }
    }
}

private val ON_MAC = Disk.kind(FilePath.of("/System/Library")) != null

/** How wide a stripe behind the picker is. */
private const val STRIPE = 10f
