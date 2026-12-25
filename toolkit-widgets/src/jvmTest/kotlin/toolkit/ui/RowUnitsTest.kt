package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/** The fields of rows with a unit after them end in one line, whatever each unit's width. */
@OptIn(ExperimentalTestApi::class)
class RowUnitsTest {
    @Test
    fun fieldsEndInOneLineBeforeTheirUnits() = runComposeUiTest {
        val units = listOf("m", "°", "×")
        setContent {
            EditorTheme {
                Column(Modifier.width(320.dp)) {
                    for (unit in units) FieldRow("Position", unit = unit) { Box(Modifier.weight(1f).fillMaxWidth().height(20.dp).testTag(unit)) }
                }
            }
        }
        assertEquals(1, units.map { onNodeWithTag(it).getUnclippedBoundsInRoot().right }.distinct().size)
    }
}
