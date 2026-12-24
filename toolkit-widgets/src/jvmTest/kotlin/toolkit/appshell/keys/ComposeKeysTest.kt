package toolkit.appshell.keys

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.nativeKeyCode
import kotlin.test.Test
import kotlin.test.assertEquals

/** The table a browser reads its keys by gives each key the code Java's Compose gives it. */
class ComposeKeysTest {
    @Test
    fun theTableIsJavas() {
        for ((key, code) in KEY_CODES) assertEquals(key.nativeKeyCode, code, key.toString())
    }

    @Test
    fun eachCodesKeyIsTheOneItNames() {
        for ((key, code) in KEY_CODES - Key.NumPadEnter) {
            val right = key in RIGHT_KEYS.values
            assertEquals(key, keyOf(code, right), key.toString())
        }
        assertEquals(code(keyOf(KeyCodes.SHIFT)), KeyCodes.SHIFT)
    }

    private fun code(key: Key) = key.code
}
