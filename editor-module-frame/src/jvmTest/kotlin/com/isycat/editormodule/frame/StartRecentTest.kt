package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.Preferences
import toolkit.files.filePath
import toolkit.ui.EditorTheme
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A file opened lately that is gone, on the host's start page. */
@OptIn(ExperimentalTestApi::class)
class StartRecentTest {
    private val scratch = Files.createTempDirectory("start-recent")
    private val preferences = Preferences(scratch.resolve("preferences"))

    private fun documents() = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), WindowDialogs, CoroutineScope(Dispatchers.Unconfined), preferences = preferences, platform = DesktopHost(Dispatchers.Unconfined),
    )

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    @Test
    fun oneMissingSaysSoUntilItIsTakenOut() = runComposeUiTest {
        val (here, gone) = listOf("Here.note", "Gone.note").map { name -> scratch.resolve(name).also { Files.writeString(it, "note: eggs") } }
        documents().run { open(here.filePath); open(gone.filePath) }
        val state = documents()
        setContent { EditorTheme { Box(Modifier.size(1000.dp, 700.dp)) { HostStart(state, EditorProgram("notes", "Notes")) } } }
        onNodeWithText("Gone.note").assertExists()
        onNodeWithText("Find it").assertDoesNotExist()
        // Deleted while the program runs: seen as it is not opened.
        Files.delete(gone)
        onNodeWithText("Gone.note").performClick()
        waitForIdle()
        onNodeWithText("Find it").assertExists()
        onNodeWithText("Remove").performClick()
        waitForIdle()
        onNodeWithText("Gone.note").assertDoesNotExist()
        assertEquals(listOf(here.filePath), state.recentKept.map { it.file })
    }

    @Test
    fun aRightClickTakesOneOut() = runComposeUiTest {
        val (here, other) = listOf("Here.note", "Other.note").map { name -> scratch.resolve(name).also { Files.writeString(it, "note: eggs") } }
        documents().run { open(here.filePath); open(other.filePath) }
        val state = documents()
        setContent { EditorTheme { Box(Modifier.size(1000.dp, 700.dp)) { HostStart(state, EditorProgram("notes", "Notes")) } } }
        onNodeWithText("Other.note").performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText("Show in the file manager").assertExists()
        onNodeWithText("Remove").performClick()
        waitForIdle()
        onNodeWithText("Other.note").assertDoesNotExist()
        assertEquals(listOf(here.filePath), state.recentKept.map { it.file })
        assertEquals(true, Files.exists(other))
    }
}
