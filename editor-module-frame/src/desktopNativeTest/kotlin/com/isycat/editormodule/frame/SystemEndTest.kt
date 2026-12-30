@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.sample.NoteModule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.systemFiles
import toolkit.shell.ChildProcess

/**
 * The system ends a native program ([OwnWindow.onSystemEnd]): this test program again, as [SystemEndChild], its window open,
 * ended as the system's own log-off, shutdown and signals do, and what it left behind.
 */
class SystemEndTest {
    private val directory by lazy { Disk.temporaryDirectory("system-end") }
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

    private fun waitFor(what: String, within: Int = 40, ready: () -> Boolean) {
        val asked = TimeSource.Monotonic.markNow()
        while (!ready()) {
            if (asked.elapsedNow() > within.seconds) error("no $what in $within s; there is ${Disk.list(directory).map { it.path.name }}; it said ${child?.output()}")
            platform.posix.usleep(20_000u)
        }
    }

    /** The program running in [mode], its window's first frame on the screen; null where no window may open. */
    private fun started(mode: String): TestChild? {
        if (!mayOpenWindows()) return null.also { println("skipped: somebody may sit at this screen") }
        return TestChild(mode, directory).also {
            child = it
            waitFor("window") { has("ready") }
            assertEquals(REPORTS, exists(directory.resolve("crashes/running")), "the run is on record, to be told as a crash where it does not end well")
        }
    }

    /** It ended by itself, and left no run for the next start to call a crash. */
    private fun endedWell(child: TestChild) {
        var code: Int? = null
        waitFor("end of the program") { child.ended()?.also { code = it } != null }
        assertEquals(0, code, "it ended in order")
        assertFalse(exists(directory.resolve("crashes/running")), "its run counts as ended well")
        assertFalse(has("asked"), "the person was not asked")
    }

    @Test
    fun theProgramWritesItsStateAsTheSystemEndsIt() {
        val child = started("works") ?: return
        child.sessionEnds()
        endedWell(child)
        assertEquals("1", said("worked"), "it did its work once")
        assertTrue("x" in said("place"), "its window's place was still known: ${said("place")}")
    }

    @Test
    fun aProgramThatSaysNothingEndsWellToo() {
        if (!ENDS_UNHEARD) return println("skipped: macOS asks a program that says nothing")
        val child = started("silent") ?: return
        child.sessionEnds()
        endedWell(child)
    }

    @Test
    fun aProgramWithWorkThatWouldBeLostIsAskedAndGoesOn() {
        if (!ASKS) return println("skipped: Linux never asks")
        val child = started("holds") ?: return
        child.sessionEnds()
        waitFor("question") { has("asked") }
        platform.posix.usleep(300_000u)
        assertNull(child.ended(), "it goes on")
        assertFalse(has("worked"), "it was not told of an end that did not come")
        // The person saved: it holds nothing up any more.
        Disk.write(directory.resolve("saved"), byteArrayOf(1))
        Disk.delete(directory.resolve("asked"))
        child.sessionEnds()
        endedWell(child)
        assertEquals("1", said("worked"))
    }

    /** The program's standard frame does it all by itself: unsaved work is kept for the next start, and nobody is asked. */
    @Test
    fun runEditorKeepsUnsavedWork() {
        val child = started("editor") ?: return
        child.sessionEnds()
        endedWell(child)
        val runs = Disk.entries(directory.resolve("home/recovery")).filter { it.kind == FileKind.DIRECTORY }
        val kept = runs.flatMap { Disk.entries(it.path) }.map { it.path }
        val copies = kept.filter { it.name.endsWith(".note") }
        assertEquals(1, copies.size, "the unsaved note is kept: $kept")
        assertTrue("written" in Disk.read(copies.single()).decodeToString())
    }

    /** SIGTERM, where the system has it: sent twice, as a launcher that passes it on and the session both do. */
    @Test
    fun aSignalEndsItInOrder() {
        if (!SIGNALS) return println("skipped: Windows has no signals")
        val child = started("works") ?: return
        child.terminate()
        child.terminate()
        endedWell(child)
        assertEquals("1", said("worked"), "it did its work once")
    }

