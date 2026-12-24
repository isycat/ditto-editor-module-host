package toolkit.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/** An icon is made ready and drawn once for its theme (PERF-35), exactly as one with a painter of its own, which [Written] here still is. */
@OptIn(ExperimentalTestApi::class)
class IconsDrawnTest {
    private object Written {
        /** An icon with a painter of its own. */
        @Composable
        fun Icon(icon: ImageVector, tint: Color = Theme.colors.textSecondary, size: Dp = Metrics.iconSize) {
            Image(rememberVectorPainter(icon), contentDescription = null, modifier = Modifier.size(size), colorFilter = ColorFilter.tint(tint))
        }
    }

    @Composable
    private fun Shown(drawn: Boolean) {
        @Composable fun icon(icon: ImageVector, tint: Color = Theme.colors.textSecondary, size: Dp = Metrics.iconSize) = if (drawn) Icon(icon, tint, size) else Written.Icon(icon, tint, size)
        Column(Modifier.testTag("shown").width(300.dp)) {
            // One icon at several sizes and tints, and again: one painter serves each size, whatever the tint.
            Row { icon(Icons.Undo); icon(Icons.Undo, size = 13.dp); icon(Icons.Undo, Theme.colors.accent, 14.dp); icon(Icons.Warning, size = 21.dp); icon(Icons.Undo); icon(Icons.Undo, Color(0xFFE05555)) }
        }
    }

    private fun picture(drawn: Boolean, density: Float, direction: LayoutDirection): IntArray {
        var out = IntArray(0)
        runComposeUiTest {
            setContent { CompositionLocalProvider(LocalDensity provides Density(density), LocalLayoutDirection provides direction) { EditorTheme { Shown(drawn) } } }
            waitForIdle()
            val map = onNodeWithTag("shown").captureToImage().toPixelMap()
            out = IntArray(map.width * map.height) { map[it % map.width, it / map.width].hashCode() }
        }
        return out
    }

    @Test
    fun drawnTheyLookExactlyAsElementsOfTheirOwnDo() = assertDrawnAsWritten(width = 300, ::picture)

    @Test
    fun anIconButtonIsPressedByWhatItDoesAndADropdownByItsChoice() = runComposeUiTest {
        var pressed by mutableIntStateOf(0)
        var chosen = ""
        setContent {
            EditorTheme {
                Column {
                    IconButton(Icons.Undo, "Undo") { pressed++ }
                    Dropdown("First", listOf("First", "Second"), { it }, { chosen = it }, Modifier.width(120.dp))
                }
            }
        }
        onNodeWithContentDescription("Undo").performClick()
        waitForIdle()
        assertEquals(1, pressed)
        onNodeWithText("First").performClick()
        waitForIdle()
        onNodeWithText("Second").performClick()
        waitForIdle()
        assertEquals("Second", chosen)
    }
}
