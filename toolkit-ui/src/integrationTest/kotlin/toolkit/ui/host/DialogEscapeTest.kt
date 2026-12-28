package toolkit.ui.host

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.rememberDialogState
import toolkit.ui.OffScreen
import java.awt.EventQueue
import java.awt.event.KeyEvent
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals

/** A dialog composes in the composition of the window it is opened from, and an Escape pressed in either closes that one's popup alone. */
class DialogEscapeTest {
    private fun <T> onAwt(block: () -> T): T {
        val done = CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(120, TimeUnit.SECONDS)
    }

    private var under by mutableStateOf(true)
    private var over by mutableStateOf(true)
    private val focused = HashSet<String>()

    @Composable
    private fun Opened(name: String, onClose: () -> Unit) = Popup(onDismissRequest = onClose, properties = PopupProperties(focusable = true)) {
        val focus = remember { FocusRequester() }
        Box(Modifier.size(50.dp).onFocusChanged { if (it.isFocused) focused += name }.focusRequester(focus).focusTarget())
        LaunchedEffect(Unit) { focus.requestFocus() }
    }

    private fun escape(window: java.awt.Window) = onAwt {
        val canvas = checkNotNull(SceneWindow.of(window)).canvas
        for (id in listOf(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) {
            canvas.dispatchEvent(KeyEvent(canvas, id, System.currentTimeMillis(), 0, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED, KeyEvent.KEY_LOCATION_STANDARD))
        }
    }

    @Test
    fun anEscapeClosesThePopupOfTheWindowItIsPressedIn() {
        val main = AtomicReference<java.awt.Window>()
        val dialog = AtomicReference<java.awt.Window>()
        val exit = AtomicReference<() -> Unit>()
        val application = Thread {
            runApplication {
                exit.set(::exitApplication)
                AppWindow(
                    onCloseRequest = {}, title = "escape under",
                    state = WindowState(position = OffScreen.position(WindowPosition.PlatformDefault), size = DpSize(500.dp, 400.dp)),
                ) {
                    main.set(window)
                    if (under) Opened("under") { under = false }
                    AppDialog(
                        onCloseRequest = {}, title = "escape over", modal = false,
                        state = rememberDialogState(position = WindowPosition(OffScreen.spot.dp, OffScreen.spot.dp), size = DpSize(300.dp, 200.dp)),
                    ) {
                        dialog.set(window)
                        if (over) Opened("over") { over = false }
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
            await("the popups never had the keys") { focused.size == 2 }
            escape(dialog.get())
            await("the dialog's popup never closed") { !over }
            assertEquals(true, onAwt { under }, "the popup of the window under it stays")
            escape(main.get())
            await("the window's popup never closed") { !under }
        } finally {
            onAwt { exit.get()?.invoke() }
            application.join(TimeUnit.SECONDS.toMillis(60))
        }
    }
}
