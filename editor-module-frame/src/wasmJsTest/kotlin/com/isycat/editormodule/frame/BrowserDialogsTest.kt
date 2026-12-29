@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.frame

import com.isycat.editormodule.extension.SaveType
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

    /** One file or a project's directory: a file gets its type's ending, a directory none, and an ending typed chooses its type. */
    @Test
    fun savingAsOneOfSeveralTypes() = runTest {
        val file = SaveType("One file", listOf("note"))
        val project = SaveType("Project directory (for git)", emptyList())
        val empty = object : HostPlatform by platform {
            override val files: FileStore = toolkit.files.BrowserFileStore
        }
        for ((type, saved) in listOf(file to "/diary.note", project to "/diary")) {
            val dialogs = BrowserDialogs(empty)
            val answer = async(start = CoroutineStart.UNDISPATCHED) { dialogs.saveAs("Save note", FilePath.of("/diary"), listOf(file, project), type) }
            dialogs.answer(FilePath.of("/diary"))
            val choice = answer.await()!!
            assertEquals(saved, choice.file.text)
            assertEquals(type, choice.type)
        }
    }

    /** The ending goes with the type chosen, whichever type it is of and however often another is chosen. */
    @Test
    fun aNameTakesTheEndingOfTheTypeChosen() {
        val file = SaveType("One file", listOf("note", "old.note"))
        val sheet = SaveType("Sheet", listOf("sheet"))
        val project = SaveType("Project directory (for git)", emptyList())
        val asked = BrowserDialogs.Asked("Save note", "/diary.note", emptyList(), "Save", saves = true, types = listOf(file, sheet, project), type = file)
        assertEquals("/diary", asked.choose(project, "/diary.note"))
        assertEquals(project, asked.type)
        assertEquals("/diary", asked.choose(project, "/diary.NOTE"), "an ending typed while a project was chosen")
        assertEquals("/diary", asked.choose(project, "/diary.old.note"), "the whole of a longer ending")
        assertEquals("/diary.sheet", asked.choose(sheet, "/diary.note"))
        assertEquals("/diary.v2", asked.choose(project, "/diary.v2"), "an ending of no type is the name's own")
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

    @Test
    fun aDirectoryPickedOnTheComputerAnswersAndOneRefusedSaysWhy() = runTest {
        val answers = ArrayDeque<() -> FilePath?>(listOf({ null }, { error("no room") }, { FilePath.of("/computer/project") }))
        val computer = object : ComputerFiles by Computer(emptyList()) {
            override val directories = DirectoriesOpen.IN_PLACE
            override suspend fun pickDirectory(copied: (done: Int, of: Int) -> Unit) = answers.removeFirst()()
        }
        val dialogs = BrowserDialogs(platform, computer)
        val answer = async(start = CoroutineStart.UNDISPATCHED) { dialogs.chooseDirectory("Open a directory", null) }
        dialogs.pickDirectoryFromComputer()
        assertNull(dialogs.asked!!.refused, "cancelled, it still asks")
        dialogs.pickDirectoryFromComputer()
        assertEquals("no room", dialogs.asked!!.refused)
        dialogs.pickDirectoryFromComputer()
        assertEquals("/computer/project", answer.await()?.text)
    }

    @Test
    fun savingOverAFileThereIsAskedOnceMore() = runTest {
        val there = toolkit.files.BrowserFileStore.temporaryDirectory("save").resolve("a.note")
        toolkit.files.BrowserFileStore.write(there, byteArrayOf(1))
        val dialogs = BrowserDialogs(com.isycat.editormodule.host.BrowserHost())
        val answer = async(start = CoroutineStart.UNDISPATCHED) { dialogs.saveFile("Save", there, listOf("*.note"), "notes") }
        dialogs.answer(there.parent!!)
        assertEquals("${there.parent!!.name} is a directory", dialogs.asked!!.refused)
        dialogs.answer(there)
        assertEquals(there, dialogs.asked?.replacing, "still asking")
        dialogs.answer(there)
        assertEquals(there, answer.await())

        val new = async(start = CoroutineStart.UNDISPATCHED) { dialogs.saveFile("Save", there, listOf("*.note"), "notes") }
        dialogs.answer(there.sibling("b.note"))
        assertEquals(there.sibling("b.note"), new.await(), "a new file is not asked about")
    }
}
