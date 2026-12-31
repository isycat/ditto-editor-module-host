@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServicePart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.getenv
import platform.posix.getpid
import platform.posix.usleep
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.programDirectory
import toolkit.files.programFile
import toolkit.shell.ChildProcess
import toolkit.shell.OwnProcesses
import toolkit.shell.ProgramEnd

/**
 * What a JVM inside a native program starts for the person (their browser, the program's new version) runs on once the
 * program has ended, though the program's keeper ends all else it started (EDITOR-278).
 */
class OutlivesTheProgramTest {
    @Test
    fun whatTheJvmInsideStartsForThePersonRunsOn() {
        val built = FilePath.of(checkNotNull(getenv("DITTO_BRIDGE_TEST_KEEPER")).toKString())
        val beside = checkNotNull(programDirectory()).resolve("toolkit-keeper")
        val said = Disk.temporaryDirectory("outlives").resolve("said")
        assertEquals(0, platform.posix.system("cp \"$(find '${built.text}' -name toolkit-keeper -type f | head -1)\" '${beside.text}' && chmod +x '${beside.text}'"), "the keeper is beside the program")
        try {
            val child = checkNotNull(
                ChildProcess.start(
                    listOf(checkNotNull(programFile()).text, "--ktest_filter=com.isycat.editormodule.bridge.OutlivesTheProgramChild.*"),
                    environment = mapOf(SAYS to said.text),
                ),
            ) { "the program did not start" }
            val asked = TimeSource.Monotonic.markNow()
            while (child.exitCode == null) {
                if (asked.elapsedNow() > 60.seconds) {
                    child.end()
                    error("it did not end")
                }
                usleep(10_000u)
            }
            val buffer = ByteArray(8192)
            val out = buildString { while (true) append(buffer.decodeToString(0, child.read(buffer).takeIf { it > 0 } ?: break)) }
            assertEquals(ENDS_WITH, child.exitCode, out)
            child.close()
            val ended = TimeSource.Monotonic.markNow()
            while (Disk.kind(said) != FileKind.FILE && ended.elapsedNow() < 10.seconds) usleep(10_000u)
            assertTrue(Disk.kind(said) == FileKind.FILE, "what it started for the person ended with it: $out")
        } finally {
            Disk.delete(beside)
            Disk.delete(said)
            Disk.delete(checkNotNull(said.parent))
        }
    }
}

/** The program [OutlivesTheProgramTest] runs: this test program with this test alone. Nothing in any other run. */
class OutlivesTheProgramChild {
    @Test
    fun runAsTold() {
        val says = getenv(SAYS)?.toKString() ?: return
        OwnProcesses.contain()
        println("the program is ${getpid()}")
        val classPath = checkNotNull(getenv("DITTO_BRIDGE_TEST_CLASS_PATH")).toKString().lines()
        val counting = ModuleBridge().service(CountingCodec, ServicePart.Jvm(classPath, COUNTING_IMPLEMENTATION))
        // Says something only well after the program and all it kept have ended.
        check(runBlocking { counting.startApart(listOf("/bin/sh", "-c", "sleep 3; echo here > '$says'")) }) { "it was not started" }
        // Long enough for the keeper to have seen it, were it one of the program's.
        usleep(1_000_000u)
        ProgramEnd.now(ENDS_WITH)
    }
}

private const val SAYS = "DITTO_BRIDGE_TEST_OUTLIVES"

private const val ENDS_WITH = 7
