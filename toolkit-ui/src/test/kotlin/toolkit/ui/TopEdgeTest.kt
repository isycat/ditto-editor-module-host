package toolkit.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The title bar's top edge is the window's top resize border, its corners diagonal, and none when maximised. */
class TopEdgeTest {
    private val htTop = 12
    private val htTopLeft = 13
    private val htTopRight = 14

    private fun hit(x: Int, y: Int, maximised: Boolean = false) = CustomTitleBar.topEdge(x, y, 800, maximised, edge = 4, corner = 8)

    @Test
    fun alongTheTopItIsTheTopBorder() {
        assertEquals(htTop, hit(400, 0))
        assertEquals(htTop, hit(400, 3))
        assertEquals(htTop, hit(8, 0))
        assertEquals(htTop, hit(791, 0))
    }

    @Test
    fun itsEndsAreTheCorners() {
        assertEquals(htTopLeft, hit(0, 0))
        assertEquals(htTopLeft, hit(7, 2))
        assertEquals(htTopRight, hit(792, 0))
        assertEquals(htTopRight, hit(799, 3))
    }

    @Test
    fun belowItIsTheWindowsOwnContent() {
        assertNull(hit(400, 4))
        assertNull(hit(400, -1))
        assertNull(hit(0, 20))
    }

    @Test
    fun aMaximisedWindowHasNoTopEdge() {
        assertNull(hit(400, 0, maximised = true))
        assertNull(hit(0, 0, maximised = true))
    }
}
