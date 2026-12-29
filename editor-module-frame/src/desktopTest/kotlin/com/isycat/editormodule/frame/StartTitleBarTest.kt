package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Command
import toolkit.appshell.keys.Keymap
import toolkit.ui.EditorTheme
import toolkit.ui.MenuItem
import toolkit.ui.WindowControls
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The title bar of a window that opens before anything is open in it. */
@OptIn(InternalComposeUiApi::class)
class StartTitleBarTest {
    private val done = ArrayList<String>()
    private val asked = FocusRequester()
    private val keymap = Keymap(Command.STANDARD)
    private val controls = object : WindowControls {
        override val maximised = false
        override fun minimise() { done += "minimise" }
        override fun toggleMaximised() { done += "maximise" }
        override fun move() {}
    }

    private fun shown(waiting: Boolean = false, width: Int = 980, dialog: () -> Boolean = { false }, act: ImageComposeScene.(StartBar) -> Unit) {
        val bar = StartBar()
        toolkit.ui.InterfaceLook.opens(width.dp)
        val scene = ImageComposeScene(width, 620, Density(1f)) {
            EditorTheme {
                Box(Modifier.fillMaxSize().routesKeys(bar)) {
                    if (dialog()) Box(Modifier.focusRequester(asked).focusTarget()).also { LaunchedEffect(Unit) { asked.requestFocus() } }
                    StartTitleBar(
                        "Example", bar, keymap,
                        menu = { listOf(MenuItem("Preferences", keymap.label(Command.PREFERENCES)) { done += "preferences" }, MenuItem("Quit", enabled = false)) },
                        onClose = { done += "close" }, controls = controls, mark = null, onNew = { done += "new" }, startTab = false, waiting = waiting,
                    )
                }
            }
        }
        try {
            scene.settle()
            scene.act(bar)
        } finally {
            scene.close()
            toolkit.ui.InterfaceLook.opens(980.dp)
        }
    }

    private var frame = 0L
    private fun ImageComposeScene.settle() = repeat(3) { render(16_000_000L * frame++).close() }

    private fun ImageComposeScene.press(x: Float) {
        for (type in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) sendPointerEvent(type, Offset(x, 20f))
        settle()
    }

    /** Command on a Mac. */
    private fun ctrl(key: Key) = KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = !keymap.mac, isMetaPressed = keymap.mac)

    @Test
    fun itsButtonsAct() = shown { bar ->
        press(963f)
        press(895f)
        assertEquals(listOf("close", "minimise"), done)
        press(140f)
        assertTrue(bar.menuOpen || "new" in done, "the menu or the + stands after the name")
    }

    @Test
    fun itsKeysAct() = shown { bar ->
        assertTrue(bar.key(ctrl(Key.N)))
        assertTrue(bar.key(ctrl(Key.Comma)), "a key a row of the menu names")
        assertFalse(bar.key(ctrl(Key.J)))
        assertEquals(listOf("new", "preferences"), done)
        assertTrue(bar.key(ctrl(Key.K)))
        assertTrue(bar.searching)
        settle()
        assertFalse(bar.key(ctrl(Key.N)), "quick search has the keyboard")
        assertTrue(bar.key(ctrl(Key.K)))
        assertFalse(bar.searching)
    }

    /** The keys come through the content, which hears none while nothing in it has the keyboard. */
    @Test
    fun itsKeysActAfterWhatHadTheKeyboardHasGone() {
        var asks by mutableStateOf(false)
        shown(dialog = { asks }) {
            sendKeyEvent(ctrl(Key.N))
            assertEquals(listOf("new"), done, "nothing has had it yet")
            asks = true
            settle()
            asks = false
            settle()
            sendKeyEvent(ctrl(Key.N))
            assertEquals(listOf("new", "new"), done)
        }
    }

    /** Under 600 wide: the mark, the menu, the name and the search, beside the window's buttons; undo, redo and + are not there. */
    @Test
    fun aNarrowOneHasFourThings() = shown(width = 520) { bar ->
        fun every(from: Int, to: Int) { for (x in from..to step 12) { press(x.toFloat()); if (bar.menuOpen || bar.searching) return } }
        every(8, 90)
        assertTrue(bar.menuOpen)
        assertEquals(emptyList(), done)
    }

    @Test
    fun whileSomethingOpensOnlyTheWindowsOwnButtonsAct() = shown(waiting = true) { bar ->
        assertFalse(bar.key(ctrl(Key.N)))
        for (x in 60..860 step 20) press(x.toFloat())
        assertFalse(bar.menuOpen || bar.searching)
        done.removeAll { it == "maximise" }
        assertEquals(emptyList(), done)
        press(963f)
        assertEquals(listOf("close"), done)
    }
}
