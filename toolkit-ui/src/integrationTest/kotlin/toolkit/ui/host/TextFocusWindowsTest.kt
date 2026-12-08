package toolkit.ui.host

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import toolkit.ui.EditorTheme
import toolkit.ui.OffScreen
import toolkit.ui.TextFocus
import toolkit.ui.TextInput
import toolkit.ui.Theme
import java.awt.EventQueue
import java.awt.event.KeyEvent
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A field being typed in in one window has the text keys of that window alone: another window's Delete is its own. */
class TextFocusWindowsTest {
    private fun <T> onAwt(block: () -> T): T {
        val done = CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(120, TimeUnit.SECONDS)
    }

    private fun SceneWindow.press(code: Int) =
        canvas.dispatchEvent(KeyEvent(canvas, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, code, KeyEvent.CHAR_UNDEFINED))

    @Test
    fun aFieldInOneWindowLeavesAnotherWindowsTextKeysToIt() {
        val deletes = AtomicInteger()
        val a = onAwt {
            SceneWindow("text focus A") {
                EditorTheme { Box(Modifier.fillMaxSize().background(Theme.colors.window)) { TextInput("abc", {}, autoFocus = true) } }
            }.also { it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 300, 200)) }
        }
        val b = onAwt {
            SceneWindow("text focus B") {
                EditorTheme {
                    val focus = remember { FocusRequester() }
                    Box(
                        Modifier.fillMaxSize().background(Theme.colors.window).focusRequester(focus).focusable().onKeyEvent {
                            // As a view's own key action asks: whether the key is the view's, or a field's.
                            if (it.type == KeyEventType.KeyDown && it.key == Key.Delete && !TextFocus.typing) deletes.incrementAndGet()
                            false
                        },
                    )
                    LaunchedEffect(Unit) { focus.requestFocus() }
                }
            }.also { it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 300, 200)) }
        }
        try {
            Thread.sleep(1_000)
            onAwt { a.press(KeyEvent.VK_SHIFT) }
            Thread.sleep(200)
            assertTrue(onAwt { TextFocus.typing }, "the keys in A's window, its field has them")
            onAwt { b.press(KeyEvent.VK_DELETE) }
            Thread.sleep(300)
            assertEquals(1, deletes.get(), "B's Delete is B's, while A's field is typed in")
            assertFalse(onAwt { TextFocus.typing })
        } finally {
            onAwt {
                b.close()
                a.close()
            }
        }
    }
}
