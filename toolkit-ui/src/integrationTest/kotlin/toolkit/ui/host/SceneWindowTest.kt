@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package toolkit.ui.host

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import toolkit.ui.OffScreen
import java.awt.EventQueue
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The one-window host: the scene is laid out at exactly the surface's size in device pixels, a click reaches the
 * interface, a popup opens as a layer of the same scene and draws the frame after the click, and keys, input methods,
 * the clipboard and drops reach the interface as they do in Compose's own windows. Off every screen.
 */
class SceneWindowTest {
    /** Runs [block] on AWT's event thread and waits for it; a bound only so a hung thread fails rather than waits for ever. */
    private fun <T> onAwt(block: () -> T): T {
        val done = java.util.concurrent.CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        try {
            return done.get(HUNG_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
        } catch (failed: java.util.concurrent.ExecutionException) {
            throw failed.cause ?: failed
        } catch (late: java.util.concurrent.TimeoutException) {
            // What AWT's event thread was doing instead.
            val awt = Thread.getAllStackTraces().entries.firstOrNull { it.key.name.startsWith("AWT-EventQueue") }
            throw AssertionError("AWT's event thread did not run it within $HUNG_SECONDS s: ${awt?.value?.take(12)?.joinToString("; ")}", late)
        }
    }

    /**
     * Waits for [ready], frame by frame of [window]'s: counted in frames, not time, so a loaded machine only makes it
     * slower; fails after [FRAMES] frames without it.
     */
    private fun waitFor(window: SceneWindow, what: String, ready: () -> Boolean) {
        repeat(FRAMES) {
            if (onAwt(ready)) return
            nextFrame(window)
        }
        check(onAwt(ready)) { "no $what in $FRAMES frames" }
    }

    /** Has [window] draw a frame and waits until it has. */
    private fun nextFrame(window: SceneWindow) {
        onAwt { window.capture() }.get(HUNG_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
    }

    /** Opens a window of [content] off every screen, runs [test] once it has drawn, and closes it. */
    private fun withWindow(clipboard: java.awt.datatransfer.Clipboard = java.awt.datatransfer.Clipboard("host test"), content: @androidx.compose.runtime.Composable () -> Unit, test: (SceneWindow) -> Unit) {
        val window = onAwt { SceneWindow("host test", clipboard, content = content).also { it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 640, 480)) } }
        try {
            nextFrame(window)
            test(window)
        } finally {
            onAwt { window.close() }
        }
    }


