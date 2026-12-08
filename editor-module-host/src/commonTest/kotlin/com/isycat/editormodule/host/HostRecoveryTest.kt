package com.isycat.editormodule.host

import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Work kept against a crash, over any platform's files: a run that ended leaves it, the next run takes it once. */
class HostRecoveryTest {
    private val directory = FilePath.of("/recovery")

    @Test
    fun workARunThatEndedLeftIsTakenByOneRunAlone() = runTest {
        val files = MemoryFiles()
        val crashed = HostRecovery(directory, files, Runs.ended("crashed"))
        val copy = FilePath.of("/recovery/crashed/1.note")
        files.write(copy, "note: kept".encodeToByteArray())
        crashed.noted(copy, FilePath.of("/notes/kept.note"), "kept.note", "test.note")

        val next = HostRecovery(directory, files, Runs.ended("next"))
        val left = next.left()
        assertEquals(listOf("kept.note"), left.map { it.title })
        assertEquals(FilePath.of("/notes/kept.note"), left.single().file)
        val taken = next.claim(left)
        assertEquals(FilePath.of("/recovery/next/claimed-crashed/1.note"), taken.single().copy)
        assertEquals("note: kept", files.read(taken.single().copy).decodeToString())
        val another = HostRecovery(directory, files, Runs.ended("another"))
        assertTrue(another.claim(left).isEmpty(), "work one run took is not another's")
        next.release(taken)
        next.close()
        assertTrue(files.files.isEmpty(), "nothing left once it is opened again and the run quits")
    }
}
