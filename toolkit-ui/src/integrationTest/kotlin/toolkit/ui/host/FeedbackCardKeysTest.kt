package toolkit.ui.host

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import toolkit.bugs.BugReports
import toolkit.bugs.BugSource
import toolkit.ui.EditorTheme
import toolkit.ui.OffScreen
import toolkit.ui.Theme
import java.awt.EventQueue
import java.awt.event.KeyEvent
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.accessibility.AccessibleContext
import javax.accessibility.AccessibleRole
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a person writes in F12's card is the card's, though the window's program takes each of those keys for its own. */
class FeedbackCardKeysTest {
    private val before = BugReports.source

    @AfterTest
    fun putBack() {
        BugReports.source = before
        toolkit.bugs.BugFiling.filer = null
    }

    private fun <T> onAwt(block: () -> T): T {
        val done = CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(120, TimeUnit.SECONDS)
    }

    private fun all(context: AccessibleContext): List<AccessibleContext> = buildList {
        for (i in 0 until context.accessibleChildrenCount) {
            val child = context.getAccessibleChild(i)?.accessibleContext ?: continue
            add(child)
            addAll(all(child))
        }
    }

    @Test
    fun whatIsTypedInTheCardIsTheCards() {
        BugReports.source = BugSource("keys", "1", "Keys")
        val heard = ArrayList<String>()
        val scene = AtomicReference<SceneWindow>()
        val exit = AtomicReference<() -> Unit>()
        val application = Thread {
            runApplication {
                exit.set(::exitApplication)
                AppWindow(
                    onCloseRequest = {}, title = "feedback keys",
                    state = WindowState(position = OffScreen.position(WindowPosition.PlatformDefault), size = DpSize(900.dp, 700.dp)),
                    onPreviewKeyEvent = { heard += "first ${it.type} ${it.key.nativeKeyCode}"; false },
                    onKeyEvent = { heard += "last ${it.type} ${it.key.nativeKeyCode}"; true },
                    ownsKey = { it.key == Key.E },
                ) {
                    scene.set(LocalSceneWindow.current)
                    EditorTheme { Box(Modifier.fillMaxSize().background(Theme.colors.window)) }
                }
            }
        }.apply { isDaemon = true; start() }
        fun words(): String? = all(scene.get().canvas.accessibleContext).firstOrNull { it.accessibleRole == AccessibleRole.TEXT && it.accessibleEditableText != null }
            ?.accessibleEditableText?.let { it.getTextRange(0, it.charCount) }
        fun await(what: String, holds: () -> Boolean) {
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
            while (!onAwt(holds)) {
                check(System.nanoTime() < until) { "$what: ${onAwt(::words)}" }
                onAwt { InterfaceFrames.request() }
            }
        }
        fun key(id: Int, code: Int, char: Char = KeyEvent.CHAR_UNDEFINED) = onAwt {
            val canvas = scene.get().canvas
            canvas.dispatchEvent(KeyEvent(canvas, id, System.currentTimeMillis(), 0, code, char))
        }
        try {
            await("the window never showed") { scene.get()?.window?.isShowing == true }
            // Held as the card opens, and let go over it.
            key(KeyEvent.KEY_PRESSED, KeyEvent.VK_W, 'w')
            key(KeyEvent.KEY_PRESSED, KeyEvent.VK_F12)
            await("the card never opened") { scene.get().keysTaken() && words() != null }
            key(KeyEvent.KEY_RELEASED, KeyEvent.VK_W, 'w')
            onAwt { assertEquals("last KeyUp ${KeyEvent.VK_W}", heard.last(), "the program hears the key it had held let go"); heard.clear() }
            for (letter in "ewe") {
                key(KeyEvent.KEY_PRESSED, letter.uppercaseChar().code, letter)
                key(KeyEvent.KEY_TYPED, KeyEvent.VK_UNDEFINED, letter)
                key(KeyEvent.KEY_RELEASED, letter.uppercaseChar().code, letter)
            }
            await("the card has other words") { words() == "ewe" }
            assertEquals(emptyList(), onAwt { heard.filter { "KeyUp" !in it } }, "nothing pressed in the card is the program's")
            // Put away, the keys are the program's again.
            key(KeyEvent.KEY_PRESSED, KeyEvent.VK_ESCAPE)
            await("the card never closed") { !scene.get().keysTaken() && words() == null }
            onAwt { heard.clear() }
            key(KeyEvent.KEY_PRESSED, KeyEvent.VK_E, 'e')
            assertEquals(listOf("first KeyDown ${KeyEvent.VK_E}", "last KeyDown ${KeyEvent.VK_E}"), onAwt { heard.toList() })
            // Typed straight after F12, before the card can be there: written in it as it shows, and none of it the program's.
            onAwt {
                heard.clear()
                val canvas = scene.get().canvas
                fun send(id: Int, code: Int, char: Char = KeyEvent.CHAR_UNDEFINED) = canvas.dispatchEvent(KeyEvent(canvas, id, System.currentTimeMillis(), 0, code, char))
                send(KeyEvent.KEY_PRESSED, KeyEvent.VK_F12)
                send(KeyEvent.KEY_RELEASED, KeyEvent.VK_F12)
                for (letter in "eww") {
                    send(KeyEvent.KEY_PRESSED, letter.uppercaseChar().code, letter)
                    send(KeyEvent.KEY_TYPED, KeyEvent.VK_UNDEFINED, letter)
                    send(KeyEvent.KEY_RELEASED, letter.uppercaseChar().code, letter)
                }
                send(KeyEvent.KEY_PRESSED, KeyEvent.VK_BACK_SPACE, '\b')
                send(KeyEvent.KEY_TYPED, KeyEvent.VK_UNDEFINED, '\b')
                send(KeyEvent.KEY_RELEASED, KeyEvent.VK_BACK_SPACE, '\b')
                assertEquals(null, words(), "the card is not there yet")
            }
            await("the card has other words") { words() == "ew" }
            onAwt { InterfaceFrames.request() }
            key(KeyEvent.KEY_PRESSED, KeyEvent.VK_E, 'e')
            key(KeyEvent.KEY_TYPED, KeyEvent.VK_UNDEFINED, 'e')
            await("the card has other words") { words() == "ewe" }
            assertEquals(emptyList(), onAwt { heard.toList() }, "nothing typed on the card's way is the program's")
        } finally {
            onAwt { exit.get()?.invoke() }
            application.join(TimeUnit.SECONDS.toMillis(60))
        }
        assertEquals(false, application.isAlive)
    }

