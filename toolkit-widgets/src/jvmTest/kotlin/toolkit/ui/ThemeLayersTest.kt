package toolkit.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The theme is a base that a program's look goes on top of: the colours a program provides around it hold inside it,
 * and inside every popup and theme within it, never replaced by the standard ones; with none provided, the standard.
 */
@OptIn(ExperimentalTestApi::class)
class ThemeLayersTest {
    private val own = EditorColors(accent = Color(0xFFBCB1F1), selection = Color(0xFF322E63), focus = Color(0xFFBCB1F1))

    @Test
    fun aProgramsColoursHoldInsideTheThemeAndItsPopups() = runComposeUiTest {
        var inWindow: EditorColors? = null
        var inPopup: EditorColors? = null
        var inInner: EditorColors? = null
        setContent {
            CompositionLocalProvider(LocalColors provides own) {
                EditorTheme {
                    inWindow = Theme.colors
                    EditorPopup {
                        inPopup = Theme.colors
                        EditorTheme { inInner = Theme.colors }
                    }
                }
            }
        }
        waitForIdle()
        assertEquals(own.accent, inWindow?.accent, "the window's accent is the program's")
        assertEquals(own.accent, inPopup?.accent, "a popup's accent is the program's")
        assertEquals(own.selection, inInner?.selection, "a theme within a popup keeps the program's selection")
    }

    @Test
    fun withNoneProvidedTheStandardColoursHold() = runComposeUiTest {
        var inWindow: EditorColors? = null
        setContent { EditorTheme { inWindow = Theme.colors } }
        waitForIdle()
        assertEquals(EditorColors().accent, inWindow?.accent)
    }
}
