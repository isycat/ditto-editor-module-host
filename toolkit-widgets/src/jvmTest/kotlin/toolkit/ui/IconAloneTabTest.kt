package toolkit.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A tab that shows its icon and no title: as narrow as the start tab, still named to a screen reader and in its tip. */
@OptIn(ExperimentalTestApi::class)
class IconAloneTabTest {
    private var pressed = 0
    private var dirty by mutableStateOf(false)

    @Composable
    private fun Tabs() = EditorTheme {
        Row {
            StartTabFace(StartTab("Start", shown = false) {})
            WindowTab("Game", Icons.Game, selected = true, tip = null, dirty = dirty, modifier = Modifier.testTag("alone"), iconAlone = true) { pressed++ }
            WindowTab("Level", Icons.File, selected = false, tip = null, onClose = {}, modifier = Modifier.testTag("closes"), iconAlone = true) {}
            WindowTab("Notes", Icons.File, selected = false, tip = null, onClose = {}, modifier = Modifier.testTag("titled")) {}
        }
    }

    @Test
    fun itsTitleIsSaidAndNotDrawn() = runComposeUiTest {
        setContent { Tabs() }
        onNodeWithText("Game").assertDoesNotExist()
        onNodeWithText("Level").assertDoesNotExist()
        onNodeWithText("Notes").assertExists()
        onNodeWithTag("alone").assertWidthIsEqualTo(38.dp)
        onNodeWithContentDescription("Game").performMouseInput { click() }
        assertEquals(1, pressed)
        // One that closes keeps the room of its cross.
        val closes = onNodeWithTag("closes").getUnclippedBoundsInRoot().width
        assertTrue(closes > 38.dp && closes < onNodeWithTag("titled").getUnclippedBoundsInRoot().width, "$closes")
        dirty = true
        waitForIdle()
        onNodeWithTag("alone").assertWidthIsEqualTo(38.dp)
    }

    @Test
    fun itsTipNamesIt() {
        assertEquals("Game", titledTip("Game", null))
        assertEquals("assets/Game.scene", titledTip("Game", "assets/Game.scene"))
        assertEquals("Game\nCtrl+1", titledTip("Game", "Ctrl+1"))
    }
}
