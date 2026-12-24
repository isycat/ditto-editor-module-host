@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.sample.NoteModule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath

/**
 * An error in a native program's interface ends it, its unsaved work kept ([OwnWindow.onFailure]): this test program
 * again, as [InterfaceFailureChild], and what it left behind.
 */
class InterfaceFailureTest {
    private val directory by lazy { Disk.temporaryDirectory("interface-failure") }
    private var child: TestChild? = null

    @AfterTest
    fun clean() {
        child?.kill()
        if (mayOpenWindows()) deleteAll(directory)
    }

    private fun deleteAll(path: FilePath) {
        if (Disk.kind(path) == FileKind.DIRECTORY) for (entry in Disk.entries(path)) deleteAll(entry.path)
        Disk.delete(path)
    }

    private fun has(name: String) = exists(directory.resolve(name))
    private fun said(name: String) = Disk.read(directory.resolve(name)).decodeToString()

    /** Runs the child until it has ended by itself; false where no window may open. */
    private fun ran(mode: String): Boolean {
        if (!mayOpenWindows()) return false.also { println("skipped: somebody may sit at this screen") }
        val run = TestChild(mode, directory, "InterfaceFailureChild").also { child = it }
        val asked = TimeSource.Monotonic.markNow()
        while (run.ended() == null) {
            if (asked.elapsedNow() > WITHIN) error("it did not end in $WITHIN; there is ${Disk.list(directory).map { it.path.name }}; it said ${run.output()}")
            platform.posix.usleep(20_000u)
        }
        return true
    }

    /** It ended with its error, said so, and left its report for the next start. */
    private fun endedWithItsError() {
        val run = checkNotNull(child)
        val output = run.output()
        assertNotEquals(0, run.ended(), "it ended with its error")
        assertTrue(ERROR in output, output)
        if (!REPORTS) return
        val left = Disk.entries(directory.resolve("crashes/running")).single().path
        val report = Disk.read(left.resolve("report.txt")).decodeToString()
        assertTrue(ERROR in report, report)
    }

    private fun keepsItsWork(mode: String) {
        if (!ran(mode)) return
        endedWithItsError()
        assertEquals("1 $ERROR", said("kept"), "it did its work once, told of the error")
        if (REPORTS) assertTrue(has("reported"), "its report was written before")
    }

    @Test
    fun anEffectThatFails() = keepsItsWork("effect")

    @Test
    fun aCompositionThatFails() = keepsItsWork("composition")

    @Test
    fun aClickThatFails() = keepsItsWork("click")

    @Test
    fun aDrawingThatFails() = keepsItsWork("drawing")

    @Test
    fun aKeyThatFails() {
        if (!SENDS_KEYS) return println("skipped: no key is sent on this system")
        keepsItsWork("key")
    }

    @Test
    fun workThatFailsKeepsTheReport() {
        if (!ran("broken")) return
        endedWithItsError()
        assertTrue("it can't be kept" in checkNotNull(child).output(), "it said that too")
    }

    @Test
    fun workThatNeverEndsDoesNotKeepTheProgramFromEnding() {
        if (!ran("hung")) return
        endedWithItsError()
        assertTrue(has("hung"), "it was at its work")
    }

    /** What a coroutine of the program's own fails with is reported as before, where it catches crashes: the program goes on. */
    @Test
    fun anErrorBesideTheInterfaceIsNoneOfIts() {
        if (!REPORTS) return println("skipped: any uncaught error ends a program here")
        if (!ran("beside")) return
        assertEquals(0, checkNotNull(child).ended(), checkNotNull(child).output())
        assertTrue(has("went on"))
        assertTrue(!has("kept"), "nothing ended it")
    }

    /** The program's standard frame does it by itself. */
    @Test
    fun runEditorKeepsUnsavedWork() {
        if (!ran("editor")) return
        endedWithItsError()
        val runs = Disk.entries(directory.resolve("home/recovery")).filter { it.kind == FileKind.DIRECTORY }
        val copies = runs.flatMap { Disk.entries(it.path) }.map { it.path }.filter { it.name.endsWith(".note") }
        assertEquals(1, copies.size, "$copies")
        assertTrue("written" in Disk.read(copies.single()).decodeToString())
    }
}

/** The program [InterfaceFailureTest] runs: this test program with this test alone, told by its environment how to fail. Nothing in any other run. */
class InterfaceFailureChild {
    @Test
    fun runAsTold() {
        val mode = environment(SystemEndChild.MODE) ?: return
        val directory = FilePath.of(environment(SystemEndChild.DIRECTORY)!!)
        fun say(name: String, text: String = "") = Disk.write(directory.resolve(name), text.encodeToByteArray())
        if (mode == "editor") {
            val program = EditorProgram(id = "interface-failure-test", name = "Interface failure", start = {})
            runEditor(program, emptyArray(), listOf<EditorExtension>(NoteModule()), home = directory.resolve("home"), makeDocuments = { session ->
                session.standardDocuments().also { documents ->
                    session.scope.launch {
                        documents.new(NoteModule.NoteType)
                        while (documents.front !is NoteModule.Note) delay(20)
                        delay(500)
                        // Unsaved since a moment ago: its next copy is a minute away.
                        (documents.front as NoteModule.Note).add("written")
                        error(ERROR)
                    }
                }
            })
        }
        catchCrashes("interface-failure-test")
        var worked = 0
        runWindow("Interface failure test", DpSize(400.dp, 300.dp), null) { window ->
            // As a program sets it that takes it back with its content: an error does not take it back.
            DisposableEffect(window) {
                window.onFailure = { failure ->
                    if (REPORTS && Disk.entries(directory.resolve("crashes/running")).any { exists(it.path.resolve("report.txt")) }) say("reported")
                    say("kept", "${++worked} ${failure.message}")
                    if (mode == "broken") error("it can't be kept")
                    if (mode == "hung") {
                        say("hung")
                        while (true) platform.posix.usleep(100_000u)
                    }
                }
                onDispose { window.onFailure = null }
            }
            var failing by remember { mutableStateOf(false) }
            if (failing && mode in listOf("composition", "broken", "hung")) error(ERROR)
            // A key goes to what has the keyboard.
            val keyboard = remember { FocusRequester() }
            Box(
                Modifier.fillMaxSize().focusRequester(keyboard).onPreviewKeyEvent { if (mode == "key") error(ERROR) else false }
                    .clickable { if (mode == "click") error(ERROR) }
                    .drawBehind { if (failing && mode == "drawing") error(ERROR) else drawRect(Color.Red) },
            )
            LaunchedEffect(Unit) {
                keyboard.requestFocus()
                repeat(3) { withFrameNanos {} }
                delay(500)
                failing = true
                when (mode) {
                    "effect" -> error(ERROR)
                    "click" -> window.stagedInput().click(Offset(50f, 50f))
                    "key" -> pressKey()
                    "beside" -> {
                        CoroutineScope(NativeDesktop.mainThread).launch { error(ERROR) }
                        delay(1000)
                        say("went on")
                        window.quit()
                    }
                }
            }
        }
        crashesEnded()
        platform.posix.exit(0)
    }

    private fun environment(name: String) = platform.posix.getenv(name)?.toKString()
}

/** Windows' native crash handler takes up to 65 s for its part of the report; work that never ends gets 10 s. */
private val WITHIN = 100.seconds

private const val ERROR = "the interface failed on purpose"

/** Whether [pressKey] can. */
internal expect val SENDS_KEYS: Boolean

/** Sends the program's own window a key as the system does. */
internal expect fun pressKey()
