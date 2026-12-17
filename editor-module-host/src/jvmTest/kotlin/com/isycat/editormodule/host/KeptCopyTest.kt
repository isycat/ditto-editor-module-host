package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.TextSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.files.filePath
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A document that writes its own file, and more beside it, is kept against a crash in a form of its own. */
class KeptCopyTest {
    private val scratch = Files.createTempDirectory("host-kept-copy")
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    /** Writes its own file and a second beside it; kept against a crash as both in one text. */
    private class Level(override val file: FilePath, var text: String, var beside: String) : EditorDocument {
        override val title: String get() = file.name
        override var dirty = false
        override val undo: toolkit.ui.model.DocumentHistory? = null
        override fun keptCopy(): DocumentSnapshot = TextSnapshot("$text|$beside") {}

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    private val levels = object : FileDocumentType {
        override val id = "test.level"
        override val name = "Levels"
        override val extensions = listOf("level")
        override val icon = toolkit.ui.Icons.File

        override suspend fun open(context: DocumentContext, file: FilePath) = Level(file, context.files.read(file).decodeToString(), "")

        override suspend fun recover(context: DocumentContext, copy: FilePath, file: FilePath?): EditorDocument {
            val (text, beside) = context.files.read(copy).decodeToString().split('|')
            return Level(file!!, text, beside).also { it.dirty = true }
        }
    }

    private val module = object : EditorExtension {
        override val id = "test.levels"
        override val name = "Levels"
        override val apiVersion = EditorModuleApi.VERSION
        override fun install(host: EditorExtensionHost) = host.files(levels)
    }

    private fun documents(runs: Runs? = null) = HostDocuments(
        "Levels", HostExtensions.of(listOf(module)), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined),
        platform = DesktopHost(Dispatchers.Unconfined),
        recovery = HostRecovery(scratch.resolve("recovery").filePath, files = toolkit.files.SystemFileStore(Dispatchers.Unconfined), runs = runs ?: systemRuns),
    )

    @Test
    fun workBeyondItsOwnFileComesBackWhole() {
        val file = scratch.resolve("Main.level").also { Files.writeString(it, "saved") }
        val crashed = documents(Runs.ended("crashed"))
        crashed.open(file.filePath)
        val level = crashed.front as Level
        assertNull(level.snapshot(), "it writes its own file")
        level.text = "moved"
        level.beside = "painted"
        level.dirty = true
        crashed.keepUnsaved()

        val next = documents()
        assertEquals(listOf("test.level"), next.leftUnsaved.map { it.type })
        assertEquals(file.filePath, next.leftUnsaved.single().file, "kept as its file's work")
        next.openLeftUnsaved()
        val back = next.front as Level
        assertEquals("moved" to "painted", back.text to back.beside)
        assertEquals(file.filePath, back.file)
    }
}
