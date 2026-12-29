package toolkit.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test

/** A menu opened by the pointer and left gives the keyboard back to the view, not to its button, which Enter would press again. */
@OptIn(ExperimentalTestApi::class)
class MenuButtonKeysTest {
    @Test
    fun itsMenuLeavesTheKeyboardToTheView() = runComposeUiTest {
        setContent {
            EditorTheme {
                Column {
                    Box(Modifier.size(200.dp).testTag("view").focusable())
                    MenuButton(Icons.Search, "Check", null) { listOf(MenuItem("Row") {}) }
                }
            }
        }
        onNodeWithTag("view").performSemanticsAction(SemanticsActions.RequestFocus)
        onNodeWithText("Check").performClick()
        onNodeWithText("Row").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithText("Row").assertDoesNotExist()
        onNodeWithTag("view").assertIsFocused()
    }
}
