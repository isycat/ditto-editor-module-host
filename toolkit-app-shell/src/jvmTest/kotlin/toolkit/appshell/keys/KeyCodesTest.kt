package toolkit.appshell.keys

import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals

/** The toolkit's key codes are Java's, so keymap files and JVM programs read the same keys on every platform. */
class KeyCodesTest {
    @Test
    fun everyCodeIsJavasOwn() {
        val codes = KeyCodes::class.java.declaredFields.filter { it.type == Int::class.javaPrimitiveType && "$" !in it.name }
        assert(codes.size > 80) { "the codes are read" }
        for (field in codes) {
            val java = "VK_" + field.name.replace("DIGIT_", "").replace("NUMPAD_", "NUMPAD")
            assertEquals(KeyEvent::class.java.getField(java).getInt(null), field.getInt(null), field.name)
        }
    }

    @Test
    fun chordsReadAsBefore() {
        assertEquals("Ctrl+Shift+S", KeyChord(KeyEvent.VK_S, control = true, shift = true).toString())
        assertEquals(KeyChord(KeyEvent.VK_F4, alt = true), KeyChord.parse("Alt+F4"))
    }
}
