package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
    private class Drawn(thread: CoroutineScope, content: @Composable () -> Unit) {
        private val scene = ImageComposeScene(1000, 700, Density(1f), checkNotNull(thread.coroutineContext[ContinuationInterceptor])) { EditorTheme { Box(Modifier.fillMaxSize()) { content() } } }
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

        fun close() = scene.close()
    }

    /** [test] on the thread the window draws and is changed on. */
    private fun <T> atTheWindow(test: suspend CoroutineScope.() -> T): T = runBlocking { onInterfaceThread { coroutineScope(test) } }

    /** Asks a window's picker with [ask] and gives the picker, showing its directory's rows, to [answer]; what was asked for. */
    private fun <T> asked(ask: suspend FileDialogs.() -> T, answer: suspend (Drawn, FilePicker) -> Unit): T = atTheWindow {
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
            drawn.until("showing its rows") { picker.showing && "being read" !in picker.state && "Birch" in picker.state }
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
    fun withNoneGivenTheSystemsDialogsAreUsed() = atTheWindow {
        var dialogs: FileDialogs? = null
        val drawn = Drawn(this) { WindowFileDialogs { dialogs = LocalFileDialogs.current } }
        drawn.until("composed") { dialogs != null }
        assertSame(SystemFileDialogs, dialogs)
        drawn.close()
    }
}

private val ON_MAC = Disk.kind(FilePath.of("/System/Library")) != null
