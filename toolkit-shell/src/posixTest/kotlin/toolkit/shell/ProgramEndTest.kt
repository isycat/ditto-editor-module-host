@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.native.concurrent.ObsoleteWorkersApi::class)

package toolkit.shell

import kotlin.concurrent.AtomicInt
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import platform.posix.atexit
import platform.posix.flockfile
import platform.posix.getenv
import platform.posix.kill
import platform.posix.printf
import platform.posix.stdout
import platform.posix.usleep

/** How a program ends ([ProgramEnd]), with and without threads that run on: this test program again, as [ProgramEndChild]. */
class ProgramEndTest {
    private class Ended(val status: Int, val said: String, val took: Duration)

    private fun ended(mode: String): Ended {
        val child = checkNotNull(ChildProcess.start(listOf(ownProgram(), "--ktest_filter=toolkit.shell.ProgramEndChild.*"), environment = mapOf(MODE to mode))) { "the program did not start" }
        val started = TimeSource.Monotonic.markNow()
        while (child.exitCode == null) {
            if (started.elapsedNow() > 30.seconds) {
                child.end()
                error("it did not end")
            }
            usleep(10_000u)
        }
        val took = started.elapsedNow()
        val buffer = ByteArray(8192)
        val said = buildString { while (true) append(buffer.decodeToString(0, child.read(buffer).takeIf { it > 0 } ?: break)) }
        return Ended(checkNotNull(child.exitCode), said, took).also { child.close() }
    }

    @Test
    fun aProgramOnItsOwnExitsAsAnyDoes() {
        val end = ended("alone")
        assertEquals(7, end.status, end.said)
        assertTrue("last words" in end.said && "cleaned up" in end.said, end.said)
    }

    @Test
    fun whereThreadsRunOnNothingIsCleanedUpUnderThem() {
        val end = ended("threads")
        assertEquals(7, end.status, end.said)
        assertTrue("last words" in end.said, "its output is written: ${end.said}")
        assertTrue("cleaned up" !in end.said, end.said)
    }

    @Test
    fun whatItStartedIsStoppedThereToo() {
        val end = ended("started")
        assertEquals(7, end.status, end.said)
        val id = checkNotNull(Regex("started (\\d+)").find(end.said)) { end.said }.groupValues[1].toInt()
        val asked = TimeSource.Monotonic.markNow()
        while (kill(id, 0) == 0 && asked.elapsedNow() < 5.seconds) usleep(10_000u)
        assertTrue(kill(id, 0) != 0, "it runs on")
    }

    @Test
    fun aThreadThatHoldsTheOutputHoldsTheEndUpForAMomentAlone() {
        val end = ended("held")
        assertEquals(7, end.status, end.said)
        assertTrue(end.took < 10.seconds, "it took ${end.took}")
    }
}

/** The program [ProgramEndTest] runs: this test program with this test alone. Nothing in any other run. */
class ProgramEndChild {
    @Test
    fun runAsTold() {
        val mode = getenv(MODE)?.toKString() ?: return
        atexit(staticCFunction<Unit> { printf("cleaned up\n") })
        if (mode != "alone") ProgramEnd.threadsRunOn()
        if (mode == "started") {
            OwnProcesses.contain()
            println("started ${checkNotNull(ChildProcess.start(listOf("/bin/sleep", "60"))).id}")
        }
        if (mode == "held") {
            val held = AtomicInt(0)
            Worker.start().execute(TransferMode.SAFE, { held }) {
                flockfile(stdout)
                it.value = 1
                while (true) usleep(100_000u)
            }
            while (held.value == 0) usleep(1_000u)
        } else {
            printf("last words\n")
        }
        ProgramEnd.now(7)
    }
}

private const val MODE = "TOOLKIT_PROGRAM_END_CHILD"

/** This test program's own file. */
internal expect fun ownProgram(): String
