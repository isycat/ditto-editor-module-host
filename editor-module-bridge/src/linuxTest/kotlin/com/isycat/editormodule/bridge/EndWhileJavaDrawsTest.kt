@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServicePart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.atexit
import platform.posix.getenv
import platform.posix.realpath
import platform.posix.usleep
import toolkit.shell.ChildProcess
import toolkit.shell.ProgramEnd

/**
 * A native program ends well while a thread of the JVM inside it draws with OpenGL, as a plugin's Java editor does
 * (EDITOR-181). Ended by `exitProcess`, it crashes with Mesa 26.2, which
 * cleans up under that thread, and not with 25.2.
 */
class EndWhileJavaDrawsTest {
    @Test
    fun itEndsWellEachTime() {
        repeat(RUNS) { run ->
            val child = checkNotNull(
                ChildProcess.start(
                    listOf(checkNotNull(realpath("/proc/self/exe", null)).toKString(), "--ktest_filter=com.isycat.editormodule.bridge.EndWhileJavaDrawsChild.*"),
                    environment = mapOf(CHILD to "1"),
                ),
            ) { "the program did not start" }
            val asked = TimeSource.Monotonic.markNow()
            while (child.exitCode == null) {
                if (asked.elapsedNow() > WITHIN) {
                    child.end()
                    error("run $run did not end in $WITHIN")
                }
                usleep(10_000u)
            }
            val buffer = ByteArray(8192)
            val said = buildString { while (true) append(buffer.decodeToString(0, child.read(buffer).takeIf { it > 0 } ?: break)) }
            assertEquals(ENDED, child.exitCode, "run $run: $said")
            child.close()
            if ("no OpenGL" in said) return println("skipped: $said")
        }
    }

    private companion object {
        const val RUNS = 5
        val WITHIN = 60.seconds
    }
}

/** The program [EndWhileJavaDrawsTest] runs: this test program with this test alone. Nothing in any other run. */
class EndWhileJavaDrawsChild {
    @Test
    fun runAsTold() {
        if (getenv(CHILD) == null) return
        // Registered before the JVM's libraries are loaded, so an exit runs it once they have cleaned up: for as long as a
        // large program's exit may take there.
        atexit(staticCFunction<Unit> { usleep(300_000u) })
        val classPath = checkNotNull(getenv("DITTO_BRIDGE_TEST_CLASS_PATH")).toKString().lines()
        val counting = ModuleBridge().service(CountingCodec, ServicePart.Jvm(classPath, COUNTING_IMPLEMENTATION))
        println(runBlocking { counting.draw() })
        ProgramEnd.now(ENDED)
    }
}

private const val CHILD = "DITTO_BRIDGE_TEST_END_CHILD"

/** Its own, as a test program that ran to its end has 0. */
private const val ENDED = 7
