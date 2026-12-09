package toolkit.appshell.keys

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A modifier key tapped twice, as IntelliJ's Double Shift: its timings, and what is not a double tap. */
class DoubleTapsTest {
    private val shift = KeyCodes.SHIFT

    private fun DoubleTaps.taps(vararg steps: Pair<Boolean, Long>, key: Int = shift): List<KeyChord?> = steps.map { (down, at) -> key(key, down, false, at) }

    @Test
    fun twoTapsEndOnTheSecondRelease() {
        val chords = DoubleTaps().taps(true to 0, false to 80, true to 200, false to 280)
        assertEquals(listOf(null, null, null, KeyChord.doubleTap(shift)), chords)
        assertEquals("Double Shift", KeyChord.doubleTap(shift).toString())
        assertEquals("Double Option", KeyChord.doubleTap(KeyCodes.ALT).text(mac = true))
        assertEquals(KeyChord.doubleTap(shift), KeyChord.parse("Double Shift"))
    }

    @Test
    fun aSlowStepIsNoDoubleTap() {
        assertNull(DoubleTaps().taps(true to 0, false to 80, true to 400, false to 450).last())
    }

    @Test
    fun aTapJustAfterAnotherKeyIsThatKeys() {
        val taps = DoubleTaps()
        taps.key(KeyCodes.A, true, false, 0)
        assertNull(taps.taps(true to 50, false to 100, true to 200, false to 250).last())
    }

    @Test
    fun anotherKeyBetweenTheTapsOrAModifierHeldEndsIt() {
        val taps = DoubleTaps()
        taps.taps(true to 0, false to 80)
        taps.key(KeyCodes.A, true, false, 120)
        assertNull(taps.taps(true to 200, false to 280).last())
        val held = DoubleTaps()
        assertNull(listOf(true to 0L, false to 80L, true to 200L, false to 280L).map { (down, at) -> held.key(shift, down, true, at) }.last())
    }

    @Test
    fun aKeyHeldUntilItRepeatsIsNoTap() {
        assertNull(DoubleTaps().taps(true to 0, true to 530, true to 560, false to 600, true to 700, false to 750).last())
    }
}
