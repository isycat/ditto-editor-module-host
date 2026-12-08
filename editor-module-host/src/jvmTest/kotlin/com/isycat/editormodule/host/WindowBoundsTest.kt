package com.isycat.editormodule.host

import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The editor's window opens where it was left, unless that is nowhere on the screens there are now. */
class WindowBoundsTest {
    private val left = Rectangle(0, 0, 2560, 1440)
    private val right = Rectangle(2560, 0, 1920, 1080)

    @Test
    fun boundsKeepAsTheyWereWritten() {
        val bounds = WindowBounds(maximized = true, x = 2700, y = 60, width = 1400, height = 900)
        assertEquals(bounds, WindowBounds.read(bounds.write()))
        assertEquals("floating -30 12 1600 960", WindowBounds(false, -30, 12, 1600, 960).write())
        for (unreadable in listOf(null, "", "maximized 1 2 3", "sideways 0 0 1600 960", "floating 0 0 wide 960", "floating 0 0 200 100")) {
            assertNull(WindowBounds.read(unreadable), "“$unreadable” is no window")
        }
    }

    @Test
    fun aWindowLeftOnAScreenThatIsGoneComesBackCentredOnTheMainOne() {
        val onTheRight = WindowBounds(false, 2700, 60, 1400, 900)
        assertEquals(onTheRight, onTheRight.onScreen(listOf(left, right)), "a window on a screen stays where it was")
        val gone = onTheRight.onScreen(listOf(left))
        assertEquals(WindowBounds(false, 580, 270, 1400, 900), gone)
        assertEquals(WindowBounds(true, 0, 0, 2560, 1440), WindowBounds(true, 2600, 0, 3000, 2000).onScreen(listOf(left)), "made to fit")
        val barelyShowing = WindowBounds(false, 2500, 100, 1200, 800)
        assertEquals(680, barelyShowing.onScreen(listOf(left)).x, "a title bar too little of which shows cannot be grabbed")
    }
}
