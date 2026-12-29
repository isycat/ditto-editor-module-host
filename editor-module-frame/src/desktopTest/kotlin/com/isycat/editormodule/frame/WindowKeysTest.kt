package com.isycat.editormodule.frame

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.SaveOutcome
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.InputRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.TextFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A drawing with a view and a panel floating over it at each side, whose numbers are its work. */
internal class Drawing(override val title: String) : EditorDocument {
    override val file: FilePath = FilePath.of("/drawings/$title")
    override val undo = null
    override var dirty by mutableStateOf(false)
    var width by mutableStateOf<Double?>(1.0)
    var height by mutableStateOf<Double?>(null)
    var closed = false
    var saved: Double? = null
    val places = PanelPlaces(listOf("size"), listOf("paint"))
    val view = FocusRequester()
    val left = FocusRequester()
    val right = FocusRequester()
    var at by mutableStateOf("")

    override suspend fun saveAndWait(): SaveOutcome {
        saved = width
        dirty = false
        return SaveOutcome.Saved
    }

    override fun close() {
        closed = true
    }

    private fun Modifier.told(name: String) = onFocusChanged { if (it.hasFocus) at = name else if (at == name) at = "" }

    @Composable
    override fun Content(modifier: Modifier) = Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().focusRequester(view).told("view").focusable())
        PanelArea(
            places,
            listOf(
                PanelSpec("size", "Size") {
                    PropertyRow("Width") {
                        NumberField(width, {
                            width = it
                            dirty = true
                        }, "Width", Modifier.focusRequester(left).told("left"))
                    }
                },
                PanelSpec("paint", "Paint") {
                    PropertyRow("Height") {
                        NumberField(height, {
                            height = it
                            dirty = true
                        }, "Height", Modifier.focusRequester(right).told("right"))
                    }
                },
            ),
        )
    }
}

internal val noDialogs = object : HostDialogs {
    override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
}

/** The keys of every program's window: Ctrl+Tab by last use, F6 round its parts, Tab for the floating panels; and what is typed as a key takes its tab away. */
@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
class WindowKeysTest {
    private val quits = ArrayList<Unit>()
    private val state = HostDocuments("Drawings", HostExtensions.of(emptyList()), Log(), noDialogs, CoroutineScope(Dispatchers.Unconfined), onQuit = { quits += Unit }, platform = testPlatform())
    private val a = Drawing("a").also(state::show)
    private val b = Drawing("b").also(state::show)
    private val c = Drawing("c").also(state::show)
    private lateinit var scene: ImageComposeScene
    private var time = 0L

    private fun drawn() = repeat(3) { scene.render(time++ * 16_000_000) }

    /** [ctrl] is a Mac's Command, but with Tab, which goes by Control there too. */
    private fun event(key: Key, down: Boolean, ctrl: Boolean = false, shift: Boolean = false) {
        val command = ctrl && state.settings.keymap.mac && key != Key.Tab && key != Key.CtrlLeft
        scene.sendKeyEvent(KeyEvent(key, if (down) KeyEventType.KeyDown else KeyEventType.KeyUp, isCtrlPressed = ctrl && !command, isMetaPressed = command, isShiftPressed = shift))
    }

    private fun press(key: Key, ctrl: Boolean = false, shift: Boolean = false) {
        event(key, true, ctrl, shift)
        event(key, false, ctrl, shift)
        drawn()
    }

    private fun holdingCtrl(keys: () -> Unit) {
        event(Key.CtrlLeft, true, ctrl = true)
        keys()
        event(Key.CtrlLeft, false)
        drawn()
    }

    private fun window(test: () -> Unit) {
        val keys = InputRouter(state, TextFocus()) {}
        val program = EditorProgram("drawings", "Drawings") { toolkit.ui.Label("Start") }
        scene = ImageComposeScene(1200, 800, Density(1f)) {
            EditorTheme { Box(Modifier.fillMaxSize()) { EditorWindow(state, program, LayerWindows, keys, composeKeys = true, search = {}, searching = false, onSearched = {}) } }
        }
        try {
            drawn()
            test()
        } finally {
            scene.close()
        }
    }

