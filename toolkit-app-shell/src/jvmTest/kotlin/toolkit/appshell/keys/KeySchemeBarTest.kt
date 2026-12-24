package toolkit.appshell.keys

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import toolkit.ui.EditorTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The first start's question which keys the person wants: asked where the program ships presets, once. */
@OptIn(ExperimentalTestApi::class)
class KeySchemeBarTest {
    private val comment = ProgramCommand("comment", "Comment", "", "Edit", listOf(KeyChord(KeyCodes.SLASH, control = true)))
    private val vsCode = KeyPreset("VS Code", mapOf("comment" to listOf(KeyChord(KeyCodes.K, control = true).copy(then = KeyChord(KeyCodes.C, control = true)))))

    @Test
    fun aPresetPickedOnTheFirstStartBindsTheKeysAndIsNotAskedAgain() = runComposeUiTest {
        var file: String? = null
        val keymap = Keymap(listOf(comment), { file }, { file = it }, mac = false, presets = listOf(vsCode))
        assertTrue(keymap.asking)
        setContent { EditorTheme { KeySchemeBar(keymap, "dittoCODE") } }
        onNodeWithTag("key scheme question").assertExists()
        onNodeWithText("VS Code").performClick()
        waitForIdle()
        onNodeWithTag("key scheme question").assertDoesNotExist()
        assertEquals("VS Code", keymap.scheme)
        assertEquals("Ctrl+K Ctrl+C", keymap.label(comment))
        assertFalse(Keymap(listOf(comment), { file }, mac = false, presets = listOf(vsCode)).asking)
    }

    @Test
    fun noPresetsNoQuestion() {
        assertFalse(Keymap(listOf(comment), { null }, mac = false).asking)
    }
}
