package toolkit.ui.host

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.rememberDialogState
import toolkit.ui.EditorTheme
import toolkit.ui.LocalTextFocus
import toolkit.ui.OffScreen
import toolkit.ui.TextFocus
import toolkit.ui.TextInput
import java.awt.EventQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

/** A dialog is a window of its own: a field typed in in it has no say over the text keys of the window it is opened from. */
class DialogTextFocusTest {
    private fun <T> onAwt(block: () -> T): T {
        val done = CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(120, TimeUnit.SECONDS)
    }

    @Test
    fun aFieldInADialogLeavesTheWindowUnderItItsTextKeys() {
        val under = AtomicReference<TextFocus>()
        val over = AtomicReference<TextFocus>()
        val exit = AtomicReference<() -> Unit>()
        var shown by mutableStateOf(false)
        val application = Thread {
            runApplication {
                exit.set(::exitApplication)
                AppWindow(
                    onCloseRequest = {}, title = "text focus under",
                    state = WindowState(position = OffScreen.position(WindowPosition.PlatformDefault), size = DpSize(500.dp, 400.dp)),
                ) {
                    EditorTheme {
                        under.set(LocalTextFocus.current)
                        if (shown) AppDialog(
                            onCloseRequest = {}, title = "text focus over", modal = false,
                            state = rememberDialogState(position = WindowPosition(OffScreen.spot.dp, OffScreen.spot.dp), size = DpSize(300.dp, 200.dp)),
                        ) {
                            EditorTheme {
                                over.set(LocalTextFocus.current)
                                TextInput("abc", {}, autoFocus = true)
                            }
                        }
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        fun await(what: String, holds: () -> Boolean) {
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
            while (!onAwt(holds)) {
                check(System.nanoTime() < until) { what }
                onAwt { InterfaceFrames.request() }
            }
        }
        try {
            await("the window never composed") { under.get() != null }
            onAwt { shown = true }
            await("the dialog's field never took the keys") { over.get()?.typing == true }
            assertNotSame(under.get(), over.get(), "each window has its own")
            assertFalse(onAwt { under.get().typing }, "nothing is typed in in the window under the dialog")
        } finally {
            onAwt { exit.get()?.invoke() }
            application.join(TimeUnit.SECONDS.toMillis(60))
        }
        assertTrue(!application.isAlive)
    }
}
