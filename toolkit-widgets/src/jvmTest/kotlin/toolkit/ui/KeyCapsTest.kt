package toolkit.ui

import kotlin.test.Test
import kotlin.test.assertEquals

/** A shortcut's keys each have a cap of their own, named or a Mac's signs ([keyCaps]). */
class KeyCapsTest {
    @Test
    fun eachKeyHasItsCap() {
        for ((label, caps) in listOf(
            null to emptyList(),
            "Ctrl+Shift+S" to listOf("Ctrl", "Shift", "S"),
            "Ctrl++" to listOf("Ctrl", "+"),
            "⇧⌘S" to listOf("⇧", "⌘", "S"),
            "⌘+" to listOf("⌘", "+"),
            "Ctrl+Num +" to listOf("Ctrl", "Num +"),
            "⌘Num +" to listOf("⌘", "Num +"),
            "⌃Space" to listOf("⌃", "Space"),
            "⌥" to listOf("⌥"),
        )) assertEquals(caps, keyCaps(label))
    }
}