    /**
     * A window with nothing to show yet (one opening maximised, before it stands maximised) draws no frame, however many
     * are asked for, and draws its first once it has what it shows: the first frame on the screen is never an empty one.
     */
    @Test
    fun aWindowWithNothingToShowYetDrawsNoFrameUntilItHasIt() {
        val window = onAwt {
            SceneWindow("host test", java.awt.datatransfer.Clipboard("host test"), content = { Box(Modifier) }).also {
                it.awaitsContent = true
                it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 640, 480))
            }
        }
        try {
            // Frames asked for, each given the interface thread's turn to run in.
            repeat(8) {
                onAwt { InterfaceFrames.request() }
                Thread.sleep(40)
                onAwt { }
            }
            assertEquals(0L, onAwt { window.frames }, "it drew before it had what it shows")
            onAwt { window.awaitsContent = false }
            nextFrame(window)
            assertTrue(onAwt { window.frames } >= 1L, "it draws once it has what it shows")
        } finally {
            onAwt { window.close() }
        }
    }

    /**
     * Two who ask for the window's next frame before it draws each get a picture of their own, to close when they are
     * done. Handed the same one, the second read it after the first had closed it, which ended the process (12-24).
     */
    @Test
    fun eachWhoAsksForAFrameGetsAPictureOfTheirOwn() = withWindow(content = { Box(Modifier.fillMaxSize().background(Color.Red)) }) { window ->
        val (first, second) = onAwt { window.capturePixels() to window.capturePixels() }
        val one = first.get(HUNG_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
        val other = second.get(HUNG_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
        one.close()
        // Asked before it is read: reading a closed picture ends the process, and this test with it.
        assertTrue(!other.isClosed, "the second picture went with the first")
        assertEquals(java.awt.Color.RED.rgb, other.getColor(other.width / 2, other.height / 2))
        other.close()
        val both = onAwt { window.capture() to window.capture() }
        for (picture in listOf(both.first, both.second)) {
            val image = picture.get(HUNG_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(java.awt.Color.RED.rgb, image.getRGB(image.width / 2, image.height / 2))
        }
    }

    private fun SceneWindow.mouse(id: Int, x: Int, y: Int, modifiers: Int = 0, button: Int = MouseEvent.NOBUTTON) =
        canvas.dispatchEvent(MouseEvent(canvas, id, System.currentTimeMillis(), modifiers, x, y, 1, false, button))

    private fun SceneWindow.click(x: Int, y: Int) {
        mouse(MouseEvent.MOUSE_MOVED, x, y)
        mouse(MouseEvent.MOUSE_PRESSED, x, y, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1)
        mouse(MouseEvent.MOUSE_RELEASED, x, y, 0, MouseEvent.BUTTON1)
    }

    /**
     * A key pressed and released as Windows' keyboard sends it: its press, the character it types (if any), its release.
     * With Ctrl held a letter types its control character, Ctrl+C the end of text (3); with Cmd held a Mac types nothing.
     */
    private fun SceneWindow.press(code: Int, letter: Char = KeyEvent.CHAR_UNDEFINED, modifiers: Int = 0) {
        val now = System.currentTimeMillis()
        val char = if (modifiers and InputEvent.CTRL_DOWN_MASK != 0 && letter in 'a'..'z') (letter - 'a' + 1).toChar() else letter
        canvas.dispatchEvent(KeyEvent(canvas, KeyEvent.KEY_PRESSED, now, modifiers, code, char, KeyEvent.KEY_LOCATION_STANDARD))
        if (char != KeyEvent.CHAR_UNDEFINED && modifiers and InputEvent.META_DOWN_MASK == 0) canvas.dispatchEvent(KeyEvent(canvas, KeyEvent.KEY_TYPED, now, modifiers, KeyEvent.VK_UNDEFINED, char))
        canvas.dispatchEvent(KeyEvent(canvas, KeyEvent.KEY_RELEASED, now, modifiers, code, char, KeyEvent.KEY_LOCATION_STANDARD))
    }

    private fun SceneWindow.type(text: String) = text.forEach { press(KeyEvent.getExtendedKeyCodeForChar(it.code), it) }

    /** A focusable popup closes on an Escape nothing in it used, as in Compose's own windows, and on none that was used; then Escape is the window's again. */
    @Test
    fun anEscapeNothingUsedClosesThePopupOpenedLast() {
        val open = mutableStateOf(listOf("first", "second"))
        var used by mutableStateOf(false)
        val heard = ArrayList<Key>()
        withWindow(content = {
            Box(Modifier.fillMaxSize()) {
                for (name in open.value) androidx.compose.runtime.key(name) {
                    Popup(onDismissRequest = { open.value -= name }, properties = PopupProperties(focusable = true)) {
                        val focus = remember { androidx.compose.ui.focus.FocusRequester() }
                        Box(Modifier.size(50.dp).onKeyEvent { used }.focusRequester(focus).focusTarget())
                        LaunchedEffect(Unit) { focus.requestFocus() }
                    }
                }
            }
        }) { window ->
            nextFrame(window)
            onAwt { window.onKeyEvent = { if (it.type == KeyEventType.KeyDown) heard += it.key; false } }
            used = true
            onAwt { window.press(KeyEvent.VK_ESCAPE) }
            nextFrame(window)
            assertEquals(listOf("first", "second"), onAwt { open.value }, "one its content used")
            used = false
            for (left in listOf(listOf("first"), emptyList(), emptyList())) {
                onAwt { window.press(KeyEvent.VK_ESCAPE) }
                nextFrame(window)
                nextFrame(window)
                assertEquals(left, onAwt { open.value })
            }
            assertEquals(List(3) { Key.Escape }, onAwt { heard.toList() }, "the window hears it first")
            // What the window itself uses closes nothing.
            onAwt { window.onKeyEvent = { true }; open.value = listOf("third") }
            nextFrame(window)
            nextFrame(window)
            onAwt { window.press(KeyEvent.VK_ESCAPE) }
            nextFrame(window)
            assertEquals(listOf("third"), onAwt { open.value })
        }
    }

    /** A key the window takes before its content types nothing in it: Linux sends Ctrl+comma's comma after its press. */
    @Test
    fun aKeyTheWindowTakesTypesNothingInAField() {
        var text by mutableStateOf("")
        withWindow(content = { BasicTextField(text, { text = it }, Modifier.size(200.dp, 40.dp).background(Color.DarkGray)) }) { window ->
            onAwt { window.onPreviewKeyEvent = { it.isCtrlPressed && it.key == Key.Comma } }
            onAwt { window.click(20, 20) }
            nextFrame(window)
            onAwt { window.type("a") }
            waitFor(window, "letter typed") { text == "a" }
            onAwt { window.press(KeyEvent.VK_COMMA, ',', InputEvent.CTRL_DOWN_MASK) }
            nextFrame(window)
            onAwt { window.type("b") }
            waitFor(window, "letter after the taken key") { text.endsWith("b") }
            onAwt { window.type(",") }
            waitFor(window, "comma typed on its own") { text.endsWith("b,") }
            assertEquals("ab,", text)
        }
    }

    /**
     * The keys a window gets as it opens go to its interface, before anything in it is clicked: Escape on a dialog just
     * opened cancels it. Its canvas is the window's focus from the start, as the one thing in it; before, the keys went
     * to the window's root pane until a click, and Escape did nothing to a delete confirmation (12-06).
     */
    @Test
    fun whereTheWindowStandsIsAskedOnceAfterEachMoveNotEveryFrame() {
        val onScreen = AtomicReference<androidx.compose.ui.geometry.Offset?>(null)
        var tick by mutableStateOf(0)
        withWindow(content = {
            // A frame laid out anew each time it is changed, and where its content stands on the screen.
            Box(
                Modifier.size((100 + tick % 2).dp).background(Color.DarkGray)
                    .onGloballyPositioned { onScreen.set(it.positionOnScreen()) },
            )
        }) { window ->
            val asked = onAwt { window.originsAsked }
            repeat(STILL_FRAMES) {
                onAwt { tick++ }
                nextFrame(window)
            }
            assertTrue(onAwt { window.originsAsked } - asked <= 1, "asked ${onAwt { window.originsAsked } - asked} times in $STILL_FRAMES frames of a still window")
            val before = checkNotNull(onScreen.get())
            onAwt { window.window.setLocation(window.window.x + MOVED, window.window.y) }
            waitFor(window, "the content placed where the window moved to") {
                tick++
                onScreen.get()?.let { it.x - before.x > MOVED / 2f } == true
            }
        }
    }

    @Test
    fun aWindowsFirstKeysReachItsInterfaceBeforeAnyClick() {
        val heard = java.util.concurrent.atomic.AtomicInteger()
        withWindow(content = { Box(Modifier.size(100.dp).background(Color.DarkGray)) }) { window ->
            window.onPreviewKeyEvent = { event ->
                (event.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && event.key == androidx.compose.ui.input.key.Key.Escape).also { if (it) heard.incrementAndGet() }
            }
            // What the system gives the keys to once the window is active: its focus, or the one it starts with.
            val first = onAwt { window.window.mostRecentFocusOwner }
            assertEquals(window.canvas, first, "the window's keys go to its interface from the start")
            onAwt {
                val now = System.currentTimeMillis()
                first!!.dispatchEvent(KeyEvent(first, KeyEvent.KEY_PRESSED, now, 0, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED, KeyEvent.KEY_LOCATION_STANDARD))
            }
            assertEquals(1, heard.get(), "Escape reached the window's interface")
        }
    }

    @Test
    fun aClickOpensAPopupDrawnInTheSameWindow() {
        val clicks = java.util.concurrent.atomic.AtomicInteger()
        val popupDrawnAt = java.util.concurrent.atomic.AtomicLong()
        var open by mutableStateOf(false)
        lateinit var shown: SceneWindow
        withWindow(content = {
            Box(Modifier.size(100.dp).background(Color.DarkGray).clickable { clicks.incrementAndGet(); open = true }) {
                if (open) Popup(offset = IntOffset(0, 200)) {
                    Box(Modifier.size(80.dp).background(Color.Gray).drawBehind { popupDrawnAt.compareAndSet(0L, shown.frames + 1) })
                }
            }
        }) { window ->
            shown = window
            // On X11 the window manager tells the frame's borders after the window shows, and AWT then sizes the
            // canvas again (630 by 450 guessed, 638 by 455 told, under Openbox): the scene follows in the next frame.
            waitFor(window, "the scene laid out at the surface's size") {
                window.surfaceSize!!.let { (width, height) -> window.laidOut == androidx.compose.ui.unit.IntSize(width, height) }
            }
            val clickedAt = onAwt { window.click(20, 20); window.frames }
            waitFor(window, "the popup drawn") { popupDrawnAt.get() != 0L }
            assertEquals(1, clicks.get())
            assertTrue(popupDrawnAt.get() <= clickedAt + 1, "the popup draws in the frame after the click (drawn in frame ${popupDrawnAt.get()}, clicked after frame $clickedAt)")
        }
    }

    @Test
    fun keysTypeIntoTheFieldWithTheFocusInputMethodsComposeAndThePointerTakesItsShape() {
        val text = AtomicReference("")
        withWindow(content = {
            var value by remember { mutableStateOf(TextFieldValue("")) }
            BasicTextField(
                value, { value = it; text.set(it.text) },
                Modifier.size(200.dp, 40.dp).background(Color.DarkGray).pointerHoverIcon(PointerIcon.Text),

            )
        }) { window ->
            onAwt { window.click(20, 20) }
            waitFor(window, "the text pointer") { window.canvas.cursor.type == java.awt.Cursor.TEXT_CURSOR }
            onAwt { window.type("hi") }
            waitFor(window, "typed text") { text.get() == "hi" }
            nextFrame(window)
            // Backspace edits, as a key the field maps to a command.
            onAwt { window.press(KeyEvent.VK_BACK_SPACE, '\b') }
            waitFor(window, "one character rubbed out") { text.get() == "h" }
            nextFrame(window)
            // Composed by an input method: shown while composing, then committed.
            onAwt {
                val canvas = window.canvas
                fun ime(all: String, committed: Int) = canvas.dispatchEvent(
                    java.awt.event.InputMethodEvent(canvas, java.awt.event.InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, java.text.AttributedString(all).iterator, committed, null, null),
                )
                ime("に", 0)
                ime("日", 1)
            }
            waitFor(window, "composed text") { text.get() == "h日" }
        }
    }

    /** As a field of a file's name has all but its ending selected; an input method says it composes nothing as it is turned on. */
    @Test
    fun whatIsSelectedStaysWhereAnInputMethodSaysItComposesNothing() {
        val now = AtomicReference(TextFieldValue(""))
        withWindow(content = {
            var value by remember { mutableStateOf(TextFieldValue("README.md", androidx.compose.ui.text.TextRange(0, 6))) }
            val keyboard = remember { androidx.compose.ui.focus.FocusRequester() }
            androidx.compose.runtime.LaunchedEffect(Unit) { keyboard.requestFocus() }
            now.set(value)
            BasicTextField(value, { value = it }, Modifier.size(200.dp, 40.dp).focusRequester(keyboard))
        }) { window ->
            repeat(3) { nextFrame(window) }
            fun ime(all: String?, committed: Int) = onAwt {
                val canvas = window.canvas
                canvas.dispatchEvent(java.awt.event.InputMethodEvent(canvas, java.awt.event.InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, all?.let { java.text.AttributedString(it).iterator }, committed, null, null))
            }
            ime(null, 0)
            repeat(3) { nextFrame(window) }
            assertEquals("README.md", now.get().text)
            assertEquals(androidx.compose.ui.text.TextRange(0, 6), now.get().selection)
            // Composed over what is selected, and taken back.
            ime("に", 0)
            waitFor(window, "composed text") { now.get().text == "に.md" }
            ime(null, 0)
            waitFor(window, "nothing composed") { now.get().text == ".md" }
        }
    }

    @Test
    fun copyAndPasteGoThroughTheWindowsClipboard() {
        // A clipboard of the test's own: the system's, which holds whatever the machine's user copied, is never touched.
        val clipboard = java.awt.datatransfer.Clipboard("host test")
        val second = AtomicReference("")
        withWindow(clipboard, content = {
            Column {
                var first by remember { mutableStateOf(TextFieldValue("copy me")) }
                BasicTextField(first, { first = it }, Modifier.size(200.dp, 40.dp).background(Color.DarkGray))
                var other by remember { mutableStateOf(TextFieldValue("")) }
                BasicTextField(other, { other = it; second.set(it.text) }, Modifier.size(200.dp, 40.dp).background(Color.Gray))
            }
        }) { window ->
            // Ctrl, or Cmd on a Mac.
            val command = java.awt.Toolkit.getDefaultToolkit().menuShortcutKeyMaskEx
            onAwt { window.click(20, 20) }
            nextFrame(window)
            onAwt { window.press(KeyEvent.VK_A, 'a', command) }
            nextFrame(window)
            onAwt { window.press(KeyEvent.VK_C, 'c', command) }
            waitFor(window, "the copy on the clipboard") {
                runCatching { clipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor) }.getOrNull() == "copy me"
            }
            onAwt { window.click(20, 60) }
            nextFrame(window)
            onAwt { window.press(KeyEvent.VK_V, 'v', command) }
            waitFor(window, "the paste in the other field") { second.get() == "copy me" }
        }
    }

    @Test
    fun aFileDroppedFromTheSystemReachesTheDropTargetUnderIt() {
        val dropped = AtomicReference<List<java.io.File>?>(null)
        val target = object : androidx.compose.ui.draganddrop.DragAndDropTarget {
            override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
                val drop = event.nativeEvent as? java.awt.dnd.DropTargetDropEvent ?: return false
                @Suppress("UNCHECKED_CAST")
                dropped.set(drop.transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<java.io.File>)
                return true
            }
        }
        withWindow(content = {
            Box(Modifier.size(200.dp).background(Color.DarkGray).dragAndDropTarget({ true }, target))
        }) { window ->
            val files = listOf(java.io.File("dropped.txt"))
            val transferable = object : java.awt.datatransfer.Transferable {
                override fun getTransferDataFlavors() = arrayOf(java.awt.datatransfer.DataFlavor.javaFileListFlavor)
                override fun isDataFlavorSupported(flavor: java.awt.datatransfer.DataFlavor) = flavor == java.awt.datatransfer.DataFlavor.javaFileListFlavor
                override fun getTransferData(flavor: java.awt.datatransfer.DataFlavor): Any = files
            }
            onAwt {
                val context = window.canvas.dropTarget.dropTargetContext
                val point = java.awt.Point(30, 30)
                val listener = window.canvas.dropTarget
                val copy = java.awt.dnd.DnDConstants.ACTION_COPY
                listener.dragEnter(java.awt.dnd.DropTargetDragEvent(context, point, copy, copy))
                listener.dragOver(java.awt.dnd.DropTargetDragEvent(context, point, copy, copy))
                listener.drop(object : java.awt.dnd.DropTargetDropEvent(context, point, copy, copy) {
                    override fun getTransferable() = transferable
                    override fun acceptDrop(dropAction: Int) = Unit
                    override fun dropComplete(success: Boolean) = Unit
                })
            }
            assertEquals(files, dropped.get())
        }
    }

    private companion object {
        /** Frames a condition has to come true in. */
        const val FRAMES = 300

        /** Frames a still window draws while the test counts what it asks of the system. */
        const val STILL_FRAMES = 20

        /** How far the test moves the window, in its pixels. */
        const val MOVED = 37

        /** Seconds after which AWT's event thread, or a frame, is taken for hung. */
        const val HUNG_SECONDS = 120L
    }
}
