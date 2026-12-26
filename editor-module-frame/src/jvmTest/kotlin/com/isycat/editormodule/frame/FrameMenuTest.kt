package com.isycat.editormodule.frame

import com.isycat.editormodule.Log
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostPlatform
import com.isycat.editormodule.host.systemHost
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.text.loc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The frame's menu and quick search offer a download where the platform has them, and nowhere else. */
class FrameMenuTest {
    private class Page(override val downloads: Boolean) : HostPlatform by systemHost {
        override val opening = Dispatchers.Unconfined
        val downloaded = ArrayList<String>()
        override suspend fun download(name: String, bytes: ByteArray) {
            downloaded += name
        }
    }

    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private val program = EditorProgram("notes", "Notes") {}

    private fun state(page: Page) =
        HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = page)

    @Test
    fun aPageOffersADownloadOfTheDocumentInFront() {
        val page = Page(downloads = true)
        val state = state(page)
        fun entry() = frameMenu(state, program) {}.single { it.label == DOWNLOAD_COPY.loc }
        fun found() = frameSearchables(state, program) {}.single { it.title == DOWNLOAD_COPY.loc }
        assertFalse(entry().enabled || found().enabled, "nothing is in front")
        state.new(NoteModule.NoteType)
        val labels = frameMenu(state, program) {}.map { it.label }
        assertEquals("Save as…".loc, labels[labels.indexOf(DOWNLOAD_COPY.loc) - 1])
        assertTrue(entry().enabled)
        entry().action()
        found().run()
        assertEquals(listOf("Untitled.note", "Untitled.note"), page.downloaded)
        state.openPreferences()
        assertFalse(entry().enabled, "Preferences are no document to download")
    }

    @Test
    fun aDesktopOffersNone() {
        val state = state(Page(downloads = false))
        state.new(NoteModule.NoteType)
        assertTrue(frameMenu(state, program) {}.none { it.label == DOWNLOAD_COPY.loc })
        assertTrue(frameSearchables(state, program) {}.none { it.title == DOWNLOAD_COPY.loc })
    }
}
