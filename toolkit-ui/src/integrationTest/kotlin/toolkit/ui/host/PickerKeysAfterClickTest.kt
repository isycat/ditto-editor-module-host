package toolkit.ui.host

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.FilePicker
import toolkit.ui.FilesInWindow
import toolkit.ui.LocalFileDialogs
import toolkit.ui.LocalFilesInWindow
import toolkit.ui.OffScreen
import toolkit.ui.WindowFileDialogs
import java.awt.EventQueue
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The file picker of a real window still hears its keys after its Back was pressed, which is off by then (EDITOR-ALIGN-40). */
class PickerKeysAfterClickTest {
    private fun <T> onAwt(block: () -> T): T {
        val done = CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(120, TimeUnit.SECONDS)
    }

    private val window = AtomicReference<java.awt.Window>()
    private val picker = AtomicReference<FilePicker>()
    private val canvas get() = checkNotNull(SceneWindow.of(window.get())).canvas

    /** Lets the window draw what the last press did. */
    private fun settle() = repeat(12) {
        onAwt { InterfaceFrames.request() }
        Thread.sleep(25)
    }

    private fun press(key: Int, held: Int = 0) {
        onAwt {
            for (id in listOf(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) {
                canvas.dispatchEvent(KeyEvent(canvas, id, System.currentTimeMillis(), held, key, KeyEvent.CHAR_UNDEFINED, KeyEvent.KEY_LOCATION_STANDARD))
            }
        }
        settle()
    }

    private fun clickBack() {
        onAwt {
            // The dialog is 640 high at most, in the middle and 16 from the window's sides; its row of buttons lies under a heading of 56.
            val top = (canvas.height - minOf(640, canvas.height - 32)) / 2
            val (x, y) = 16 + 14 + 20 to top + 56 + 20
            for ((id, held) in listOf(MouseEvent.MOUSE_MOVED to 0, MouseEvent.MOUSE_PRESSED to InputEvent.BUTTON1_DOWN_MASK, MouseEvent.MOUSE_RELEASED to 0)) {
                canvas.dispatchEvent(MouseEvent(canvas, id, System.currentTimeMillis(), held, x, y, if (id == MouseEvent.MOUSE_MOVED) 0 else 1, false, if (id == MouseEvent.MOUSE_MOVED) 0 else MouseEvent.BUTTON1))
            }
        }
        settle()
    }

    private fun await(what: String, holds: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
        while (!onAwt(holds)) {
            check(System.nanoTime() < until) { "$what: ${onAwt { picker.get()?.state }}" }
            onAwt { InterfaceFrames.request() }
        }
        settle()
    }

    private fun open(directory: FilePath) = await("${directory.name} never opened") { picker.get()?.state?.replace('\\', '/')?.startsWith("$directory: ") == true }

    @OptIn(DelicateCoroutinesApi::class)
    @Test
    fun theKeysWorkAfterBackIsPressed() {
        val root = Disk.temporaryDirectory("picker-clicks")
        val inner = root.resolve("trees")
        val file = inner.resolve("ash.plant")
        Disk.write(file, byteArrayOf(1))
        val exit = AtomicReference<() -> Unit>()
        val application = Thread {
            runApplication {
                exit.set(::exitApplication)
                AppWindow(
                    onCloseRequest = {}, title = "picker",
                    state = WindowState(position = OffScreen.position(WindowPosition.PlatformDefault), size = DpSize(1000.dp, 740.dp)),
                ) {
                    this@PickerKeysAfterClickTest.window.set(this.window)
                    EditorTheme {
                        CompositionLocalProvider(LocalFilesInWindow provides FilesInWindow()) {
                            WindowFileDialogs {
                                Box(Modifier.fillMaxSize())
                                picker.set(LocalFileDialogs.current as FilePicker)
                            }
                        }
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        try {
            await("no window") { picker.get() != null }
            val answer = GlobalScope.async(Dispatchers.Default) { picker.get().openFile("Open a plant", root, listOf("*.plant"), "Plants") }
            open(root)
            press(KeyEvent.VK_DOWN)
            press(KeyEvent.VK_ENTER)
            open(inner)
            clickBack()
            open(root)
            press(KeyEvent.VK_ENTER)
            open(inner)
            clickBack()
            open(root)
            // A Mac steps with Command, where Option types letters.
            press(KeyEvent.VK_RIGHT, if (System.getProperty("os.name").startsWith("Mac")) InputEvent.META_DOWN_MASK else InputEvent.ALT_DOWN_MASK)
            open(inner)
            press(KeyEvent.VK_BACK_SPACE)
            open(root)
            press(KeyEvent.VK_ESCAPE)
            await("never cancelled") { answer.isCompleted }
            assertNull(runBlocking { answer.await() })
            assertTrue(!onAwt { picker.get().showing })
        } finally {
            onAwt { exit.get()?.invoke() }
            application.join(TimeUnit.SECONDS.toMillis(60))
            Disk.delete(file)
            for (directory in listOf(inner, root)) Disk.delete(directory)
        }
    }
}
