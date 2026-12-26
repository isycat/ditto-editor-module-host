package toolkit.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue

/** A number's own word inside its field, and a section's icon before its title. */
@OptIn(ExperimentalTestApi::class)
class WordsAndIconsInRowsTest {
    @Test
    fun aNumberSaysItsWordAndIsCalledByItWithoutALabel() = runComposeUiTest {
        setContent { EditorTheme { Column(Modifier.width(300.dp)) { NumberField(0.1, {}, unit = "m", word = "Wall") } } }
        onNodeWithText("Wall", useUnmergedTree = true).assertExists()
        onNodeWithContentDescription("Wall").assertExists()
    }

    @Test
    fun aSectionsIconPushesItsTitleAside() = runComposeUiTest {
        setContent {
            EditorTheme {
                Column(Modifier.width(300.dp)) {
                    Section("Plain", collapsed = false, onToggle = {}) {}
                    Section("Marked", collapsed = false, onToggle = {}, icon = Icons.Grid) {}
                }
            }
        }
        val plain = onNodeWithText("Plain", useUnmergedTree = true).getBoundsInRoot().left
        assertTrue(onNodeWithText("Marked", useUnmergedTree = true).getBoundsInRoot().left >= plain + 16.dp)
    }
}
