package com.isycat.editormodule.host

import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.text.loc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A program's own commands, acting whatever document is in front, as a game editor's Play ([HostDocuments.runs]). */
class ProgramCommandsTest {
    private val play = Command("play", "Play", "Runs the game", "Game", emptyList())
    private val other = Command("other", "Other", "Nothing here runs it", "Game", emptyList())

    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
        override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? = null
    }

    private inner class Program : HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined),
        platform = DesktopHost(Dispatchers.Unconfined),
    ) {
        var played = 0
        var newEnvironments = 0

        override val ownCommands = setOf(Command.NEW)

        override fun runs(command: Command): Boolean = when (command) {
            play -> true.also { played++ }
            Command.NEW -> true.also { newEnvironments++ }
            else -> false
        }
    }

    @Test
    fun theProgramRunsItsCommandsWhateverIsInFront() {
        val program = Program()
        assertTrue(perform(program, play))
        assertTrue(program.new(NoteModule.NoteType))
        assertTrue(perform(program, play))
        assertEquals(2, program.played)
        assertFalse(perform(program, other))
    }

    @Test
    fun aCommandTheProgramOwnsRunsInPlaceOfTheHostsAndItsMenuRowSaysItsWords() {
        val program = Program()
        assertTrue(perform(program, Command.NEW))
        assertEquals(1, program.newEnvironments)
        val row = hostMenu(program, EditorProgram("notes", "Notes", start = {}), {}).first()
        assertEquals(Command.NEW.title.loc, row.label)
        row.action()
        assertEquals(2, program.newEnvironments)
    }

    @Test
    fun aCommandTheProgramWordsItselfIsSaidInItsWordsOverItsKeymaps() {
        val home = object : HostDocuments(
            "Notes", HostExtensions.of(emptyList()), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined),
            platform = DesktopHost(Dispatchers.Unconfined),
        ) {
            override val ownCommands = setOf(Command.NEW.worded("New project…"), Command.OPEN.worded("Open project…"))
            override fun runs(command: Command): Boolean = command in ownCommands
        }
        val rows = hostMenu(home, EditorProgram("notes", "Notes", start = {}), {}).map { it.label }
        assertTrue("New project…" in rows && "Open project…" in rows, "$rows")
    }
}
