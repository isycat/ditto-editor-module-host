package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.sample.NoteModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.TabWindow
import toolkit.ui.WindowControls
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** The X a window draws in its own title bar, where the system's caption came off (Windows), the JVM's frame and the native one's. */
@OptIn(InternalComposeUiApi::class)
class TitleBarCloseTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private val controls = object : WindowControls {
        override val maximised = false
        override fun minimise() {}
        override fun toggleMaximised() {}
        override fun move() {}
    }

    private var quits = 0
    private val platform = testPlatform()
    private val state = HostDocuments(
        "Notes", HostExtensions.of(listOf(NoteModule())), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), onQuit = { quits++ }, platform = platform,
    )

    private fun note(name: String): EditorDocument {
        val file = pictureDirectory().resolve("$name.note")
        runBlocking {
            platform.files.makeDirectories(pictureDirectory())
            platform.files.write(file, "note: eggs milk".encodeToByteArray())
        }
        state.open(file)
        return state.documents.single { it.file == file }
    }

    /** Presses the X, last in the bar of the window that [torn] is, the main one where null. */
    private fun pressClose(torn: TabWindow<EditorDocument>?) {
        val program = EditorProgram("notes", "Notes") { toolkit.ui.Label("Start a note") }
        toolkit.ui.InterfaceLook.opens(900.dp)
        val scene = ImageComposeScene(900, 600, Density(1f)) {
            EditorTheme { Box(Modifier.fillMaxSize()) { HostScreen(state, program, controls, onSearch = {}, torn = torn) } }
        }
        try {
            scene.render(0L).close()
            scene.render(16_000_000L).close()
            for (type in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) scene.sendPointerEvent(type, Offset(885f, 12f))
        } finally {
            scene.close()
        }
    }

    @Test
    fun aTornOutTabsWindowGivesItsTabBackAndTheProgramStays() {
        val shopping = note("Shopping")
        val work = note("Work")
        state.tearOff(shopping, null)
        val torn = state.windows.windows.single()
        pressClose(torn)
        assertEquals(0, quits, "the program stays")
        assertNull(state.windows.windows.firstOrNull())
        assertEquals(setOf(shopping, work), state.documentsIn(null).toSet())
        assertSame(shopping, state.frontOf(null))
    }

    @Test
    fun theMainWindowQuits() {
        note("Shopping")
        pressClose(null)
        assertEquals(1, quits)
    }
}