    /** What a program does once its window closed is done on every system, as starting anew in a new version is: a Mac's Quit ended the process before it. */
    @Test
    fun whatFollowsTheWindowIsDone() {
        val child = started("quits") ?: return
        endedWell(child)
        assertTrue(has("after"), "the program went on once its window closed")
    }

    /** An error in what the window composes ends the program with it, and the next start tells of it: no window stays that answers nothing. */
    @Test
    fun anErrorInTheInterfaceEndsTheProgram() {
        val child = started("fails") ?: return
        Disk.write(directory.resolve("fail"), byteArrayOf(1))
        var code: Int? = null
        // Its crash report is written first, which may take the native crash handler up to 65 s on Windows.
        waitFor("end of the program", within = 70) { child.ended()?.also { code = it } != null }
        assertNotEquals(0, code, "it ended with its error")
        if (REPORTS) assertTrue(exists(directory.resolve("crashes/running")), "the next start tells of it")
        assertTrue("on purpose" in child.output(), "it said why")
    }

    /** A window that answers nothing for a while, then does again: every thread's stack is kept, and the run still ends well. */
    @Test
    fun aFreezeIsReportedAsItHappens() {
        if (!REPORTS) return
        val child = started("freezes") ?: return
        Disk.write(directory.resolve("freeze"), byteArrayOf(1))
        var code: Int? = null
        waitFor("end of the program", within = 60) { child.ended()?.also { code = it } != null }
        assertEquals(0, code, child.output())
        val log = Disk.read(directory.resolve("run.log")).decodeToString()
        assertTrue("WARNING the program stopped answering: its window has not answered for 10 seconds" in log, log)
        assertTrue("INFO ${RunEnd.PROGRAM}\n" in log && log.endsWith("INFO the program ended well\n"), log)
        val kept = log.lineSequence().single { "every thread's stack is in " in it }.substringAfter("is in ")
        val report = Disk.read(FilePath.of(kept).resolve("report.txt")).decodeToString()
        assertTrue(report.startsWith("Crash report: the program stopped answering"), report)
        assertFalse(exists(directory.resolve("crashes/running")), "the run itself ended well")
    }

    /** Told once, and work that fails does not keep it from ending. */
    @Test
    fun theProgramIsToldOnce() {
        var told = 0
        val end = SystemEnd(work = { { told++ } }, holding = { "not yet" })
        assertTrue(end.heard)
        assertEquals("not yet", end.holds())
        end.now()
        end.now()
        assertEquals(1, told)
        assertNull(end.holds(), "it ends already")
        assertFalse(SystemEnd().heard)
        assertNull(SystemEnd(holding = { error("cannot say") }).holds())
    }
}

internal fun exists(path: FilePath) = Disk.kind(path) != null

/** The program [SystemEndTest] runs: this test program with this test alone, told by its environment what to do. Nothing in any other run. */
class SystemEndChild {
    @Test
    fun runAsTold() {
        val mode = environment(MODE) ?: return
        val directory = FilePath.of(environment(DIRECTORY)!!)
        fun say(name: String, text: String = "") = Disk.write(directory.resolve(name), text.encodeToByteArray())
        if (mode == "editor") {
            val program = EditorProgram(id = "system-end-test", name = "System end", start = {})
            runEditor(program, emptyArray(), listOf<EditorExtension>(NoteModule()), home = directory.resolve("home"), makeDocuments = { session ->
                session.standardDocuments().also { documents ->
                    session.scope.launch {
                        documents.new(NoteModule.NoteType)
                        while (documents.front !is NoteModule.Note) delay(20)
                        (documents.front as NoteModule.Note).add("written")
                        delay(500)
                        say("ready")
                        whileWaiting(directory)
                    }
                }
            })
        }
        RunCrashes.report("system-end-test", { level, line, _ -> systemFiles.appending(directory.resolve("run.log")).run { append("$level $line\n"); close() } })
        var worked = 0
        runWindow(TITLE, DpSize(400.dp, 300.dp), null, onCloseRequest = { say("asked") }) { window ->
            SideEffect {
                if (mode != "silent") window.onSystemEnd = {
                    say("place", window.place().let { if (it == null) "none" else "${it.width}x${it.height}" })
                    say("worked", "${++worked}")
                }
                if (mode == "holds") window.holdsSystemEnd = { if (exists(directory.resolve("saved"))) null else "Level 3 is not saved" }
            }
            var failing by remember { mutableStateOf(false) }
            if (failing) error("on purpose")
            Box(Modifier.fillMaxSize().background(Color.Red))
            if (mode == "fails") LaunchedEffect(Unit) {
                while (!exists(directory.resolve("fail"))) delay(20)
                failing = true
            }
            LaunchedEffect(Unit) {
                repeat(3) { withFrameNanos {} }
                if (mode == "freezes") launch {
                    while (!exists(directory.resolve("freeze"))) delay(20)
                    // Past the 10 seconds it is given, and the 5 between two times it is asked.
                    platform.posix.sleep(20u)
                    window.quit()
                }
                // The window's place is looked at once its size has settled.
                delay(500)
                say("ready")
                if (mode == "quits") window.quit()
                whileWaiting(directory)
            }
        }
        say("after")
        // As a program does once its window closed.
        if (mode == "freezes" || mode == "quits") RunCrashes.ended()
        platform.posix.exit(0)
    }

