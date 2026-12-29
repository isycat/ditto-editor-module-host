package toolkit.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Escape in a search box goes back one step for each press: the text first, then the box. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class SearchFieldEscapeTest {
    private var query by mutableStateOf("wood")
    private var focused = false
    private var time = 0L

    private fun ImageComposeScene.escape() {
        for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) sendKeyEvent(KeyEvent(Key.Escape, type))
        settle()
    }

    private fun ImageComposeScene.settle() = repeat(4) { render(time); time += 100_000_000 }

    private fun shown(onEscape: (() -> Unit)?) = ImageComposeScene(300, 100) {
        EditorTheme { SearchField(query, { query = it }, Modifier.onFocusChanged { focused = it.hasFocus }, onEscape = onEscape, autoFocus = true) }
    }.apply { settle() }

    @Test
    fun theSecondEscapeLeavesIt() {
        val scene = shown(null)
        scene.escape()
        assertEquals("" to true, query to focused)
        scene.escape()
        assertFalse(focused)
        scene.close()
    }

    @Test
    fun theSecondEscapeIsHandedOnWhereItIsAskedFor() {
        var heard = 0
        val scene = shown { heard++ }
        scene.escape()
        assertEquals(0, heard)
        scene.escape()
        assertEquals(1, heard)
        assertTrue(focused)
        scene.close()
    }
}
