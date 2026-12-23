package com.isycat.editormodule.host

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.SaveOutcome
import com.isycat.editormodule.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A game plays in a document, and the edits kept from play reach it only as the game stops: every way to close waits for
 * that before it looks for unsaved work, so they are asked about, never lost.
 */
class SettleTest {
    /** A document a game plays in: [stop] stops the game, which puts its kept edits in. */
    private class Playing(override val title: String = "level", private val stop: suspend Playing.() -> Unit) : EditorDocument {
        override val file: FilePath get() = FilePath.of("/game/$title")
        override val undo = null
        override var dirty = false
        var stopped = 0
        var closed = false

        override suspend fun settle() {
            stopped++
            stop()
        }

        override suspend fun saveAndWait(): SaveOutcome {
            dirty = false
            return SaveOutcome.Saved
        }

        override fun close() {
            closed = true
        }

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    private var quits = 0

    private fun documents(scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined)) =
        HostDocuments("Game", HostExtensions(), Log(), NoDialogs, scope, onQuit = { quits++ }, platform = MemoryHost())

    @Test
    fun quittingWaitsForTheGameToStopThenAsksAboutTheEditsItLeft() {
        val stop = CompletableDeferred<Unit>()
        val level = Playing {
            stop.await()
            dirty = true
        }
        val documents = documents().apply { show(level) }
        documents.quit()
        assertEquals(0, quits, "the game still stops")
        assertNull(documents.asking)
        documents.quit()
        assertEquals(1, level.stopped, "a second press waits for the same stop")
        stop.complete(Unit)
        assertEquals(listOf<EditorDocument>(level), documents.asking?.documents)
        assertEquals(0, quits)
        documents.saveAsked()
        assertEquals(1, quits, "saved, it quits")
        assertEquals(1, level.stopped, "the question answered, the game is not stopped again")
    }

    @Test
    fun aSecondPressOfQuitQuitsOnce() {
        val stop = CompletableDeferred<Unit>()
        val documents = documents().apply { show(Playing { stop.await() }) }
        documents.quit()
        documents.quit()
        stop.complete(Unit)
        assertEquals(1, quits)
    }

    @Test
    fun aTabClosingAndAnotherDirectoryWaitToo() {
        val stop = CompletableDeferred<Unit>()
        val level = Playing { stop.await(); dirty = true }
        val documents = documents().apply { show(level) }
        documents.close(level)
        assertTrue(!level.closed && documents.asking == null)
        stop.complete(Unit)
        assertNotNull(documents.asking)
        documents.cancelAsked()
        level.dirty = false
        documents.openDirectory(FilePath.of("/other"))
        assertNotNull(documents.asking, "the edits kept as another directory opens")
        assertNull(documents.workspace)
        documents.discardAsked()
        assertEquals(FilePath.of("/other"), documents.workspace)
        assertTrue(level.closed)
    }

    @Test
    fun whatHasNothingUnderWayClosesAtOnce() {
        val level = Playing {}
        val documents = documents(TestScope(StandardTestDispatcher())).apply { show(level) }
        documents.close(level)
        assertTrue(level.closed, "no turn of the interface waited for")
    }

    @Test
    fun oneThatFailsStaysOpenAndSaysSoAndClosingAgainGoesOn() {
        val level = Playing { error("the game hangs") }
        val documents = documents().apply { show(level) }
        documents.quit()
        assertEquals(0, quits)
        assertNotNull(documents.problem)
        documents.quit()
        assertEquals(1, quits)
    }

    @Test
    fun oneThatNeverFinishesHoldsNothingUpForGood() = runTest {
        val level = Playing { CompletableDeferred<Unit>().await() }
        val documents = documents(backgroundScope).apply { show(level) }
        documents.quit()
        advanceTimeBy(9_000)
        runCurrent()
        assertNull(documents.problem)
        advanceTimeBy(2_000)
        runCurrent()
        assertNotNull(documents.problem)
        assertEquals(0, quits)
        documents.quit()
        advanceTimeBy(11_000)
        runCurrent()
        assertEquals(1, quits)
    }
}
