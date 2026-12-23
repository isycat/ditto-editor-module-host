package toolkit.ui

import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Checks that [picture] is the same, pixel for pixel, of a thing drawn in one element (`drawn` true) and of the elements
 * it stands for (false), in both directions, at whole and part pixels to a dp. A picture is [width] dp wide.
 */
internal fun assertDrawnAsWritten(width: Int, picture: (drawn: Boolean, density: Float, direction: LayoutDirection) -> IntArray) {
    for (direction in LayoutDirection.entries) for (density in listOf(1f, 1.25f, 1.5f, 2f)) {
        assertSamePictures("$density, $direction", (width * density).toInt()) { drawn -> picture(drawn, density, direction) }
    }
}

/**
 * Checks that [picture], [across] pixels wide, gives the same pixels drawn and written; a difference counts where it is
 * there again as both are drawn again. The first time a machine draws a hinted letter, Windows (DirectWrite) may give an
 * edge pixel of it one step of antialiasing away from every later time: seen on fresh machines, the same thing drawn
 * twice by one program differing by 3 pixels, then never again. What is laid out or drawn wrongly differs every time.
 */
internal fun assertSamePictures(name: String, across: Int, picture: (drawn: Boolean) -> IntArray) {
    fun difference(): String? {
        val drawn = picture(true)
        val written = picture(false)
        assertEquals(written.size, drawn.size, "pixels in the pictures at $name")
        assertTrue(drawn.toSet().size > 8, "a picture of something at $name")
        val others = written.indices.filter { written[it] != drawn[it] }
        if (others.isEmpty()) return null
        return "${others.size} pixels differ at $name: " + others.take(8).joinToString {
            "(${it % across}, ${it / across}) ${written[it].toUInt().toString(16)}, drawn ${drawn[it].toUInt().toString(16)}"
        }
    }
    if (difference() != null) assertEquals(null, difference())
}
