package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.SaveOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A document that writes its own files, saved where Save as chose, as an environment writing its assets beside it. */
class SaveItselfElsewhereTest {
    private val chosen = FilePath.of("chosen.level")

    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = chosen
        override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? = null
    }

    private class Environment : EditorDocument {
        override var file: FilePath? = null
        override val untitled get() = file == null
        override val title get() = file?.name ?: "Untitled"
        override val dirty get() = file == null
        override val undo: toolkit.ui.model.DocumentHistory? = null

        override suspend fun saveAndWait(file: FilePath): SaveOutcome {
            this.file = file
            return SaveOutcome.Saved
        }

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    @Test
    fun saveAsHandsItTheFileChosen() {
        val state = HostDocuments("Levels", HostExtensions(), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        val environment = Environment()
        state.pin(environment)
        var saved = false
        state.save(environment) { saved = true }
        assertEquals(chosen, environment.file)
        assertEquals(true, saved)
        assertNull(state.problem)
    }

    /** Never saved and with nothing of its own changed, it saves itself where it saves (its assets alone), asking nowhere. */
    private class Unchanged : EditorDocument {
        var saves = 0
        override val file: FilePath? = null
        override val title = "Untitled"
        override val dirty = false
        override val undo: toolkit.ui.model.DocumentHistory? = null

        override suspend fun saveAndWait(): SaveOutcome {
            saves++
            return SaveOutcome.Saved
        }

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    @Test
    fun oneWithNoFileThatIsNotUntitledSavesItself() {
        val state = HostDocuments("Levels", HostExtensions(), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        val environment = Unchanged()
        state.pin(environment)
        state.save(environment)
        assertEquals(1, environment.saves)
        assertNull(state.problem)
    }

    /** As a new plant with nothing changed: no file, not untitled, and able to save where it is told. */
    private class New : EditorDocument {
        override var file: FilePath? = null
        override val title = "Untitled"
        override val dirty = false
        override val undo: toolkit.ui.model.DocumentHistory? = null

        override suspend fun saveAndWait(): SaveOutcome = SaveOutcome.Saved

        override suspend fun saveAndWait(file: FilePath): SaveOutcome {
            this.file = file
            return SaveOutcome.Saved
        }

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    @Test
    fun saveAsOnANewOneWithNothingChangedSavesToTheFileChosen() {
        val state = HostDocuments("Levels", HostExtensions(), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        val new = New()
        state.pin(new)
        state.saveAs(new)
        assertEquals(chosen, new.file)
        assertNull(state.problem)
    }

    @Test
    fun saveAsOnOneThatSavesNowhereElseSaysSo() {
        val state = HostDocuments("Levels", HostExtensions(), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        val environment = Unchanged()
        state.pin(environment)
        var saved = false
        state.saveAs(environment) { saved = true }
        assertEquals(false, saved)
        assertEquals(true, state.problem != null, "nothing written is said")
    }
}