    @Test
    fun aProgramOpensTheCardByItsOwnKeyAndKeepsItsReportsItself() {
        BugReports.source = BugSource("keys", "1", "Keys", attachments = { mapOf("state.txt" to "two chosen".encodeToByteArray()) })
        val kept = CompletableFuture<Pair<String, String?>>()
        toolkit.bugs.BugFiling.filer = toolkit.bugs.BugFiler { description, source, _, _, _, _, _, _, _ ->
            kept.complete(description to source.attachments()["state.txt"]?.decodeToString())
            "/reports/report-001"
        }
        val scene = AtomicReference<SceneWindow>()
        val exit = AtomicReference<() -> Unit>()
        val reporter = AtomicReference<toolkit.ui.BugReporter>()
        val application = Thread {
            runApplication {
                exit.set(::exitApplication)
                AppWindow(
                    onCloseRequest = {}, title = "feedback by another key",
                    state = WindowState(position = OffScreen.position(WindowPosition.PlatformDefault), size = DpSize(900.dp, 700.dp)),
                    // The person chose F8 instead.
                    onPreviewKeyEvent = { event ->
                        (event.key == Key.F8).also { if (it && event.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) reporter.get().start() }
                    },
                    ownsKey = { it.key == Key.F8 || it.key == Key.F12 },
                ) {
                    scene.set(LocalSceneWindow.current)
                    reporter.set(checkNotNull(toolkit.ui.LocalBugReporter.current))
                    EditorTheme { Box(Modifier.fillMaxSize().background(Theme.colors.window)) }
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
        fun press(code: Int) = onAwt {
            val canvas = scene.get().canvas
            for (id in listOf(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) canvas.dispatchEvent(KeyEvent(canvas, id, System.currentTimeMillis(), 0, code, KeyEvent.CHAR_UNDEFINED))
        }
        try {
            await("the window never showed") { scene.get()?.window?.isShowing == true && reporter.get() != null }
            press(KeyEvent.VK_F12)
            assertEquals(false, onAwt { reporter.get().takesKeys }, "F12 is the program's own now")
            press(KeyEvent.VK_F8)
            await("the card never opened") { reporter.get().draft != null }
            onAwt {
                val draft = checkNotNull(reporter.get().draft)
                draft.description = "The hole moved"
                draft.type = toolkit.bugs.FeedbackType.BUG
                reporter.get().file(draft)
            }
            assertEquals("The hole moved" to "two chosen", kept.get(60, TimeUnit.SECONDS))
        } finally {
            onAwt { exit.get()?.invoke() }
            application.join(TimeUnit.SECONDS.toMillis(60))
        }
    }
}
