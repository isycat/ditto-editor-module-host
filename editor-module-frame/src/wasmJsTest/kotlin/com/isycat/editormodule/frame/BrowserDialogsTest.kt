package com.isycat.editormodule.frame

import com.isycat.editormodule.host.HostPlatform
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import toolkit.files.FileStore

/** A page's questions of where to open, save and work: the origin's files to pick from, and the answer typed or picked. */
class BrowserDialogsTest {
    private val files = listOf("/notes/Shopping.note", "/notes/Plans.NOTE", "/pictures/cat.png").map(FilePath::of)

    private val platform = object : HostPlatform {
        override val files: FileStore get() = error("not read")
        override val opening: CoroutineContext = Dispatchers.Unconfined
        override suspend fun filesOf(directory: FilePath, going: () -> Boolean) = this@BrowserDialogsTest.files
        override fun reveal(file: FilePath, failed: (String) -> Unit) = failed("none")
        override fun documentsDirectory() = FilePath.of("/")
        override fun finish(work: suspend () -> Unit) = Unit
    }

    @Test
    fun openOffersTheFilesOfItsTypesAndGivesTheOnePicked() = runTest {
        val dialogs = BrowserDialogs(platform)
        val answer = async(start = CoroutineStart.UNDISPATCHED) { dialogs.openFile("Open", null, listOf("*.note"), "notes") }
        val asked = dialogs.asked!!
        assertEquals(listOf("/notes/Shopping.note", "/notes/Plans.NOTE"), asked.choices.map { it.text })
        asked.answer.complete(asked.choices[1])
        assertEquals(FilePath.of("/notes/Plans.NOTE"), answer.await())
        assertNull(dialogs.asked, "the question goes once answered")
    }

    @Test
    fun aDirectoryIsChosenAmongThoseHoldingFilesAndTheRoot() = runTest {
        val dialogs = BrowserDialogs(platform)
        val answer = async(start = CoroutineStart.UNDISPATCHED) { dialogs.chooseDirectory("Open a directory", null) }
        val asked = dialogs.asked!!
        assertEquals(listOf("/", "/notes", "/pictures"), asked.choices.map { it.text })
        asked.answer.complete(null)
        assertNull(answer.await(), "cancelled")
    }
}
