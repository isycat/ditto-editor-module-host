package com.isycat.editormodule.host

import toolkit.files.filePath
import toolkit.files.FilePath
import com.isycat.editormodule.sample.NoteModule
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.ui.EditorTheme
import toolkit.ui.Label
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * A program on the host's core alone, drawing its title, tabs and undo its own way, with none of the standard look
 * (editor-module-frame) on its class path: a module's documents open as its tabs, and its own undo undoes their edits.
 */
@OptIn(ExperimentalTestApi::class)
class OwnLookTest {
    private val scratch: Path = Files.createTempDirectory("own-look")

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    @Test
    fun theStandardLookIsNotOnTheClassPath() {
        assertFailsWith<ClassNotFoundException> { Class.forName("com.isycat.editormodule.frame.HostScreenKt") }
    }

    @Test
    fun aProgramDrawsItsOwnTitleTabsAndUndoOverTheCore() = runComposeUiTest {
        val documents = HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        val shopping = scratch.resolve("Shopping.note").also { Files.writeString(it, "note: eggs") }
        val plans = scratch.resolve("Plans.note").also { Files.writeString(it, "note:") }
        setContent {
            EditorTheme {
                Column {
                    Label("My notes: ${documents.front?.title ?: "none"}")
                    Row {
                        for (document in documents.documents) Label("[${document.title}]", Modifier.clickable { documents.show(document) })
                        Label("Back", Modifier.clickable { perform(documents, Command.UNDO) })
                    }
                    documents.front?.Content(Modifier)
                }
            }
        }
        documents.open(shopping.filePath)
        documents.open(plans.filePath)
        waitForIdle()
        onNodeWithText("My notes: Plans.note").assertExists()
        onNodeWithText("[Shopping.note]").performClick()
        waitForIdle()
        onNodeWithText("My notes: Shopping.note").assertExists()
        val note = documents.front as NoteModule.Note
        note.add("milk")
        onNodeWithText("Back").performClick()
        waitForIdle()
        assertEquals("note: eggs", note.text)
    }
}
