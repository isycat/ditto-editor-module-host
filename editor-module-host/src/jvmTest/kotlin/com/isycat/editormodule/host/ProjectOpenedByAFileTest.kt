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
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** A project is one document, and one of the recent ones, whether it is opened by its directory or by the file at its head. */
class ProjectOpenedByAFileTest {
    private val scratch: Path = Files.createTempDirectory("host-project")
    private var reads = 0
    private var closed = 0

    private inner class Project(override val file: FilePath) : EditorDocument {
        override val title get() = file.name
        override val dirty = false
        override val undo = null
        override fun close() {
            closed++
        }

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    private inner class Projects : EditorExtension {
        override val id = "test.projects"
        override val name = "Projects"
        override val apiVersion = EditorModuleApi.VERSION

        override fun install(host: EditorExtensionHost) = host.files(object : FileDocumentType {
            override val id = "test.project"
            override val name = "project"
            override val icon = toolkit.ui.Icons.File
            override val extensions = listOf("head")
            override val saveTypes = listOf(SaveType("Project directory", emptyList()))
            override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument {
                reads++
                return Project(if (file.name.endsWith(".head")) file.parent!! else file)
            }
        })
    }

    private fun documents() = HostDocuments(
        "Projects", HostExtensions.of(listOf(Projects())), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )

    private fun project(name: String): Pair<FilePath, FilePath> {
        val directory = Files.createDirectories(scratch.resolve(name))
        return directory.filePath to Files.writeString(directory.resolve("project.head"), "x").filePath
    }

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    @Test
    fun openedByItsHeadItIsNotedAsItsDirectoryAndReadOnce() {
        val (lamp, head) = project("lamp")
        val documents = documents()
        documents.open(head)
        val open = documents.front
        assertEquals(listOf(lamp), documents.recent, documents.problem)
        documents.open(project("other").first)
        documents.open(head)
        assertSame(open, documents.front)
        documents.open(lamp)
        assertSame(open, documents.front)
        assertEquals(2, reads)
        assertEquals(listOf("lamp", "other"), documents.recent.map { it.name })
    }

    @Test
    fun openedByItsHeadOnceItsDirectoryIsOpenItComesForward() {
        val (lamp, head) = project("lamp")
        val documents = documents()
        documents.open(lamp)
        val open = documents.front
        documents.open(project("other").first)
        documents.open(head)
        assertSame(open, documents.front)
        assertEquals(2, documents.documents.size)
        assertEquals(1, closed, "the one read for nothing")
        documents.open(head)
        assertEquals(3, reads)
        assertEquals(listOf("lamp", "other"), documents.recent.map { it.name })
    }
}
