package toolkit.appshell.keys

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A modifier key bound alone: its press, and the one way it ends. */
class ModifierHoldsTest {
    private val alt = KeyCodes.ALT
    private val shift = KeyCodes.SHIFT
    private val said = ArrayList<String>()
    private val holds = ModifierHolds()
    private var bound = setOf(KeyChord.alone(alt))

    private fun key(key: Int, down: Boolean, vararg held: Int, altGraph: Boolean = false) = holds.key(key, down, held.toSet(), altGraph) { chord ->
        KeyHold({ said += "$chord pressed" }, { said += "$chord cancelled" }) { said += "$chord released" }.takeIf { chord in bound }
    }

    private fun said(): List<String> = said.toList().also { said.clear() }

    @Test
    fun itIsPressedOnceHoweverOftenItRepeatsAndReleased() {
        assertTrue(key(alt, true, alt))
        assertTrue(key(alt, true, alt))
        assertEquals(listOf("Alt pressed"), said())
        assertTrue(key(alt, false))
        assertEquals(listOf("Alt released"), said())
    }

    @Test
    fun anotherKeyCancelsItOnceAndStaysThatKeys() {
        key(alt, true, alt)
        assertFalse(key(KeyCodes.ENTER, true, alt), "Enter is not taken")
        assertFalse(key(KeyCodes.ENTER, false, alt))
        assertFalse(key(KeyCodes.ENTER, true, alt))
        assertTrue(key(alt, false), "its letting go is still taken, as its press was")
        assertEquals(listOf("Alt pressed", "Alt cancelled"), said())
        assertTrue(key(alt, true, alt), "and the next press is a new one")
        assertEquals(listOf("Alt pressed"), said())
    }

    @Test
    fun aSecondModifierCancelsItWhicheverComesFirst() {
        bound = setOf(KeyChord.alone(alt), KeyChord.alone(shift))
        key(alt, true, alt)
        assertFalse(key(shift, true, alt, shift))
        key(shift, false, alt)
        key(alt, false)
        assertEquals(listOf("Alt pressed", "Alt cancelled"), said())
        key(shift, true, shift)
        assertFalse(key(alt, true, alt, shift))
        key(alt, false, shift)
        key(shift, false)
        assertEquals(listOf("Shift pressed", "Shift cancelled"), said())
    }

    @Test
    fun altGraphIsNeverAlt() {
        // X11 and a browser name AltGr's own press as Alt's; Windows sends Ctrl before it.
        assertFalse(key(alt, true, altGraph = true))
        assertFalse(key(KeyCodes.Q, true, altGraph = true))
        assertFalse(key(alt, false, altGraph = true))
        assertFalse(key(KeyCodes.CONTROL, true, KeyCodes.CONTROL))
        assertFalse(key(alt, true, KeyCodes.CONTROL, alt))
        assertEquals(emptyList(), said())
    }

    @Test
    fun aPressOfTheMouseCancelsItAndTheKeyboardsLeavingEndsIt() {
        key(alt, true, alt)
        holds.interrupted()
        holds.interrupted()
        assertTrue(key(alt, false))
        assertEquals(listOf("Alt pressed", "Alt cancelled"), said())
        key(alt, true, alt)
        holds.left()
        holds.left()
        assertEquals(listOf("Alt pressed", "Alt cancelled"), said())
        // Alt+Tab: its letting go went to another window.
        assertTrue(key(alt, true, alt))
        key(alt, false)
        assertEquals(listOf("Alt pressed", "Alt released"), said())
    }

    @Test
    fun unboundItIsLeftToTheSystem() {
        assertFalse(key(shift, true, shift))
        assertFalse(key(shift, false))
    }

    @Test
    fun aKeyWithNoNameAsAnInputMethodTypesIsNotTaken() {
        assertFalse(key(KeyCodes.UNDEFINED, true))
        assertFalse(key(KeyCodes.UNDEFINED, false))
        key(alt, true, alt)
        assertFalse(key(KeyCodes.UNDEFINED, true, alt))
        assertEquals(listOf("Alt pressed", "Alt cancelled"), said())
    }

    @Test
    fun aWatchLastsAsLongAsTheHoldAndEndsOnlyItsOwn() {
        val ends = ArrayList<Pair<() -> Unit, () -> Unit>>()
        var open = 0
        holds.watch = HoldWatch { mouse, keyboard ->
            ends += mouse to keyboard
            open++
            AutoCloseable { open-- }
        }
        key(alt, true, alt)
        assertEquals(1, open)
        ends[0].first()
        assertEquals(0, open)
        assertTrue(key(alt, false), "after a click the key's letting go still comes, and is taken")
        key(alt, true, alt)
        ends[0].second()
        assertEquals(listOf("Alt pressed", "Alt cancelled", "Alt pressed"), said(), "the first watch is over")
        ends[1].second()
        assertEquals(listOf("Alt cancelled"), said())
        // Its letting go went elsewhere.
        key(alt, true, alt)
        key(alt, false)
        assertEquals(listOf("Alt pressed", "Alt released"), said())
        assertEquals(0, open)
    }
}
