package toolkit.ui.host

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import toolkit.ui.EditorTheme
import toolkit.ui.MenuItem
import toolkit.ui.OffScreen
import toolkit.ui.PopupMenu
import toolkit.ui.Theme
import java.awt.EventQueue
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The interface runs frames only for what changes on screen: a menu left open with the pointer resting in its submenu,
 * its tip shown, runs none, and nor does a hidden window whose content changes, until it shows again.
 */
class InterfaceRestTest {
    private fun <T> onAwt(block: () -> T): T {
        val done = CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(120, TimeUnit.SECONDS)
    }

    private fun SceneWindow.mouse(id: Int, x: Int, y: Int, modifiers: Int = 0, button: Int = MouseEvent.NOBUTTON) =
        canvas.dispatchEvent(MouseEvent(canvas, id, System.currentTimeMillis(), modifiers, x, y, 1, false, button))

    @Test
    fun aSubmenuLeftOpenRunsNoFrames() {
        var open by mutableStateOf(false)
        val window = onAwt {
            SceneWindow("menu rest test") {
                EditorTheme {
                    Box(Modifier.fillMaxSize().background(Theme.colors.window)) {
                        Box(Modifier.size(40.dp).clickable { open = true }) {
                            if (open) {
                                PopupMenu(
                                    listOf(
                                        MenuItem("First"),
                                        MenuItem(
                                            "Open recent",
                                            children = listOf(
                                                MenuItem("project-tenets.md", tip = "D:\\w\\project-tenets.md", detail = "w") {},
                                                MenuItem("notes.md", tip = "D:\\w\\notes.md", detail = "w") {},
                                            ),
                                        ),
                                        MenuItem("Last"),
                                    ),
                                    onDismiss = { open = false }, below = true,
                                )
                            }
                        }
                    }
                }
            }.also { it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 600, 400)) }
        }
        val runs = AtomicLong()
        val watcher = InterfaceFrames.Watcher { runs.incrementAndGet() }
        try {
            onAwt {
                window.mouse(MouseEvent.MOUSE_MOVED, 20, 20)
                window.mouse(MouseEvent.MOUSE_PRESSED, 20, 20, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1)
                window.mouse(MouseEvent.MOUSE_RELEASED, 20, 20, 0, MouseEvent.BUTTON1)
            }
            Thread.sleep(300)
            onAwt { window.mouse(MouseEvent.MOUSE_MOVED, 60, 80) }
            Thread.sleep(300)
            // Across to the submenu's first entry, as a person goes, then resting there past its tip's delay.
            for (x in 70..300 step 10) {
                onAwt { window.mouse(MouseEvent.MOUSE_MOVED, x, 82) }
                Thread.sleep(10)
            }
            Thread.sleep(2_000)
            onAwt { InterfaceFrames.watch(watcher) }
            Thread.sleep(2_000)
            onAwt { InterfaceFrames.unwatch(watcher) }
            assertTrue(runs.get() <= 2, "frames run while resting: ${runs.get()}")
        } finally {
            onAwt { InterfaceFrames.unwatch(watcher); window.close() }
        }
    }

    @Test
    fun aHiddenWindowWhoseContentChangesRunsNoFramesTillItShows() {
        var count by mutableStateOf(0)
        val window = onAwt {
            SceneWindow("hidden window test") {
                EditorTheme { Box(Modifier.fillMaxSize().background(if (count % 2 == 0) Theme.colors.window else Theme.colors.accent)) }
            }.also { it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 300, 200)) }
        }
        val runs = AtomicLong()
        val watcher = InterfaceFrames.Watcher { runs.incrementAndGet() }
        try {
            Thread.sleep(500)
            onAwt { window.window.isVisible = false }
            Thread.sleep(300)
            onAwt { InterfaceFrames.watch(watcher); count++ }
            Thread.sleep(1_000)
            // The change composes in a frame or two; then nothing, as nothing shows it.
            assertTrue(runs.get() <= 3, "frames run for a hidden window: ${runs.get()}")
            val before = onAwt { window.frames }
            onAwt { window.window.isVisible = true }
            Thread.sleep(500)
            assertTrue(onAwt { window.frames } > before, "the window draws what changed as it shows again")
        } finally {
            onAwt { InterfaceFrames.unwatch(watcher); window.close() }
        }
    }
}
