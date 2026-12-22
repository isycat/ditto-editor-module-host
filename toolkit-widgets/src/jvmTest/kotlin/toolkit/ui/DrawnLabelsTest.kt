@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package toolkit.ui

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/** Words a list draws at every opening: laid out once and handed back as they were, not copied, until crowded out. */
class DrawnLabelsTest {
    // Laying out text needs Compose's Skia text, which a scene registers as it is made: this test makes none.
    private fun labels(kept: Int): DrawnLabels {
        androidx.compose.ui.platform.registerSkikoComposeImplementation()
        return DrawnLabels(TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr, 0), kept)
    }

    @Test
    fun wordsAskedForAgainAreTheLayoutMadeBefore() {
        val labels = labels(kept = 4)
        val style = TextStyle(fontSize = 12.sp)
        val made = labels.layout("Echo", style, 200)
        assertSame(made, labels.layout("Echo", style.copy(), 200))
        assertNotSame(made, labels.layout("Echo", style, 120))
        assertNotSame(made, labels.layout("Echo", style.copy(fontSize = 14.sp), 200))
    }

    @Test
    fun theLeastLatelyUsedAreLetGo() {
        val labels = labels(kept = 2)
        val style = TextStyle(fontSize = 12.sp)
        val first = labels.layout("Echo", style, 200)
        labels.layout("Delay", style, 200)
        labels.layout("Filter", style, 200)
        assertNotSame(first, labels.layout("Echo", style, 200))
    }
}
