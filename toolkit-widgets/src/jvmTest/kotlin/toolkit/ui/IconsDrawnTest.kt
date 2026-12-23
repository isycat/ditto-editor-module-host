package toolkit.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.RectangleShape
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
import kotlin.test.assertTrue

/**
 * An icon is made ready and drawn once for its theme, and an [IconButton] and a [Dropdown] draw theirs, and the
 * dropdown its choice, themselves (PERF-35): each exactly as elements of their own, which [Written] here still are,
 * drew them, pressed and found as before.
 */
@OptIn(ExperimentalTestApi::class)
class IconsDrawnTest {
    private object Written {
        /** An icon with a painter of its own. */
        @Composable
        fun Icon(icon: ImageVector, tint: Color = Theme.colors.textSecondary, size: Dp = Metrics.iconSize) {
            Image(rememberVectorPainter(icon), contentDescription = null, modifier = Modifier.size(size), colorFilter = ColorFilter.tint(tint))
        }

        /** A button as a box with its icon's element at its middle. */
        @Composable
        fun IconButton(icon: ImageVector, modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true, tint: Color? = null, size: Dp = 26.dp, iconSize: Dp = Metrics.iconSize) {
            val colors = Theme.colors
            Box(modifier) {
                Box(Modifier.size(size).clip(Shape).background(if (selected) colors.selection else Color.Transparent), contentAlignment = Alignment.Center) {
                    Icon(icon, tint = if (!enabled) colors.textDisabled else tint ?: if (selected) colors.accent else colors.textSecondary, size = iconSize)
                }
            }
        }

        /** A dropdown as a row of its icon, its choice and its arrow. */
        @Composable
        fun Dropdown(choice: String, modifier: Modifier = Modifier, leading: ImageVector? = null, muted: Boolean = false, outlined: Boolean = true, enabled: Boolean = true) {
            val colors = Theme.colors
            Box(modifier) {
                Row(
                    Modifier.fillMaxWidth().height(Metrics.fieldHeight).clip(if (outlined) Shape else RectangleShape).background(colors.field)
                        .then(if (outlined) Modifier.border(1.dp, colors.border, Shape) else Modifier).padding(start = 6.dp, end = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val text = if (!enabled) colors.textDisabled else if (muted) colors.textMuted else colors.text
                    if (leading != null) {
                        Icon(leading, size = 13.dp, tint = if (enabled && !muted) colors.textSecondary else text)
                        Spacer(Modifier.width(5.dp))
                    }
                    Label(choice, Modifier.weight(1f), color = text, maxLines = 1)
                    Icon(Icons.ChevronDown, size = 13.dp, tint = if (enabled) colors.textSecondary else colors.textDisabled)
                }
            }
        }
    }

    @Composable
    private fun Shown(drawn: Boolean) {
        @Composable fun button(icon: ImageVector, modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true, tint: Color? = null, size: Dp = 26.dp, iconSize: Dp = Metrics.iconSize) =
            if (drawn) IconButton(icon, null, modifier, selected, enabled, tint, size, iconSize) {} else Written.IconButton(icon, modifier, selected, enabled, tint, size, iconSize)
        @Composable fun dropdown(choice: String, modifier: Modifier = Modifier, leading: ImageVector? = null, muted: Boolean = false, outlined: Boolean = true, enabled: Boolean = true) =
            if (drawn) Dropdown(choice, listOf(choice), { it }, {}, modifier, leading, muted, outlined, enabled) else Written.Dropdown(choice, modifier, leading, muted, outlined, enabled)
        @Composable fun icon(icon: ImageVector, tint: Color = Theme.colors.textSecondary, size: Dp = Metrics.iconSize) = if (drawn) Icon(icon, tint, size) else Written.Icon(icon, tint, size)
        Column(Modifier.testTag("shown").width(300.dp)) {
            // One icon at several sizes and tints, and again: one painter serves each size, whatever the tint.
            Row { icon(Icons.Undo); icon(Icons.Undo, size = 13.dp); icon(Icons.Undo, Theme.colors.accent, 14.dp); icon(Icons.Warning, size = 21.dp); icon(Icons.Undo); icon(Icons.Undo, Color(0xFFE05555)) }
            Row {
                button(Icons.Undo); button(Icons.Reset, selected = true); button(Icons.Close, enabled = false); button(Icons.Refresh, tint = Color(0xFFE05555))
                button(Icons.Reset, size = 18.dp); button(Icons.Home, size = 32.dp, iconSize = 22.dp); button(Icons.Moon, Modifier.size(40.dp)); button(Icons.Game, size = 14.dp, iconSize = 20.dp)
            }
            dropdown("a")
            dropdown("Linear", Modifier.width(120.dp), leading = Icons.Scene)
            dropdown("A choice far too long for it", Modifier.width(90.dp), leading = Icons.Scene, muted = true)
            dropdown("A choice far too long for it", Modifier.width(70.dp))
            Row { dropdown("One", Modifier.width(80.dp), outlined = false); dropdown("Off", Modifier.width(80.dp), leading = Icons.Game, enabled = false) }
            dropdown("Sign \u2192 there", Modifier.width(150.dp), muted = true)
            // With room for less than it holds: each takes what those before it leave.
            Row { dropdown("x", Modifier.width(24.dp)); dropdown("x", Modifier.width(30.dp), leading = Icons.Scene); dropdown("x", Modifier.width(16.dp), leading = Icons.Scene); dropdown("x", Modifier.width(44.dp), leading = Icons.Scene) }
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
    fun drawnTheyLookExactlyAsElementsOfTheirOwnDo() {
        for (direction in LayoutDirection.entries) for (density in listOf(1f, 1.25f, 1.5f, 2f)) {
            val drawn = picture(drawn = true, density, direction)
            val written = picture(drawn = false, density, direction)
            assertEquals(written.size, drawn.size)
            assertTrue(drawn.toSet().size > 8, "a picture of them at $density, $direction")
            val others = written.indices.filter { written[it] != drawn[it] }
            val across = (300 * density).toInt()
            val first = others.take(8).joinToString { "(${it % across}, ${it / across}) ${written[it].toUInt().toString(16)}, drawn ${drawn[it].toUInt().toString(16)}" }
            assertEquals(0, others.size, "pixels that differ at $density, $direction: $first")
        }
    }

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
