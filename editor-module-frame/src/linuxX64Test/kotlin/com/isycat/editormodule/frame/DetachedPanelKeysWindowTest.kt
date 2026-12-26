@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.app.appIconPainter
import com.isycat.editormodule.frame.x11keys.test_press
import com.isycat.editormodule.host.Dock
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.Docks
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.bugs.BugFiling
import toolkit.bugs.BugSource
import toolkit.files.FilePath
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A native program's own [Docks], one of its panels in a [DetachedPanel]: the program's keys act from it as from any window, and F12 reports it. */
class DetachedPanelKeysWindowTest {
    private val dialogs = object : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }

    private val panel = object : DockPanel {
        override val name = "notes"
        override val title = "Notes"
        override val icon get() = toolkit.ui.Icons.File
        override val document = false
    }
    /** The panel's window. */
    private var own: OpenWindow? = null
    private val docks = Docks({ panel }, listOf(Dock.LEFT to listOf(panel)))

    @Test
    fun theProgramsKeysActFromAPanelsOwnWindow() {
        var failure: Throwable? = null
        val turns = ArrayList<Boolean>()
        val state = HostDocuments("Notes", HostExtensions.of(emptyList()), Log(), dialogs, CoroutineScope(NativeDesktop.mainThread), platform = testPlatform())
        state.settings.keymap.assign(Command.SHORTCUTS, KeyChord(KeyCodes.A + ('e' - 'a')))
        val keys = InputRouter(state, TextFocus()) {}
        docks.detach(panel)
        runWindow("Program", DpSize(640.dp, 480.dp), null) { window ->
            Box(Modifier.fillMaxSize())
            for (out in docks.detached.toList()) key(out) {
                DetachedPanel(out, docks, "a panel", appIconPainter(out.icon, Color.White), keys, turnedTo = { turns += it }) {
                    own = LocalOpenWindow.current
                    Box(Modifier.fillMaxSize())
                }
            }
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        waitFor("window") { NativeDialogs.besides.size == 1 }
                        delay(300)
                        val system = NativeDialogs.besides.single().parent.toULong()
                        fun press(key: String) = assertTrue(test_press(system, key, 0, 0) != 0, "sent")
                        press("e")
                        waitFor("the program's key") { state.shortcutsOpen }
                        state.shortcutsOpen = false
                        assertTrue(turns.first(), "it is the window in use")
                        BugFiling.source = BugSource("notes", "1", "Notes")
                        press("F12")
                        // The card has the keyboard: the program's key types into it.
                        waitFor("the card") { cardShown() }
                        waitFor("the card's button to attach files") { StagedHand.window(own)?.texts().orEmpty().any { it.text == "Attach files" } }
                        delay(300)
                        press("e")
                        delay(300)
                        assertFalse(state.shortcutsOpen, "nothing opens behind the card")
                        press("Escape")
                        waitFor("the card's going") { !cardShown() }
                        delay(300)
                        press("e")
                        waitFor("the program's key again") { state.shortcutsOpen }
                        docks.attach(panel)
                        waitFor("its closing") { NativeDialogs.besides.isEmpty() }
                    } catch (thrown: Throwable) {
                        failure = thrown
                    } finally {
                        BugFiling.source = null
                        window.quit()
                    }
                }
            }
        }
        failure?.let { throw it }
    }

    private fun cardShown() = StagedHand.window(own)?.texts().orEmpty().any { it.text == "Give feedback" }

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s")
    }
}
