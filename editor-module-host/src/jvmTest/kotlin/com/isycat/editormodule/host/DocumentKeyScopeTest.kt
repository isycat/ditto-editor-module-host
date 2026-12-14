package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.SaveOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.appshell.keys.KeyScope
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The key scopes on follow the document in front: its own scope ([EditorDocument.keyScope]), a document's by default,
 * after the modules' own on now and before [KeyScope.EVERYWHERE].
 */
class DocumentKeyScopeTest {
    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private class Plain(override val title: String, override val keyScope: KeyScope = KeyScope.DOCUMENT) : EditorDocument {
        override val file: FilePath? = null
        override val dirty = false
        override val undo = toolkit.ui.model.UndoStack()
        override suspend fun saveAndWait(): SaveOutcome = SaveOutcome.Saved
        override fun perform(command: Command): Boolean = false

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    @Test
    fun theScopesOnAreTheModulesThenTheDocumentInFrontsOwnThenEverywhere() {
        var tool = false
        val extensions = HostExtensions().apply { keyScope(KeyScope.TOOL) { tool } }
        val state = HostDocuments("Notes", extensions, Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        assertEquals(listOf(KeyScope.EVERYWHERE), state.keyScopesOn(), "nothing in front")
        val environment = Plain("Main", KeyScope.VIEW)
        state.show(environment)
        assertEquals(listOf(KeyScope.VIEW, KeyScope.EVERYWHERE), state.keyScopesOn(), "the view's keys, never a document's")
        tool = true
        assertEquals(listOf(KeyScope.TOOL, KeyScope.VIEW, KeyScope.EVERYWHERE), state.keyScopesOn())
        state.show(Plain("Notes"))
        assertEquals(listOf(KeyScope.TOOL, KeyScope.DOCUMENT, KeyScope.EVERYWHERE), state.keyScopesOn())
    }
}
