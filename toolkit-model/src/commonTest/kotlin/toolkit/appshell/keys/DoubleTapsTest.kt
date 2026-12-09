package toolkit.appshell.keys

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A modifier key tapped twice, as IntelliJ's Double Shift: its timings, and what is not a double tap. */
class DoubleTapsTest {
    private val shift = KeyCodes.SHIFT

    private fun DoubleTaps.taps(vararg steps: Pair<Boolean, Long>, key: Int = shift): List<KeyChord?> = steps.map { (down, at) -> key(key, down, if (down) setOf(key) else emptySet(), at) }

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
        taps.key(KeyCodes.A, true, emptySet(), 0)
        assertNull(taps.taps(true to 50, false to 100, true to 200, false to 250).last())
    }

    @Test
    fun anotherKeyBetweenTheTapsOrAModifierHeldEndsIt() {
        val taps = DoubleTaps()
        taps.taps(true to 0, false to 80)
        taps.key(KeyCodes.A, true, emptySet(), 120)
        assertNull(taps.taps(true to 200, false to 280).last())
        val held = DoubleTaps()
        assertNull(listOf(true to 0L, false to 80L, true to 200L, false to 280L).map { (down, at) -> held.key(shift, down, setOf(shift, KeyCodes.CONTROL), at) }.last())
    }

    @Test
    fun aKeyHeldUntilItRepeatsIsNoTap() {
        assertNull(DoubleTaps().taps(true to 0, true to 530, true to 560, false to 600, true to 700, false to 750).last())
    }

    @Test
    fun tappedTwiceAndHeldEachKeyPressedIsTheTapAndThatKey() {
        val taps = DoubleTaps()
        val ctrl = KeyCodes.CONTROL
        assertEquals(listOf(null, null, null), listOf(true to 0L, false to 80L, true to 200L).map { (down, at) -> taps.key(ctrl, down, if (down) setOf(ctrl) else emptySet(), at) })
        val above = KeyChord.doubleTap(ctrl, KeyCodes.UP)
        assertEquals(above, taps.key(KeyCodes.UP, true, setOf(ctrl), 400))
        assertNull(taps.key(KeyCodes.UP, false, setOf(ctrl), 450))
        assertEquals(above, taps.key(KeyCodes.UP, true, setOf(ctrl), 900), "again while held, as long as held")
        assertNull(taps.key(ctrl, false, emptySet(), 1000), "letting go ends it, no double tap")
        assertEquals("Double Ctrl+Up", above.toString())
        assertEquals("Double Option+Up", KeyChord.doubleTap(KeyCodes.ALT, KeyCodes.UP).text(mac = true))
        assertEquals(above, KeyChord.parse("Double Ctrl+Up"))
    }
}
