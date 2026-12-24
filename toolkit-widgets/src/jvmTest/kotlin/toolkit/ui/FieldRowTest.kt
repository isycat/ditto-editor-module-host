package toolkit.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test

/** A row says its name and what its values are measured in. */
@OptIn(ExperimentalTestApi::class)
class FieldRowTest {
    @Test
    fun itsNameAndUnitAreSaidAsText() = runComposeUiTest {
        setContent { EditorTheme { FieldRow("Speed", unit = "m/s") {} } }
        onNodeWithText("Speed").assertExists()
        onNodeWithText("m/s").assertExists()
    }
}
