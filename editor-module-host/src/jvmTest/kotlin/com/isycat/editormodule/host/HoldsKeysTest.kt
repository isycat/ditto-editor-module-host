package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.SaveOutcome
import java.awt.Canvas
import java.awt.event.KeyEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A document in front whose own view holds the keys, as a game playing in it, gets every key: the host runs nothing for them. */
class HoldsKeysTest {
    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private class Game : EditorDocument {
        var playing = false
        var heard = 0
        override val title = "Game"
        override val file: FilePath? = null
        override val dirty = false
        override val undo = toolkit.ui.model.UndoStack()
        override val holdsKeys get() = playing
        override suspend fun saveAndWait(): SaveOutcome = SaveOutcome.Saved
        override fun perform(command: Command): Boolean = false
        override fun keyLeft(event: androidx.compose.ui.input.key.KeyEvent): Boolean = true.also { heard++ }

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    @Test
    fun aDocumentWhoseViewHoldsTheKeysGetsThemAllAndTheHostRunsNothing() {
        val state = HostDocuments("Game", HostExtensions(), Log(), NoDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        val game = Game()
        state.show(game)
        val router = InputRouter(state, toolkit.ui.TextFocus()) {}
        val escape = KeyEvent(Canvas(), KeyEvent.KEY_PRESSED, 0L, 0, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED)
        assertTrue(hostKey(router, escape, interfaceHasKeys = false), "not playing: the document's own hearing takes it")
        assertEquals(1, game.heard)
        game.playing = true
        assertFalse(hostKey(router, escape, interfaceHasKeys = false), "playing: left to the view")
        assertEquals(1, game.heard, "the host's hearing is not asked")
    }
}