    /** Enters the width of [drawing], in front and [from] wide, and takes its last digit off, the keyboard staying there. */
    private fun type(drawing: Drawing, from: Double) {
        drawing.width = from
        drawing.dirty = false
        drawn()
        drawing.left.requestFocus()
        drawn()
        assertEquals("left", drawing.at)
        press(Key.MoveEnd)
        press(Key.Backspace)
        assertEquals(from, drawing.width, "typed and not yet kept")
    }

    @Test
    fun ctrlTabGoesBackByLastUseWhileCtrlIsHeld() = window {
        state.show(a)
        drawn()
        holdingCtrl { press(Key.Tab, ctrl = true) }
        assertSame(c, state.front, "the one used before")
        holdingCtrl { press(Key.Tab, ctrl = true) }
        assertSame(a, state.front, "and back")
        holdingCtrl {
            press(Key.Tab, ctrl = true)
            press(Key.Tab, ctrl = true)
        }
        assertSame(b, state.front, "held, one further")
        holdingCtrl { press(Key.Tab, ctrl = true, shift = true) }
        assertSame(c, state.front, "the other way, the one used longest ago")
    }

    @Test
    fun aSecondTabPressedAsTheFirstsTabIsStillComingCounts() {
        for (frames in 0..2) window {
            state.show(c)
            drawn()
            c.view.requestFocus()
            drawn()
            event(Key.CtrlLeft, true, ctrl = true)
            repeat(2) {
                event(Key.Tab, true, ctrl = true)
                event(Key.Tab, false, ctrl = true)
                repeat(frames) { scene.render(time++ * 16_000_000) }
            }
            event(Key.CtrlLeft, false)
            assertSame(a, state.front, "with $frames frames between")
            state.show(a)
            state.show(b)
        }
    }

    @Test
    fun ctrlShiftTBringsBackTheLastClosedTabThenTheOneBefore() = window {
        state.close(b)
        state.close(c)
        drawn()
        assertEquals(listOf<EditorDocument>(a), state.documents.toList())
        // Their files are not there: both are passed over, and nothing comes.
        press(Key.T, ctrl = true, shift = true)
        assertEquals(listOf<EditorDocument>(a), state.documents.toList())
        assertFalse(state.reopen(), "none left")
    }

    @Test
    fun f6GoesRoundTheWindowsParts() = window {
        c.view.requestFocus()
        drawn()
        assertEquals("view", c.at)
        // A panel's heading is the first in it, its field the next.
        press(Key.F6)
        press(Key.Tab)
        assertEquals("right", c.at)
        press(Key.F6)
        assertEquals("", c.at, "the title bar, nothing being below or in a status bar")
        press(Key.F6)
        press(Key.Tab)
        assertEquals("left", c.at)
        press(Key.F6)
        assertEquals("view", c.at)
        press(Key.F6, shift = true)
        press(Key.Tab)
        assertEquals("left", c.at, "Shift+F6 goes back")
    }

    /** After a press of the pointer, which hides the ring, F6 shows where it brought the keyboard, at every part it goes to but the view. What it says of itself may show beside it. */
    @Test
    fun f6ShowsWhereTheKeyboardWent() = window {
        fun picture(): List<Int> {
            repeat(40) { drawn() }
            val map = scene.render(time++ * 16_000_000).toComposeImageBitmap().toPixelMap()
            return map.buffer.toList()
        }
        fun changed(one: List<Int>, other: List<Int>) = one.indices.filter { one[it] != other[it] }.map { Offset((it % 1200).toFloat(), (it / 1200).toFloat()) }
        c.view.requestFocus()
        val at = Offset(600f, 500f)
        scene.sendPointerEvent(PointerEventType.Press, at, button = PointerButton.Primary, buttons = PointerButtons(isPrimaryPressed = true))
        scene.sendPointerEvent(PointerEventType.Release, at, button = PointerButton.Primary, buttons = PointerButtons())
        val before = picture()
        press(Key.F6)
        val right = changed(before, picture())
        assertTrue(right.count { it.x > 700f && it.y > 60f } > 40, "the ring in the panel at the right: ${right.size}")
        press(Key.F6)
        val title = changed(before, picture())
        assertTrue(title.count { it.y < 60f } > 40, "in the title bar: ${title.size}")
        press(Key.F6)
        val left = changed(before, picture())
        assertTrue(left.count { it.x < 500f && it.y > 60f } > 40, "in the panel at the left: ${left.size}")
    }

