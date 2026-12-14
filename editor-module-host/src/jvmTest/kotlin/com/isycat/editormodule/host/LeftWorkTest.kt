package com.isycat.editormodule.host

import com.isycat.editormodule.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals

/** Work a program kept against a crash itself is offered back with the host's, and opened or let go with it. */
class LeftWorkTest {
    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private fun state() = HostDocuments("Game", HostExtensions(), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))

    @Test
    fun aProgramsOwnLeftWorkIsOfferedWithTheHostsAndOpenedOrLetGoWithIt() {
        val said = ArrayList<String>()
        val state = state()
        state.offerLeft(HostDocuments.LeftWork("Main", { said += "open Main" }, { said += "let Main go" }))
        assertEquals(listOf("Main"), state.leftTitles)
        state.openLeftUnsaved()
        assertEquals(listOf("open Main"), said)
        assertEquals(emptyList(), state.leftTitles, "offered once")

        val other = state()
        other.offerLeft(HostDocuments.LeftWork("Main", { said += "open Main" }, { said += "let Main go" }))
        other.letLeftUnsavedGo()
        assertEquals(listOf("open Main", "let Main go"), said)
        assertEquals(emptyList(), other.leftTitles)

        val withdrawn = state()
        val work = HostDocuments.LeftWork("Main", { said += "open Main" }, { said += "let Main go" })
        withdrawn.offerLeft(work)
        withdrawn.withdrawLeft(work)
        withdrawn.openLeftUnsaved()
        assertEquals(listOf("open Main", "let Main go"), said, "withdrawn: neither opened nor let go")
    }
}
