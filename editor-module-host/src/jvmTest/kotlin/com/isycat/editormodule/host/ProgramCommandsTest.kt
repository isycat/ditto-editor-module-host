package com.isycat.editormodule.host

import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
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

        override fun runs(command: Command): Boolean = (command == play).also { if (it) played++ }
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
}
