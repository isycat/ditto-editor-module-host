package toolkit.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import kotlin.test.Test
import kotlin.test.assertEquals

/** An [AddMenu]'s plus stands where an [IconButton]'s icon does: in a panel's heading in line with it, and small in a section's. */
@OptIn(ExperimentalTestApi::class)
class AddMenuPlaceTest {
    @Test
    fun standsInLineWithOtherButtons() = runComposeUiTest {
        setContent {
            EditorTheme {
                Column(Modifier.width(300.dp)) {
                    PanelHeader("Assets", null) { IconButton(Icons.Plus, "Button") {} }
                    PanelHeader("Entities", null) { AddMenu("Menu") { emptyList() } }
                    Section("Parts", collapsed = false, onToggle = {}, actions = { IconButton(Icons.Plus, "Small button", small = true) {} }) {}
                    Section("Tags", collapsed = false, onToggle = {}, actions = { AddMenu("Small menu") { emptyList() } }) {}
                }
            }
        }
        fun icon(name: String) = onNodeWithContentDescription(name, useUnmergedTree = true).getBoundsInRoot().let { it.left to it.width }
        assertEquals(icon("Button"), icon("Menu"))
        assertEquals(icon("Small button"), icon("Small menu"))
        assertEquals(18.dp, icon("Menu").second)
        assertEquals(14.dp, icon("Small menu").second)
    }
}
