package toolkit.ui

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

/** What [assertSamePictures] takes for a difference. */
class SamePicturesTest {
    private val row = IntArray(20) { it }

    @Test
    fun aPixelThatDiffersEachTimeFails() {
        val failure = assertFailsWith<AssertionError> { assertSamePictures("1.0, Ltr", 10) { drawn -> row.copyOf().also { if (drawn) it[13] = 99 } } }
        assertContains(failure.message!!, "1 pixels differ at 1.0, Ltr: (3, 1) d, drawn 63")
    }

    @Test
    fun aLetterWindowsDrawsOtherwiseTheFirstTimeAloneDoesNot() {
        var pictures = 0
        assertSamePictures("1.0, Ltr", 10) { row.copyOf().also { if (pictures++ == 0) it[13] = 99 } }
    }
}
