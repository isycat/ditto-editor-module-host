package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.SaveType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.files.filePath
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A project opened by its head file is its directory's document: it stands once under Recent, and is open once. */
class OpenedByItsHeadFileTest {
    private val scratch = Files.createTempDirectory("head-file")
    private val project = scratch.resolve("Lamp").also { Files.createDirectory(it) }
    private val head = project.resolve("project.design").also { Files.writeString(it, "lamp") }
    private var read = 0
    private var closed = 0

    private inner class Design(override val file: FilePath) : EditorDocument {
        override val title = file.name
        override val dirty = false
        override val undo = null
        override fun close() { closed++ }

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    private val module = object : EditorExtension {
        override val id = "test.design"
        override val name = "Designs"
        override val apiVersion = EditorModuleApi.VERSION

        override fun install(host: EditorExtensionHost) = host.files(object : FileDocumentType {
            override val id = "test.design.file"
            override val name = "design"
            override val icon = toolkit.ui.Icons.File
            override val extensions = listOf("design")
            override val saveTypes = listOf(SaveType("Project", emptyList(), ""))
            override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument {
                read++
                return Design(if (file.name == "project.design") file.parent!! else file)
            }
        })
    }
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val documents = HostDocuments("Designs", HostExtensions.of(listOf(module)), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    @Test
    fun openedAgainByEitherItComesForwardAndIsNotReadAgain() {
        documents.open(head.filePath)
        documents.open(head.filePath)
        documents.open(project.filePath)
        assertEquals(1, documents.documents.size)
        assertEquals(1, read)
        assertEquals(listOf(project.filePath), documents.recent)
    }

    @Test
    fun openAsItsDirectoryItIsTheSameByItsHeadFile() {
        documents.open(project.filePath)
        val first = documents.front
        documents.open(head.filePath)
        assertEquals(listOf(first), documents.documents.toList())
        assertEquals(1, closed, "the one read for its head file goes again")
        assertEquals(listOf(project.filePath), documents.recent)
        documents.close(first!!)
        documents.open(head.filePath)
        assertEquals(1, documents.documents.size, "closed, it opens anew")
        assertEquals(3, read)
    }
}
