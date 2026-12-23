package com.isycat.editormodule.frame

import com.isycat.editormodule.host.EditorProgram
import toolkit.crash.CrashReport
import toolkit.crash.Crashes
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a program that catches its crashes ([catchCrashes]) leaves of a run, each a process of its own ([CrashingProgram]). */
class ProgramCrashesTest {
    private val reports: Path = Files.createTempDirectory("program-crashes")

    @AfterTest
    fun cleanUp() {
        reports.toFile().deleteRecursively()
    }

    private fun run(end: String): String {
        val process = ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Dtoolkit.crash.directory=$reports",
            "-cp", System.getProperty("java.class.path"), CrashingProgram::class.java.name, end,
        ).redirectErrorStream(true).start()
        val said = process.inputStream.bufferedReader().readText()
        check(process.waitFor(60, TimeUnit.SECONDS)) { "it never ended: $said" }
        return said
    }

    @Test
    fun aFailureThatEndsItIsShownByItsNextStart() {
        run("fails")
        val said = run("starts")
        assertTrue("unseen: java.lang.IllegalStateException: on purpose" in said, said)
    }

    @Test
    fun anExceptionItLivesOnAfterIsKeptAsARecordAFewTimesAndStillHandledAsBefore() {
        val said = run("throws")
        assertEquals(20, Regex("before: on purpose").findAll(said).count(), said)
        val kept = CrashReport.list(reports)
        assertEquals(5, kept.size)
        assertTrue(kept.all { it.seen && it.summary == "java.lang.IllegalStateException: on purpose" }, kept.toString())
    }

    @Test
    fun aRunThatEndsWellLeavesNothing() {
        run("starts")
        assertTrue(File(reports.toString()).list().isNullOrEmpty())
    }
}

/** The program [ProgramCrashesTest] runs. */
object CrashingProgram {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args[0] == "throws") Thread.setDefaultUncaughtExceptionHandler { _, failure -> println("before: ${failure.message}") }
        catchCrashes(EditorProgram("crashing", "Crashing") {})
        when (args[0]) {
            "fails" -> {
                Crashes.exception(Thread.currentThread(), IllegalStateException("on purpose"))
                kotlin.system.exitProcess(1)
            }
            "throws" -> repeat(20) { Thread { error("on purpose") }.apply { start() }.join() }
            else -> for (report in Crashes.unseen()) println("unseen: ${report.summary}")
        }
        Crashes.ended()
    }
}
