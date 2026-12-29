package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.ui.FilePicker
import toolkit.ui.FilesInWindow
import toolkit.ui.LocalFileDialogs
import toolkit.ui.LocalFilesInWindow
import toolkit.ui.WindowFileDialogs
import kotlin.native.Platform
import kotlin.native.OsFamily
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A native window's own file picker still hears its keys after its buttons and rows were pressed, wherever the keyboard was (EDITOR-ALIGN-40). */
class PickerKeysAfterClickTest {
    private lateinit var picker: FilePicker
    private lateinit var window: OwnWindow
    private val hand by lazy { window.stagedInput() }

    /** Held with an arrow it steps back and forward: Option types letters on a Mac. */
    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    private val steps = if (Platform.osFamily == OsFamily.MACOSX) Key.MetaLeft else Key.AltLeft

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s: ${picker.state}")
        // The keyboard goes to the files in the frames after a press.
        delay(200)
    }

    private fun at(text: String): Offset = assertNotNull(window.texts().find { it.text == text }, "\"$text\" among ${window.texts().map { it.text }}").bounds.center

    private suspend fun click(at: Offset) {
        hand.click(at)
        delay(200)
    }

    private suspend fun press(key: Key, held: Key? = null) {
        if (held != null) hand.key(held, true)
        hand.key(key, true)
        hand.key(key, false)
        if (held != null) hand.key(held, false)
        delay(200)
    }

    private suspend fun open(directory: FilePath) = waitFor("directory ${directory.name}") { picker.state.replace('\\', '/').startsWith("$directory:") }

    @Test
    fun backIsPressedAndEveryKeyStillWorks() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        val root = Disk.temporaryDirectory("picker-clicks")
        val inner = root.resolve("trees")
        val file = inner.resolve("ash.plant")
        Disk.write(file, byteArrayOf(1))
        var failure: Throwable? = null
        var done = false
        runWindow("Picker", DpSize(1000.dp, 700.dp), null) { own ->
            window = own
            CompositionLocalProvider(LocalFilesInWindow provides FilesInWindow()) {
                WindowFileDialogs {
                    Box(Modifier.fillMaxSize())
                    picker = LocalFileDialogs.current as FilePicker
                    LaunchedEffect(Unit) {
                        CoroutineScope(NativeDesktop.mainThread).launch {
                            try {
                                coroutineScope {
                                    val opened = async { picker.openFile("Open a plant", root, listOf("*.plant"), "Plants") }
                                    open(root)
                                    waitFor("its rows") { window.texts().any { it.text == "trees" } }
                                    val title = window.texts().first { it.text == "Open a plant" }.bounds
                                    // The first button of the row under the title, whose text stands 10 further in.
                                    val back = Offset(title.left + 10f, title.center.y + 53f)
                                    press(Key.DirectionDown)
                                    press(Key.Enter)
                                    open(inner)
                                    click(back)
                                    open(root)
                                    // The directory left is chosen.
                                    press(Key.Enter)
                                    open(inner)
                                    click(back)
                                    open(root)
                                    press(Key.DirectionRight, steps)
                                    open(inner)
                                    press(Key.DirectionLeft, steps)
                                    open(root)
                                    click(at("trees"))
                                    press(Key.Enter)
                                    open(inner)
                                    click(at("Name"))
                                    press(Key.Backspace)
                                    open(root)
                                    // A letter on the files narrows them; Escape empties the search, leaves it, and cancels.
                                    hand.key(Key.Z, true, "z")
                                    hand.key(Key.Z, false)
                                    waitFor("search for z") { "trees" !in picker.state.substringAfter(": ") }
                                    press(Key.Escape)
                                    waitFor("row again") { "trees" in picker.state.substringAfter(": ") }
                                    press(Key.Escape)
                                    assertTrue(picker.showing, "the files have the keyboard back, and it stays")
                                    press(Key.Escape)
                                    assertNull(withTimeout(10_000) { opened.await() }, "cancelled")

                                    // A search whose keyboard went to the files is left alone: one Escape cancels.
                                    val again = async { picker.openFile("Open a plant", root, listOf("*.plant"), "Plants") }
                                    open(root)
                                    waitFor("its rows") { window.texts().any { it.text == "trees" } }
                                    click(assertNotNull(window.texts().find { it.text.startsWith("Plants") }, "the type").bounds.center)
                                    assertTrue(window.texts().count { it.text.startsWith("Plants") } > 1, "the types' menu is open")
                                    press(Key.Escape)
                                    assertTrue(window.texts().count { it.text.startsWith("Plants") } == 1 && picker.showing, "Escape closes the menu alone")
                                    hand.key(Key.T, true, "t")
                                    hand.key(Key.T, false)
                                    delay(200)
                                    click(at("trees"))
                                    press(Key.Escape)
                                    assertNull(withTimeout(10_000) { again.await() }, "cancelled at once")

                                    val saved = async { picker.saveFile("Save a plant", root.resolve("elm.plant"), listOf("*.plant"), "Plants") }
                                    open(root)
                                    waitFor("its rows") { window.texts().any { it.text == "trees" } }
                                    click(at("trees"))
                                    press(Key.Enter)
                                    open(inner)
                                    press(Key.Backspace)
                                    open(root)
                                    click(at("Save"))
                                    assertEquals(root.resolve("elm.plant"), withTimeout(10_000) { saved.await() })
                                }
                                done = true
                            } catch (thrown: Throwable) {
                                failure = thrown
                            } finally {
                                endWindow(window.quit)
                            }
                        }
                    }
                }
            }
        }
        Disk.delete(file)
        for (directory in listOf(inner, root)) Disk.delete(directory)
        failure?.let { throw it }
        assertTrue(done, "the test ran to its end")
    }
}
