package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.Color
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.app.appIconPainter
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.Dock
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.Docks
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import toolkit.appshell.keys.KeyChord
import toolkit.files.FilePath
import toolkit.ui.FileDialogs
import toolkit.ui.FilePicker
import toolkit.ui.LocalFileDialogs
import toolkit.ui.TextFocus
import toolkit.ui.host.LocalSceneWindow
import toolkit.ui.host.SceneWindow
import toolkit.ui.host.runApplication
import java.awt.EventQueue
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A panel in a window of its own is one of the program's windows: the program's keys act from it as from any other. */
class DetachedPanelKeysTest {
    private fun <T> awt(block: () -> T): T = FutureTask(block).also { EventQueue.invokeLater(it) }.get(60, TimeUnit.SECONDS)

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
    private val docks = Docks({ panel }, listOf(Dock.LEFT to listOf(panel)))

    @Test
    fun theProgramsKeysActFromAPanelsOwnWindow() {
        val state = HostDocuments("Notes", HostExtensions.of(emptyList()), Log(), dialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))
        state.settings.keymap.assign(Command.SHORTCUTS, KeyChord(KeyEvent.VK_F9))
        val keys = InputRouter(state, TextFocus()) {}
        val scene = AtomicReference<SceneWindow>()
        val exit = AtomicReference<() -> Unit>()
        val files = AtomicReference<FileDialogs>()
        val application = Thread {
            runApplication {
                exit.set(::exitApplication)
                DetachedPanel(panel, docks, "a panel", appIconPainter(panel.icon, Color.White), keys, turnedTo = {}) {
                    scene.set(LocalSceneWindow.current)
                    files.set(LocalFileDialogs.current)
                }
            }
        }.apply { isDaemon = true; start() }
        try {
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
            while (awt { scene.get()?.window?.isShowing } != true) {
                check(System.nanoTime() < until) { "the panel's window never showed" }
            }
            awt {
                val canvas = scene.get().canvas
                canvas.dispatchEvent(KeyEvent(canvas, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_F9, KeyEvent.CHAR_UNDEFINED))
            }
            assertTrue(awt { state.shortcutsOpen }, "the shortcuts' key opens them from the panel's window")
            // Pressed while the window's file picker asks, it is the picker's.
            val picker = files.get() as FilePicker
            val asked = CoroutineScope(Dispatchers.Default).async { picker.openFile("Open", null, emptyList(), "All files") }
            while (!awt { keys.text.behindDialog }) check(System.nanoTime() < until) { "the picker never had the window's keys" }
            fun shortcuts() = awt {
                state.shortcutsOpen = false
                val canvas = scene.get().canvas
                canvas.dispatchEvent(KeyEvent(canvas, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_F9, KeyEvent.CHAR_UNDEFINED))
                state.shortcutsOpen
            }
            assertEquals(false, shortcuts(), "nothing opens behind the file picker")
            awt { picker.cancel() }
            kotlinx.coroutines.runBlocking { asked.await() }
            while (awt { keys.text.behindDialog }) check(System.nanoTime() < until) { "the picker kept the window's keys" }
            assertTrue(shortcuts(), "the picker gone, the key is the program's again")
            // Alt alone, bound: let go it runs its command, but not with a click or a turn of the wheel in between.
            fun alt(down: Boolean) {
                val canvas = scene.get().canvas
                val held = if (down) KeyEvent.ALT_DOWN_MASK else 0
                canvas.dispatchEvent(KeyEvent(canvas, if (down) KeyEvent.KEY_PRESSED else KeyEvent.KEY_RELEASED, System.currentTimeMillis(), held, KeyEvent.VK_ALT, KeyEvent.CHAR_UNDEFINED))
            }
            fun click() {
                val canvas = scene.get().canvas
                for (id in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED)) {
                    canvas.dispatchEvent(MouseEvent(canvas, id, System.currentTimeMillis(), KeyEvent.ALT_DOWN_MASK, 20, 200, 1, false, MouseEvent.BUTTON1))
                }
            }
            fun wheel() {
                val canvas = scene.get().canvas
                canvas.dispatchEvent(MouseWheelEvent(canvas, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), KeyEvent.ALT_DOWN_MASK, 20, 200, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1))
            }
            awt { state.shortcutsOpen = false; state.settings.keymap.assign(Command.SHORTCUTS, KeyChord.alone(KeyEvent.VK_ALT)) }
            for (between in listOf(::click, ::wheel)) {
                awt {
                    alt(true)
                    between()
                    alt(false)
                }
                assertEquals(false, awt { state.shortcutsOpen }, "Alt was not alone")
            }
            // In one go: the system may tell the window in between that another has the keyboard, which cancels it too.
            val whileHeld = awt {
                alt(true)
                state.shortcutsOpen.also { alt(false) }
            }
            assertEquals(false, whileHeld)
            assertTrue(awt { state.shortcutsOpen }, "Alt alone opens them")
            awt { state.settings.keymap.assign(Command.SHORTCUTS, KeyChord(KeyEvent.VK_F9)) }
            // Pressed while F12's card shows over the window, it is the card's.
            awt { state.shortcutsOpen = false }
            toolkit.bugs.BugReports.source = toolkit.bugs.BugSource("notes", "1", "Notes")
            fun press(code: Int) = awt {
                val canvas = scene.get().canvas
                canvas.dispatchEvent(KeyEvent(canvas, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, code, KeyEvent.CHAR_UNDEFINED))
            }
            press(KeyEvent.VK_F12)
            while (!awt { scene.get().keysTaken() }) check(System.nanoTime() < until) { "the card never opened" }
            press(KeyEvent.VK_F9)
            assertEquals(false, awt { state.shortcutsOpen }, "nothing opens behind the card")
        } finally {
            toolkit.bugs.BugReports.source = null
            awt { exit.get()?.invoke() }
            application.join(TimeUnit.SECONDS.toMillis(60))
        }
        assertEquals(false, application.isAlive)
    }
}
