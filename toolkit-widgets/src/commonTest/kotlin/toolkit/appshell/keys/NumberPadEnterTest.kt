package toolkit.appshell.keys

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals

/** Enter on the number pad is Enter on every platform. */
class NumberPadEnterTest {
    @Test
    fun itHasEntersCode() {
        assertEquals(KeyCodes.ENTER, Key.NumPadEnter.code)
    }

    @Test
    fun entersCodeStillNamesTheMainEnter() {
        assertEquals(Key.Enter, keyOf(KeyCodes.ENTER))
    }
}