    private fun environment(name: String) = platform.posix.getenv(name)?.toKString()

    companion object {
        const val MODE = "TOOLKIT_SYSTEM_END_CHILD"
        const val DIRECTORY = "TOOLKIT_SYSTEM_END_DIRECTORY"
        const val TITLE = "System end test"
    }
}

/** A run of [SystemEndChild], or of the like named [test]: this test program again, with that test alone. */
internal class TestChild(mode: String, private val directory: FilePath, test: String = "SystemEndChild") {
    private val process = checkNotNull(
        ChildProcess.start(
            listOf(testProgram(), "--ktest_filter=com.isycat.editormodule.frame.$test.*"),
            environment = mapOf(
                SystemEndChild.MODE to mode, SystemEndChild.DIRECTORY to directory.text,
                // Where the frame reports its crashes, and marks its run ended well.
                "TOOLKIT_CRASH_DIRECTORY" to directory.resolve("crashes").text,
                // Where a child that names itself this product keeps what is the person's.
                "TOOLKIT_TEST_PREFERENCES_HOME" to directory.resolve("product").text,
            ),
        ),
    ) { "the program did not start" }

    /** Read as it says it: a pipe holds 4 KB on Windows, and a program that says more waits there until it is read. */
    private val said = listOf(process::read, process::readErrors).map { read ->
        CoroutineScope(Dispatchers.Default).async {
            val buffer = ByteArray(8192)
            buildString { while (true) append(buffer.decodeToString(0, read(buffer).takeIf { it > 0 } ?: break)) }
        }
    }

    /** The system ends its session. */
    fun sessionEnds() = endSession(process, directory)

    /** SIGTERM. */
    fun terminate() = terminate(process)

    /** Its exit status once it ended; null while it runs. */
    fun ended(): Int? = process.exitCode

    fun kill() {
        if (process.exitCode == null) {
            process.end()
            process.waitFor()
        }
        runBlocking { said.awaitAll() }
        process.close()
    }

    /** What it said on its output and errors, once it ended. */
    fun output(): String {
        if (process.exitCode == null) process.end()
        return runBlocking { said.awaitAll() }.joinToString("")
    }
}

/** Whether the system asks a program before it ends it, whether it ends one that says nothing without asking it, and whether it has signals. */
internal expect val ASKS: Boolean
internal expect val ENDS_UNHEARD: Boolean
internal expect val SIGNALS: Boolean

/** Whether the frame reports a program's crashes on this system ([RunCrashes]). */
internal expect val REPORTS: Boolean

/** This test program's own file. */
internal expect fun testProgram(): String

/** Ends the session of [child] as the system does: Windows' messages, macOS's Quit with a log-off's reason, SIGTERM on Linux. */
internal expect fun endSession(child: ChildProcess, directory: FilePath)

/** Sends [child] SIGTERM. */
internal expect fun terminate(child: ChildProcess)

/** What the child does while it waits for its end: on macOS it sends itself the session's end when asked to. */
internal expect suspend fun whileWaiting(directory: FilePath)
