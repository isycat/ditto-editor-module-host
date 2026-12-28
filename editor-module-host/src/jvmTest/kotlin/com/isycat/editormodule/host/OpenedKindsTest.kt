package com.isycat.editormodule.host

import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which files Open asks for: those its types name, and any beside them where one of them takes any. */
class OpenedKindsTest {
    private var asked: List<String>? = null

    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null.also { asked = patterns }
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    /** Opens any file no other type takes, as a text editor. */
    private object AnyText : EditorExtension {
        override val id = "test.text"
        override val name = "Text"
        override val apiVersion = EditorModuleApi.VERSION

        override fun install(host: EditorExtensionHost) = host.files(object : FileDocumentType {
            override val id = "test.text.file"
            override val name = "text"
            override val icon = toolkit.ui.Icons.File
            override val extensions = emptyList<String>()
            override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument = error("not opened")
        })
    }

    private fun kindsAsked(vararg modules: EditorExtension): List<String>? {
        HostDocuments("Notes", HostExtensions.of(modules.toList()), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined)).chooseFile()
        return asked
    }

    @Test
    fun openAsksForAnyFileWhereATypeTakesAny() {
        val named = kindsAsked(NoteModule())!!
        assertEquals("*.note", named.first())
        assertEquals(listOf("*") + named, kindsAsked(NoteModule(), AnyText))
        assertEquals(listOf("*"), kindsAsked(AnyText))
    }
}
