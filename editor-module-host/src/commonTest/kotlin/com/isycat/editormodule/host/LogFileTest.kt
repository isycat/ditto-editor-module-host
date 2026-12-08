package com.isycat.editormodule.host

import com.isycat.editormodule.Log
import com.isycat.editormodule.LogFile
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The console kept in a platform's files, the same on every target: each message as it is said, a file a run, the newest runs kept. */
class LogFileTest {
    private val directory = FilePath.of("/logs")

    @Test
    fun eachMessageIsKeptAsItIsSaidAndARepeatOnceItEnds() = runTest {
        val files = MemoryFiles()
        val file = LogFile(directory, "editor", "7", files, this)
        val log = Log(file = file)
        log.info("Opened Feature tour")
        log.error("The sky failed", IllegalStateException("no table"))
        repeat(3) { log.warning("A cell is missing") }
        log.info("Stopped playing")
        // Kept as it was said, before anything waits.
        val lines = files.read(file.file).decodeToString().lines()
        file.close()
        assertTrue(file.file.name.startsWith("editor-") && file.file.name.endsWith("-7.log"), file.file.name)
        assertTrue(Regex("""\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3} INFO Opened Feature tour""").matches(lines[0]), lines[0])
        assertTrue(lines[1].endsWith(" ERROR The sky failed"), lines[1])
        assertTrue(lines[2].startsWith("    ") && "IllegalStateException: no table" in lines[2], lines[2])
        assertEquals(1, lines.count { it.endsWith("WARNING A cell is missing") })
        assertTrue(lines.any { "3 times in all" in it }, lines.joinToString("\n"))
        assertTrue(lines.last { it.isNotEmpty() }.endsWith(" INFO Stopped playing"))
    }

    @Test
    fun theNewestRunsAreKeptAndARunsFileStopsAtItsSize() = runTest {
        val files = MemoryFiles()
        for (n in 10..14) files.write(directory.resolve("editor-20261101-0000$n-1.log"), "an earlier run\n".encodeToByteArray())
        files.write(directory.resolve("plants-20261101-000000-1.log"), "another program's\n".encodeToByteArray())
        val file = LogFile(directory, "editor", "7", files, this, maxBytes = 200, kept = 3)
        testScheduler.advanceUntilIdle()
        val names = files.entries(directory).map { it.path.name }.sorted()
        assertEquals(listOf("editor-20261101-000013-1.log", "editor-20261101-000014-1.log", file.file.name, "plants-20261101-000000-1.log").sorted(), names)
        repeat(20) { file.write(Log.Level.INFO, "a line said again and again") }
        file.close()
        val text = files.read(file.file).decodeToString()
        assertTrue(text.length < 400, "${text.length} characters")
        assertTrue("is not kept" in text.lines().last { it.isNotEmpty() })
    }
}
