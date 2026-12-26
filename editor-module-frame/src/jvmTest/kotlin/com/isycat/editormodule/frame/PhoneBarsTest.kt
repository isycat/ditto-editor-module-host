package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.files.filePath
import toolkit.ui.EditorTheme
import toolkit.ui.InterfaceLook
import toolkit.ui.UNDO_STEPS_TAG
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A program that opened under 600 wide: the front document's name lists them all, and undo and redo are in a bar at the foot. */
@OptIn(ExperimentalTestApi::class)
class PhoneBarsTest {
    private val scratch: Path = Files.createTempDirectory("phone-bars")
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )
    private val program = EditorProgram("notes", "Notes", barStart = { BasicText("Building") }) { toolkit.ui.Label("Start a note") }

    @AfterTest
    fun putBack() {
        InterfaceLook.opens(Dp.Infinity)
        scratch.toFile().deleteRecursively()
    }

    private fun open(name: String): NoteModule.Note {
        state.open(scratch.resolve(name).also { Files.writeString(it, "note: eggs") }.filePath)
        return state.front as NoteModule.Note
    }

    private fun ComposeUiTest.shows(width: Dp) {
        InterfaceLook.opens(width)
        setContent { EditorTheme { Box(Modifier.size(width, 760.dp)) { HostScreen(state, program, null, onSearch = {}) } } }
        waitForIdle()
    }

    @Test
    fun theNameListsTheDocumentsAndEndsInNew() = runComposeUiTest {
        open("Shopping.note")
        val second = open("Travel.note")
        shows(390.dp)
        onNodeWithText("Shopping.note").assertDoesNotExist()
        onNodeWithContentDescription("Open documents").performClick()
        onNodeWithText("Shopping.note").performClick()
        waitForIdle()
        assertEquals("Shopping.note", state.front?.title)
        onNodeWithContentDescription("Open documents").performClick()
        onNodeWithContentDescription("Close Travel.note").performClick()
        waitForIdle()
        assertEquals(false, second in state.documentsIn(null))
        onNodeWithText("New").performClick()
        waitForIdle()
        assertNull(state.front)
        onNodeWithText("Start a note").assertExists()
        onNodeWithText("Home").assertExists()
    }

    @Test
    fun theStartIsTheMenusFirstEntry() = runComposeUiTest {
        open("Shopping.note")
        shows(390.dp)
        onNodeWithContentDescription("The menu: new, open, save and close").performClick()
        waitForIdle()
        onNodeWithTag("$HOST_MENU_TAG:0").assertTextContains("Home")
        onNodeWithTag("$HOST_MENU_TAG:0").performClick()
        waitForIdle()
        assertNull(state.front)
    }

    @Test
    fun undoIsAtTheFootAndALongPressListsItsSteps() = runComposeUiTest {
        val note = open("Shopping.note")
        note.add("milk")
        note.add("bread")
        note.add("tea")
        shows(390.dp)
        val undo = onNodeWithTag(UNDO_STEPS_TAG)
        assertEquals(760.dp - 64.dp + (64.dp - 48.dp) / 2, undo.getBoundsInRoot().top)
        onNodeWithText("Building").assertExists()
        undo.performClick()
        waitForIdle()
        assertEquals("note: eggs milk bread", note.text)
        undo.performTouchInput { longClick() }
        waitForIdle()
        onNodeWithTag("$UNDO_STEPS_TAG:1").performClick()
        waitForIdle()
        assertEquals("note: eggs", note.text)
    }

    @Test
    fun aWiderWindowHasItsTabsAndNoBarAtTheFoot() = runComposeUiTest {
        open("Shopping.note")
        open("Travel.note")
        shows(700.dp)
        onNodeWithText("Shopping.note").assertExists()
        onNodeWithContentDescription("Open documents").assertDoesNotExist()
        assertEquals(true, onNodeWithTag(UNDO_STEPS_TAG).getBoundsInRoot().bottom <= 40.dp)
    }
}
