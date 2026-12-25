package toolkit.ui.host

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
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
import java.awt.image.BufferedImage
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The interface's menus on the one-window host open in the frame after the click that opens them, and a submenu
 * once the pointer has rested on its entry a moment, drawn in the same window: read back from its surface, frame by
 * frame. Off every screen.
 */
class MenuTimingTest {
    private fun <T> onAwt(block: () -> T): T {
        val done = CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(HUNG_SECONDS, TimeUnit.SECONDS)
    }

    private fun SceneWindow.mouse(id: Int, x: Int, y: Int, modifiers: Int = 0, button: Int = MouseEvent.NOBUTTON) =
        canvas.dispatchEvent(MouseEvent(canvas, id, System.currentTimeMillis(), modifiers, x, y, 1, false, button))

    /** The next frame [window] draws, read back. */
    private fun nextFrame(window: SceneWindow): BufferedImage = onAwt { window.capture() }.get(HUNG_SECONDS, TimeUnit.SECONDS)

    @Test
    fun aMenuOpensTheFrameAfterItsClickAndASubmenuAsThePointerRestsOnItsEntry() {
        var open by mutableStateOf(false)
        val window = onAwt {
            SceneWindow("menu timing test") {
                EditorTheme {
                    Box(Modifier.fillMaxSize().background(Theme.colors.window)) {
                        Box(Modifier.size(40.dp).clickable { open = true }) {
                            if (open) {
                                PopupMenu(
                                    listOf(
                                        MenuItem("First"),
                                        MenuItem("More", children = listOf(MenuItem("Inside"), MenuItem("Also inside"))),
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
        try {
            val closed = nextFrame(window)
            val scale = onAwt { window.canvas.graphicsConfiguration.defaultTransform.scaleX }
            // Where the menu stands under its button, and where its submenu stands beside it, in device pixels.
            val inMenu = (60 * scale).toInt() to (52 * scale).toInt()
            val inSubmenu = (300 * scale).toInt() to (90 * scale).toInt()
            fun at(picture: BufferedImage, point: Pair<Int, Int>) = picture.getRGB(point.first, point.second)

            // The click, and the very next frame read back: asked for as the click is handled, before any frame runs.
            val next = onAwt {
                window.mouse(MouseEvent.MOUSE_MOVED, 20, 20)
                window.mouse(MouseEvent.MOUSE_PRESSED, 20, 20, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1)
                window.mouse(MouseEvent.MOUSE_RELEASED, 20, 20, 0, MouseEvent.BUTTON1)
                window.capture()
            }
            val opened = next.get(HUNG_SECONDS, TimeUnit.SECONDS)
            assertTrue(at(opened, inMenu) != at(closed, inMenu), "the menu shows in the frame after the click")

            // The pointer onto the submenu's entry, as a person moves down the menu, and the frames until it has rested there.
            onAwt {
                val row = (inMenu.second / scale).toInt() + 28
                // Onto it and on it: a row that comes to lie under the pointer is not one it moved to.
                window.mouse(MouseEvent.MOUSE_MOVED, 59, row)
                window.mouse(MouseEvent.MOUSE_MOVED, 60, row)
            }
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            var withSubmenu = nextFrame(window)
            while (at(withSubmenu, inSubmenu) == at(opened, inSubmenu) && System.nanoTime() < until) withSubmenu = nextFrame(window)
            assertTrue(at(withSubmenu, inSubmenu) != at(opened, inSubmenu), "the submenu shows as the pointer rests on its entry")
            // The menu it opened from stays as it was, neither rebuilt nor moved: its first entry draws the same.
            assertEquals(at(opened, inMenu), at(withSubmenu, inMenu), "the menu under the pointer is unchanged as its submenu opens")
        } finally {
            onAwt { window.close() }
        }
    }

    /**
     * A menu of a bar composed during layout, as a title bar that fits itself to its width is, whose button is given a new
     * lambda as it is pressed: the bar's composition is still pending as the frame lays out, and the menu shows in it.
     */
    @Test
    fun aMenuOfABarComposedInLayoutOpensTheFrameAfterItsClick() {
        var open by mutableStateOf(false)
        var presses by mutableStateOf(0)
        val window = onAwt {
            SceneWindow("title bar menu timing test") {
                EditorTheme {
                    Box(Modifier.fillMaxSize().background(Theme.colors.window)) {
                        val pressed = presses
                        Bar(open, onOpen = { presses = pressed + 1; open = it })
                    }
                }
            }.also { it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 600, 400)) }
        }
        try {
            val closed = nextFrame(window)
            val scale = onAwt { window.canvas.graphicsConfiguration.defaultTransform.scaleX }
            fun at(picture: BufferedImage) = picture.getRGB((60 * scale).toInt(), (52 * scale).toInt())
            val next = onAwt {
                window.mouse(MouseEvent.MOUSE_MOVED, 20, 20)
                window.mouse(MouseEvent.MOUSE_PRESSED, 20, 20, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1)
                window.mouse(MouseEvent.MOUSE_RELEASED, 20, 20, 0, MouseEvent.BUTTON1)
                window.capture()
            }
            assertTrue(at(next.get(HUNG_SECONDS, TimeUnit.SECONDS)) != at(closed), "the menu shows in the frame after the click")
        } finally {
            onAwt { window.close() }
        }
    }

    @Composable
    private fun Bar(open: Boolean, onOpen: (Boolean) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
        Box(Modifier.width(if (maxWidth > 100.dp) 40.dp else 20.dp).height(40.dp).clickable { onOpen(true) }) {
            if (open) PopupMenu(listOf(MenuItem("First"), MenuItem("Second"), MenuItem("Last")), onDismiss = { onOpen(false) }, below = true)
        }
    }

    private companion object {
        const val HUNG_SECONDS = 120L
    }
}
