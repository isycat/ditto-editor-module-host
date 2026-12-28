package com.isycat.editormodule.host

import com.isycat.editormodule.Log
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.files.filePath
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** What was opened lately and is no longer there: kept, marked as missing, found again or taken out. */
class RecentKeptTest {
    private val scratch: Path = Files.createTempDirectory("host-recent")
    private val preferences = Preferences(scratch.resolve("preferences"))

    /** What the dialogs choose, and where they were asked to start. */
    private var chosen: Path? = null
    private var startedIn: FilePath? = null

    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? {
            startedIn = directory
            return chosen?.filePath
        }

        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
        override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? = chosen?.filePath
    }

    private fun documents() = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), preferences = preferences, platform = DesktopHost(Dispatchers.Unconfined),
    )

    private fun note(name: String): Path = scratch.resolve("notes").let(Files::createDirectories).resolve(name).also { Files.writeString(it, "note: eggs") }

    private fun HostDocuments.kept() = recentKept.map { it.file.name to it.missing }

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    @Test
    fun whatIsMissingStaysAndIsBackAsItsDriveIs() {
        val shopping = note("Shopping.note")
        val work = note("Work.note")
        documents().run { open(shopping.filePath); open(work.filePath) }
        val away = scratch.resolve("away")
        Files.move(shopping, away)
        val later = documents()
        assertEquals(listOf("Work.note" to false, "Shopping.note" to true), later.kept())
        assertEquals(listOf(work.filePath), later.recent, "what a program opens")
        // Another opened meanwhile takes nothing from the list.
        later.open(note("Third.note").filePath)
        assertEquals(listOf("Third.note", "Work.note", "Shopping.note"), documents().recentKept.map { it.file.name })
        Files.move(away, shopping)
        later.lookForRecent()
        assertEquals(listOf("Third.note" to false, "Work.note" to false, "Shopping.note" to false), later.kept())
    }

    @Test
    fun oneMissingIsFoundInItsPlaceOrTakenOut() {
        val notes = listOf("One.note", "Two.note", "Three.note").map(::note)
        documents().run { notes.forEach { open(it.filePath) } }
        val moved = scratch.resolve("Renamed.note")
        Files.move(notes[1], moved)
        Files.delete(notes[0])
        val later = documents()
        chosen = null
        later.findRecent(notes[1].filePath)
        assertEquals(listOf("Three.note" to false, "Two.note" to true, "One.note" to true), later.kept(), "as it was, with none chosen")
        assertEquals(notes[1].parent.filePath, startedIn)
        chosen = moved
        later.findRecent(notes[1].filePath)
        assertEquals("Renamed.note", later.front?.title)
        assertEquals(listOf("Renamed.note" to false, "Three.note" to false, "One.note" to true), later.kept())
        later.forgetRecent(notes[0].filePath)
        assertEquals(listOf("Renamed.note", "Three.note"), documents().recentKept.map { it.file.name })
    }

    @Test
    fun aDirectoryMissingStaysToo() {
        val project = Files.createDirectories(scratch.resolve("project"))
        documents().openDirectory(project.filePath)
        val moved = scratch.resolve("project-2")
        Files.move(project, moved)
        val later = documents()
        assertEquals(emptyList(), later.recentDirectories)
        assertEquals(listOf(RecentFile(project.filePath, missing = true)), later.recentDirectoriesKept)
        chosen = moved
        later.findRecentDirectory(project.filePath)
        assertEquals(moved.filePath, later.workspace)
        assertEquals(listOf(moved.filePath), later.recentDirectories)
        later.forgetRecentDirectory(moved.filePath)
        assertEquals(emptyList(), documents().recentDirectoriesKept)
    }
}
