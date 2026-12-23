package com.isycat.editormodule.host

import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import toolkit.files.FilePath
import java.lang.ref.WeakReference
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The documents of a project whose scope ended, on any thread, leave memory though the program goes on (EDITOR-47). */
class EndedDocumentsTest {
    private val directory = Files.createTempDirectory("ended-documents")
    private val settings = HostSettings(null, Command.STANDARD, EditorProgram.SCOPES)
    private val extensions = HostExtensions()
    private val log = Log()
    private val recovery = HostRecovery(FilePath.of(directory.toString()), runs = Runs.ended("run"))

    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private class Page : EditorDocument {
        override val file = FilePath.of("/pages/one.page")
        override val title = "one.page"
        override val dirty = true
        override val undo = null
        override fun snapshot() = com.isycat.editormodule.extension.TextSnapshot("work") {}

        @androidx.compose.runtime.Composable
        override fun Content(modifier: androidx.compose.ui.Modifier) {}
    }

    /** A project opened and worked in: its documents, held by nothing here, and what ends it. */
    private fun project(): Pair<WeakReference<HostDocuments>, CoroutineScope> {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        val documents = HostDocuments("Notes", extensions, log, dialogs, scope, settings = settings, platform = DesktopHost(Dispatchers.Unconfined), recovery = recovery)
        documents.show(Page())
        documents.keepUnsaved()
        return WeakReference(documents) to scope
    }

    private fun collected(documents: WeakReference<HostDocuments>): HostDocuments? {
        repeat(50) {
            System.gc()
            if (documents.get() == null) return null
            Thread.sleep(20)
        }
        return documents.get()
    }

    @Test
    fun aProjectWhoseScopeEndedLeavesMemory() {
        try {
            val (documents, scope) = project()
            System.gc()
            assertNotNull(documents.get(), "held while its project is open")
            thread { scope.cancel() }.join()
            assertNull(collected(documents), "held though its project is closed")
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}
