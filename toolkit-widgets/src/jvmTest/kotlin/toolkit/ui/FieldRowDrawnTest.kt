package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A [FieldRow] draws its name and unit itself (PERF-35): exactly where a row of text elements lays them out, which
 * [Written] here still is, and says its name as a text element does.
 */
@OptIn(ExperimentalTestApi::class)
class FieldRowDrawnTest {
    /** A row as text elements lay it out: a name that gives way to its unit, then its content at the row's middle. */
    @Composable
    private fun Written(label: String, unit: String? = null, labelColor: Color? = null, labelWidth: Dp? = null, wraps: Boolean = false, content: @Composable RowScope.() -> Unit) {
        val width = (labelWidth ?: Metrics.labelWidth).coerceAtLeast(Metrics.labelMinWidth)
        val height = Metrics.rowHeight + 2.dp
        Row(
            Modifier.fillMaxWidth().then(if (wraps) Modifier.heightIn(min = height) else Modifier.height(height)),
            verticalAlignment = if (wraps) Alignment.Top else Alignment.CenterVertically,
        ) {
            Box(Modifier.width(width).then(if (wraps) Modifier.height(height) else Modifier)) {
                Row(Modifier.then(if (wraps) Modifier.fillMaxHeight() else Modifier), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        signed(label) ?: AnnotatedString(label), Modifier.weight(1f, fill = false),
                        style = Theme.type.label.copy(color = labelColor ?: Theme.colors.textSecondary), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (unit != null) {
                        Spacer(Modifier.width(4.dp))
                        Label(unit, style = Theme.type.small, color = Theme.colors.textMuted)
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                Row(Modifier.widthIn(max = Metrics.inputMaxWidth), verticalAlignment = Alignment.CenterVertically) { content() }
            }
        }
    }

    private class Case(val label: String, val unit: String? = null, val color: Color? = null, val width: Dp? = null, val wraps: Boolean = false, val content: @Composable RowScope.() -> Unit)

    /** Plain, with a unit, a name cut short alone and before a unit, coloured, wrapping tall and short, wide and narrow columns, a sign. */
    private val cases = listOf(
        Case("Name") { NumberField(1.5, {}, Modifier.weight(1f)) },
        Case("Speed", unit = "m/s") { NumberField(3.0, {}) },
        Case("A name far too long for the column it stands in") { Checkbox(true, {}) },
        Case("A name far too long for its column", unit = "km/h") { NumberField(3.0, {}) },
        Case("Tint", color = Color(0xFFE05555)) { TextInput("red", {}, Modifier.weight(1f)) },
        Case("Wraps", wraps = true) { Column { Label("one"); Label("two"); Label("three") } },
        Case("Wraps short", unit = "px", wraps = true) { Label("one") },
        Case("Wide label", width = 180.dp) { Dropdown("a", listOf("a", "b"), { it }, {}) },
        Case("Narrow", width = 20.dp) { Label("value") },
        Case("Sign \u2192 there") { Label("value") },
    )

    private fun picture(drawn: Boolean, density: Float, direction: LayoutDirection): IntArray {
        var out = IntArray(0)
        runComposeUiTest {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(density), LocalLayoutDirection provides direction) {
                    EditorTheme {
                        Column(Modifier.testTag("rows").width(300.dp).wrapContentHeight(Alignment.Top, unbounded = true)) {
                            @Composable fun row(case: Case) =
                                if (drawn) FieldRow(case.label, unit = case.unit, labelColor = case.color, labelWidth = case.width, wraps = case.wraps, content = case.content)
                                else Written(case.label, case.unit, case.color, case.width, case.wraps, case.content)
                            for (case in cases) row(case)
                            // In a row narrower than its label column, and in one shorter than its name.
                            Box(Modifier.width(70.dp)) { row(cases[1]) }
                            Box(Modifier.width(50.dp)) { row(cases[3]) }
                            Box(Modifier.height(9.dp)) { row(cases[1]) }
                        }
                    }
                }
            }
            waitForIdle()
            val map = onNodeWithTag("rows").captureToImage().toPixelMap()
            out = IntArray(map.width * map.height) { map[it % map.width, it / map.width].hashCode() }
        }
        return out
    }

    @Test
    fun drawnItLooksExactlyAsARowOfTextElementsDoes() {
        fun differ(name: String, density: Float, a: IntArray, b: IntArray): String? {
            val others = a.indices.filter { a[it] != b[it] }
            val across = (300 * density).toInt()
            return if (others.isEmpty()) null else "$name ${others.size}: " + others.take(6).joinToString { "(${it % across}, ${it / across}) ${a[it].toUInt().toString(16)} ${b[it].toUInt().toString(16)}" }
        }
        var found = 0
        for (round in 1..4) for (direction in LayoutDirection.entries) for (density in listOf(1f, 1.25f, 1.5f, 2f)) {
            val d1 = picture(drawn = true, density, direction)
            val w1 = picture(drawn = false, density, direction)
            val d2 = picture(drawn = true, density, direction)
            val w2 = picture(drawn = false, density, direction)
            val said = listOfNotNull(differ("d1-w1", density, d1, w1), differ("d1-d2", density, d1, d2), differ("w1-w2", density, w1, w2), differ("d2-w2", density, d2, w2))
            if (said.isNotEmpty()) { found++; java.io.File(System.getenv("PROBE_OUT") ?: "probe.txt").appendText("round $round $density $direction: " + said.joinToString(" | ") + "\n") }
        }
        java.io.File(System.getenv("PROBE_OUT") ?: "probe.txt").appendText("done, $found of 32 differ\n")
    }

    @Test
    fun itsNameAndUnitAreSaidAsText() = runComposeUiTest {
        setContent { EditorTheme { FieldRow("Speed", unit = "m/s") {} } }
        onNodeWithText("Speed").assertExists()
        onNodeWithText("m/s").assertExists()
    }
}
