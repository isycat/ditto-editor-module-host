package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.SaveOutcome
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import toolkit.ui.AutoSave
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Edits are saved once they have rested, and looked at only while there are some to save ([saveRestedEdits]). */
@OptIn(ExperimentalCoroutinesApi::class)
class RestedEditsTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
    private val state = HostDocuments(
        "Code", HostExtensions.of(emptyList()), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined),
    )

    /** A document whose edits are Compose's state, or ([told] false) that no one is told of. */
    private class Code(override val savesByItself: Boolean = true, private val told: Boolean = true) : EditorDocument {
        private var toldDirty by mutableStateOf(false)
        private var untoldDirty = false
        var looks = 0
        var saves = 0
        var fails = false
        override val file: FilePath? = FilePath.of("/code/main.kt")
        override val title = "main.kt"
        override val undo = null
        override val dirty: Boolean
            get() {
                looks++
                return if (told) toldDirty else untoldDirty
            }

        fun edit(unsaved: Boolean = true) {
            if (told) toldDirty = unsaved else untoldDirty = unsaved
            Snapshot.sendApplyNotifications()
        }

        override suspend fun saveAndWait(): SaveOutcome {
            saves++
            if (fails) return SaveOutcome.NotSaved("the disk is full")
            edit(unsaved = false)
            return SaveOutcome.Saved
        }

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    private val enabled = AutoSave.enabled
    private val idle = AutoSave.idleSeconds

    @BeforeTest
    fun on() {
        AutoSave.enabled = true
        AutoSave.idleSeconds = 15
    }

    @AfterTest
    fun asBefore() {
        AutoSave.enabled = enabled
        AutoSave.idleSeconds = idle
    }

    private fun TestScope.watch(document: Code) {
        state.show(document)
        backgroundScope.launchWatch()
        runCurrent()
        document.looks = 0
    }

    private fun CoroutineScope.launchWatch() {
        launch { state.saveRestedEdits() }
    }

    private fun TestScope.pass(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    @Test
    fun editsAreSavedOnceTheyHaveRested() = runTest {
        val code = Code()
        watch(code)
        code.edit()
        pass(14_000)
        assertEquals(0, code.saves)
        pass(2_000)
        assertEquals(1, code.saves)
        code.edit()
        pass(16_000)
        assertEquals(2, code.saves, "and those made after")
    }

    @Test
    fun editsNoOneIsToldOfAreSavedToo() = runTest {
        val code = Code(told = false)
        watch(code)
        code.edit()
        pass(31_000)
        assertEquals(1, code.saves)
    }

    @Test
    fun aSaveThatFailedIsTriedAgainOnlyAfterTheSameRest() = runTest {
        val code = Code().apply { fails = true }
        watch(code)
        code.edit()
        pass(16_000)
        assertEquals(1, code.saves)
        code.looks = 0
        pass(60_000)
        assertEquals(5, code.saves)
        assertTrue(code.looks < 60, "looked at ${code.looks} times")
    }

    @Test
    fun nothingUnsavedIsHardlyLookedAt() = runTest {
        val code = Code()
        watch(code)
        pass(600_000)
        assertTrue(code.looks <= 200, "looked at ${code.looks} times in ten minutes")
    }

    @Test
    fun aDocumentSavedByHandAloneIsNeverLookedAt() = runTest {
        val scene = Code(savesByItself = false)
        watch(scene)
        scene.edit()
        pass(600_000)
        assertEquals(0, scene.looks)
        assertEquals(0, scene.saves)
    }

    @Test
    fun savingTurnedOffLooksAtNothingUntilItIsTurnedOn() = runTest {
        AutoSave.enabled = false
        Snapshot.sendApplyNotifications()
        val code = Code()
        watch(code)
        code.edit()
        pass(600_000)
        assertEquals(0, code.looks)
        AutoSave.enabled = true
        Snapshot.sendApplyNotifications()
        pass(16_000)
        assertEquals(1, code.saves)
    }
}
