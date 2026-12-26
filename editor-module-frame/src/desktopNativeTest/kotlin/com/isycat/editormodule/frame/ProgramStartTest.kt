@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.isycat.compose.ditto.Tool
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.host.ActionBarPiece
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.ProgramAbout
import com.isycat.editormodule.sample.NoteModule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.cinterop.toKString
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.ui.EditorColors
import toolkit.ui.Icons
import toolkit.ui.Label

/**
 * A native program starts whatever it sets on its [EditorProgram] (EDITOR-126): all of that is made before its window, and
 * so before Compose's graphics are registered. In a process of its own ([ProgramStartChild]), as another test's window
 * registers them for the whole of this one.
 */
class ProgramStartTest {
    private val directory by lazy { Disk.temporaryDirectory("program-start") }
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

    @Test
    fun aProgramWithItsIconAndColoursStarts() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        val run = TestChild("start", directory, "ProgramStartChild").also { child = it }
        val asked = TimeSource.Monotonic.markNow()
        while (run.ended() == null) {
            if (asked.elapsedNow() > WITHIN) error("it did not end in $WITHIN; it said ${run.output()}")
            platform.posix.usleep(20_000u)
        }
        assertEquals(0, run.ended(), run.output())
        assertTrue("first frame composed" in run.output(), run.output())
    }
}

/** The program [ProgramStartTest] runs: this test program with this test alone. Nothing in any other run. */
class ProgramStartChild {
    @Test
    fun runAsTold() {
        if (environment(SystemEndChild.MODE) == null) return
        val directory = FilePath.of(environment(SystemEndChild.DIRECTORY)!!)
        val hide = Tool("Hide", Icons.Scene) {}
        val program = EditorProgram(
            id = "program-start-test",
            name = "Program start",
            icon = Icons.Scene,
            colors = EditorColors(accent = Color.Red),
            about = ProgramAbout("A program that starts", "1.0", wordmark = { Label("Program start") }),
            actionBar = ActionBarPiece(listOf(listOf(hide)), listOf(listOf(hide, hide))),
            documentIcon = { Icons.File },
            statusBar = { Label("Ready") },
            titleBar = { TITLE },
            start = { Label("Start a note") },
        )
        runEditor(program, arrayOf("--timed", "--quit-after", "2"), listOf<EditorExtension>(NoteModule()), home = directory.resolve("home"))
    }

    private fun environment(name: String) = platform.posix.getenv(name)?.toKString()

    private companion object {
        val TITLE: AnnotatedString = buildAnnotatedString {
            append("Program ")
            withStyle(SpanStyle(color = Color.Red)) { append("start") }
        }
    }
}

private val WITHIN = 100.seconds
