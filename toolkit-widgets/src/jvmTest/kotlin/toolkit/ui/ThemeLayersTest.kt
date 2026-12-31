package toolkit.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import com.isycat.compose.ditto.DarkColors
import com.isycat.compose.ditto.DittoColors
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

    @Test
    fun aProgramThatNamesTheDesignsOwnColoursLooksAsOneThatNamesNone() {
        assertEquals(drawn(DarkColors), drawn(EditorColors(accentStrong = Color.Red).inDitto()))
    }

    @Test
    fun aProgramChangesTheColoursItNamesAndNoOther() {
        val panel = Color(0xFF203040)
        val changed = drawn(EditorColors(panel = panel).inDitto()).filter { it !in drawn(DarkColors) }
        assertEquals(
            drawn(DarkColors.copy(surfaceLow = panel, glass = panel.copy(alpha = DarkColors.glass.alpha), dialog = panel.copy(alpha = DarkColors.dialog.alpha)))
                .filter { it !in drawn(DarkColors) },
            changed,
        )
        val titleBar = EditorColors(header = panel).inDitto()
        assertEquals(DarkColors.glass, titleBar.glass, "a title bar's colour is no panel's")
        assertEquals(panel, titleBar.surfaceContainer)
    }

    /** What the design's parts stand on and are written in, by name. */
    private fun drawn(colors: DittoColors) = with(colors) {
        listOf(
            "primary" to primary, "primaryContainer" to primaryContainer, "onPrimaryContainer" to onPrimaryContainer,
            "secondaryContainer" to secondaryContainer, "onSecondaryContainer" to onSecondaryContainer, "accentText" to accentText, "lineTool" to lineTool,
            "surface" to surface, "surfaceLow" to surfaceLow, "surfaceContainer" to surfaceContainer, "surfaceLowest" to surfaceLowest,
            "surfaceHigh" to surfaceHigh, "surfaceHighest" to surfaceHighest, "glass" to glass, "dialog" to dialog, "card" to card,
            "onSurface" to onSurface, "onSurfaceVariant" to onSurfaceVariant, "outline" to outline, "outlineVariant" to outlineVariant, "line" to line,
            "axisX" to axisX, "axisY" to axisY, "axisZ" to axisZ, "warning" to warning, "error" to error, "success" to success, "scrim" to scrim,
        )
    }
}