    /** Presses the tab at [x] of the title bar. */
    private fun click(x: Float) {
        val at = Offset(x, 20f)
        scene.sendPointerEvent(PointerEventType.Move, at)
        scene.sendPointerEvent(PointerEventType.Press, at, button = PointerButton.Primary, buttons = PointerButtons(isPrimaryPressed = true))
        drawn()
        scene.sendPointerEvent(PointerEventType.Release, at, button = PointerButton.Primary, buttons = PointerButtons())
        drawn()
    }

    @Test
    fun aTabPressedLeavesTheKeysToItsDocument() = window {
        // The first tab, found by pressing along the title bar after its other buttons; its cross is at its other end.
        state.show(b)
        drawn()
        var x = 130f
        while (state.front !== a) {
            state.show(b)
            drawn()
            x += 10f
            assertTrue(x < 400f, "a tab for each drawing")
            click(x)
        }
        x += 10f
        for (had in listOf("view", "left")) {
            state.show(b)
            drawn()
            (if (had == "view") b.view else b.left).requestFocus()
            drawn()
            click(x)
            assertSame(a, state.front)
            assertEquals("view", a.at, "come forward, from the other's $had")
            assertTrue(state.keysToFront)
            click(x)
            assertEquals("view", a.at, "its own tab, once more")
            assertTrue(state.keysToFront)
            a.right.requestFocus()
            drawn()
            assertEquals("right", a.at)
            click(x)
            assertEquals("view", a.at, "its own tab, from a panel")
        }
        assertEquals(3, state.documents.size)
    }

    @Test
    fun aNumberEnteredKeepsTheKeyboardAsItsFieldComes() = window {
        c.view.requestFocus()
        drawn()
        c.right.requestFocus()
        repeat(4) {
            scene.render(time++ * 16_000_000)
            assertEquals("right", c.at, "after frame ${it + 1}")
        }
    }

    @Test
    fun tabHidesThePanelsOfTheView() = window {
        c.view.requestFocus()
        drawn()
        press(Key.Tab)
        assertTrue(c.places.hidden)
        press(Key.Tab)
        assertFalse(c.places.hidden)
        c.left.requestFocus()
        drawn()
        press(Key.Tab)
        assertFalse(c.places.hidden, "in a field Tab goes on")
    }

    @Test
    fun tabHidesThemWithTheKeyboardNowhere() = window {
        press(Key.Tab)
        assertTrue(c.places.hidden)
        press(Key.Tab)
        assertFalse(c.places.hidden)
        press(Key.F6, shift = true)
        press(Key.F6, shift = true)
        assertEquals("", c.at, "in the title bar")
        press(Key.Tab)
        assertFalse(c.places.hidden, "on the title bar's buttons Tab goes on")
    }

    @Test
    fun aValueTypedIsKeptAsItsTabCloses() = window {
        type(c, 71.0)
        press(Key.W, ctrl = true)
        assertEquals(7.0, c.width)
        assertEquals(listOf<EditorDocument>(c), state.asking?.documents, "it asks before it goes")
        assertFalse(c.closed)
        state.cancelAsked()
        assertNull(state.asking)
        // As a middle press on its tab closes it.
        type(c, 81.0)
        state.close(c)
        assertEquals(8.0, c.width)
        assertEquals(listOf<EditorDocument>(c), state.asking?.documents)
    }

    @Test
    fun aValueTypedIsKeptAsAnotherTabComesAsItIsSavedAndAsTheProgramQuits() = window {
        type(c, 71.0)
        press(Key.S, ctrl = true)
        assertEquals(7.0, c.saved, "saved with it")
        assertFalse(c.dirty)
        type(c, 81.0)
        holdingCtrl { press(Key.Tab, ctrl = true) }
        assertSame(b, state.front)
        assertEquals(8.0, c.width, "kept by the drawing it was typed for")
        assertEquals(1.0, b.width)
        type(b, 91.0)
        state.quit()
        assertEquals(9.0, b.width)
        assertEquals(setOf<EditorDocument>(b, c), state.asking?.documents?.toSet())
        assertTrue(quits.isEmpty())
    }
}
