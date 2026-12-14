@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import com.isycat.editormodule.host.HostPlatform
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import toolkit.files.FileStore

/** A page's questions of where to open, save and work: the origin's files to pick from, and the answer typed or picked. */
class BrowserDialogsTest {
    private val files = listOf("/notes/Shopping.note", "/notes/Plans.NOTE", "/pictures/cat.png").map(FilePath::of)

    private val platform = object : HostPlatform {
        override val files: FileStore get() = error("not read")
        override val opening: CoroutineContext = Dispatchers.Unconfined
        override suspend fun filesOf(directory: FilePath, going: () -> Boolean) = this@BrowserDialogsTest.files
        override fun reveal(file: FilePath, failed: (String) -> Unit) = failed("none")
        override fun documentsDirectory() = FilePath.of("/")
    }

    @Test
    fun openOffersTheFilesOfItsTypesAndGivesTheOnePicked() = runTest {
        val dialogs = BrowserDialogs(platform)
        val answer = async(start = CoroutineStart.UNDISPATCHED) { dialogs.openFile("Open", null, listOf("*.note"), "notes") }
        val asked = dialogs.asked!!
        assertEquals(listOf("/notes/Shopping.note", "/notes/Plans.NOTE"), asked.choices.map { it.text })
        asked.answer.complete(asked.choices[1])
        assertEquals(FilePath.of("/notes/Plans.NOTE"), answer.await())
        assertNull(dialogs.asked, "the question goes once answered")
    }

    /** A computer whose picker hands over [picked], and that keeps each file at the root under its own name. */
    private class Computer(private val picked: List<String>) : ComputerFiles {
        val kept = mutableListOf<String>()

        override suspend fun pick(patterns: List<String>) = picked.map { ComputerFile(it, it.toJsString()) }

        override suspend fun keep(file: ComputerFile) = FilePath.of("/" + file.name).also { kept += file.name }
    }

    private val noFiles = object : HostPlatform by platform {
        override suspend fun filesOf(directory: FilePath, going: () -> Boolean) = emptyList<FilePath>()
    }

    @Test
    fun openWithNoFilesKeptTakesOnePickedOnTheComputer() = runTest {
        val computer = Computer(listOf("Bracket.note"))
        val dialogs = BrowserDialogs(noFiles, computer)
        val answer = async(start = CoroutineStart.UNDISPATCHED) { dialogs.openFile("Open", null, listOf("*.note"), "notes") }
        assertTrue(dialogs.opening, "an Open with nothing kept still asks, to offer the computer's files")
        dialogs.pickFromComputer()
        assertEquals(FilePath.of("/Bracket.note"), answer.await())
        assertEquals(listOf("Bracket.note"), computer.kept)
    }

    @Test
    fun aDropAnswersOpenWithTheFirstFileOfItsTypes() = runTest {
        val computer = Computer(emptyList())
        val dialogs = BrowserDialogs(platform, computer)
        val answer = async(start = CoroutineStart.UNDISPATCHED) { dialogs.openFile("Open", null, listOf("*.note"), "notes") }
        dialogs.dropped(listOf("cat.png", "Plans.NOTE").map { ComputerFile(it, it.toJsString()) })
        assertEquals(FilePath.of("/Plans.NOTE"), answer.await())
        assertEquals(listOf("Plans.NOTE"), computer.kept, "only the file opened is kept")
    }

    @Test
    fun aFileOfAnotherTypeIsRefusedSayingWhyAndOpenStillAsks() = runTest {
        val computer = Computer(listOf("cat.png"))
        val dialogs = BrowserDialogs(platform, computer)
        val answer = async(start = CoroutineStart.UNDISPATCHED) { dialogs.openFile("Open", null, listOf("*.note"), "notes") }
        dialogs.pickFromComputer()
        assertEquals("cat.png is not a .note file", dialogs.asked?.refused)
        assertTrue(computer.kept.isEmpty(), "nothing refused is kept")
        dialogs.asked!!.answer.complete(null)
        assertNull(answer.await())
    }

    @Test
    fun aKeptFileTakesTheFirstFreeNumberedName() = runTest {
        val taken = setOf("/Bracket.note", "/Bracket 2.note")
        assertEquals(FilePath.of("/Bracket 3.note"), freePath("Bracket.note") { it.text !in taken })
        assertEquals(FilePath.of("/README"), freePath("README") { true })
        assertEquals(".step,.stp", acceptOf(listOf("*.step", "*.stp")))
        assertEquals("", acceptOf(listOf("*.step", "*")))
    }

    @Test
    fun aDirectoryIsChosenAmongThoseHoldingFilesAndTheRoot() = runTest {
        val dialogs = BrowserDialogs(platform)
        val answer = async(start = CoroutineStart.UNDISPATCHED) { dialogs.chooseDirectory("Open a directory", null) }
        val asked = dialogs.asked!!
        assertEquals(listOf("/", "/notes", "/pictures"), asked.choices.map { it.text })
        asked.answer.complete(null)
        assertNull(answer.await(), "cancelled")
    }
}
