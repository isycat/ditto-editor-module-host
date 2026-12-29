package toolkit.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the toolkit passes on to the design's fields: a reference's own way to go, and a wide range dragged by its step. */
@OptIn(ExperimentalTestApi::class)
class ReferenceRowTest {
    @Test
    fun itsOwnIconGoesToWhatItPointsAt() = runComposeUiTest {
        var went = 0
        setContent {
            EditorTheme {
                Column(Modifier.width(300.dp)) {
                    ReferenceRow(Icons.World, "Meadow", "None", false, false, { went++; Unit } to "Show in assets", null, {}, goIcon = Icons.Select, iconColor = Color.Green)
                }
            }
        }
        onNodeWithContentDescription("Show in assets").performClick()
        waitForIdle()
        assertEquals(1, went)
    }

    @Test
    fun aWideRangeIsDraggedByItsStep() = runComposeUiTest {
        var at = 50.0
        setContent { EditorTheme { Column(Modifier.width(300.dp)) { NumberField(50.0, { at = it }, step = 0.5, range = 0.0..100.0, fill = 0.5f, name = "Sink", stepped = true) } } }
        onNodeWithContentDescription("Sink").performMouseInput {
            moveTo(center)
            press()
            repeat(10) { moveBy(Offset(4f, 0f)) }
            release()
        }
        waitForIdle()
        assertTrue(at in 53.0..55.5, "ten steps of a half, not a slider's 13: $at")
    }

    @Test
    fun aLogarithmicRangeIsMultipliedByADrag() = runComposeUiTest {
        var at by mutableStateOf(1.0)
        setContent { EditorTheme { Column(Modifier.width(400.dp)) { NumberField(at, { at = it }, range = 0.01..100.0, name = "Rate", logarithmic = true) } } }
        val way = onNodeWithContentDescription("Rate").fetchSemanticsNode().size.width / 4f
        onNodeWithContentDescription("Rate").performMouseInput {
            moveTo(center)
            press()
            repeat(20) { moveBy(Offset(way / 20, 0f)) }
            release()
        }
        waitForIdle()
        assertTrue(at in 7.0..11.0, "a quarter of four tens is one: $at")
    }
}
