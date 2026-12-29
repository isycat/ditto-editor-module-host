@file:OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)

package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.unit.Density
import com.isycat.compose.ditto.SelectableText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Keys on text a person selected, in Compose's native macOS, whose own SelectionContainer ends the program at any of them. */
class MacSelectableTextTest {
    private class Copied(private val system: Clipboard) : Clipboard {
        var text: String? = null

        override suspend fun getClipEntry(): ClipEntry? = null

        override suspend fun setClipEntry(clipEntry: ClipEntry?) {
            text = clipEntry?.getPlainText()
        }

        override val nativeClipboard: NativeClipboard get() = system.nativeClipboard
    }

    private lateinit var copied: Copied
    private val left = ArrayList<Key>()

    @Test
    fun commandCCopiesAndOtherKeysGoOn() = selected({ SelectableText { it() } }) { press ->
        press(Key.A, false)
        press(Key.C, false)
        press(Key.Escape, false)
        assertEquals(listOf(Key.A, Key.C, Key.Escape), left, "what is around the text hears them")
        assertNull(copied.text)
        press(Key.C, true)
        assertEquals("words", copied.text)
        assertEquals(3, left.size, "the copy is the text's")
    }

    /** Once Compose has this function, SelectableText needs nothing of its own on macOS. */
    @Test
    fun composesOwnStillThrows() = selected({ SelectionContainer { it() } }) { press ->
        assertFailsWith<NotImplementedError> { press(Key.A, false) }
    }

    /** Runs [test] with the first word of a text in [container] selected by a double click. */
    private fun selected(container: @Composable (@Composable () -> Unit) -> Unit, test: (press: (Key, Boolean) -> Unit) -> Unit) {
        val scene = ImageComposeScene(300, 100, Density(1f)) {
            val system = LocalClipboard.current
            copied = Copied(system)
            CompositionLocalProvider(LocalClipboard provides copied) {
                Box(Modifier.onKeyEvent { if (it.type == KeyEventType.KeyDown) left += it.key; false }) { container { BasicText("words more") } }
            }
        }
        var time = 0L
        fun frames() = repeat(3) { scene.render(time).close(); time += 16_000_000 }
        try {
            frames()
            val at = Offset(10f, 8f)
            var millis = 1_000L
            fun pointer(type: PointerEventType, held: Boolean, button: PointerButton? = PointerButton.Primary) {
                millis += 20
                scene.sendPointerEvent(type, at, timeMillis = millis, buttons = PointerButtons(isPrimaryPressed = held), button = button)
            }
            pointer(PointerEventType.Move, false, null)
            repeat(2) {
                pointer(PointerEventType.Press, true)
                pointer(PointerEventType.Release, false)
            }
            frames()
            test { key, command ->
                scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, isMetaPressed = command, nativeEvent = this))
                frames()
            }
        } finally {
            scene.close()
        }
    }
}
