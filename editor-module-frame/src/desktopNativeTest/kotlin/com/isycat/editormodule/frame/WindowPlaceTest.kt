package com.isycat.editormodule.frame

import kotlin.test.Test
import kotlin.test.assertEquals

/** Where a window goes as it becomes another ([WindowChange.bounds]). */
class WindowPlaceTest {
    private val screen = Bounds(0, 40, 1920, 1040)
    private val second = Bounds(1920, 0, 1280, 1024)
    private val now = Bounds(600, 300, 700, 500)

    private fun change(width: Int = 1000, height: Int = 700, place: WindowPlace? = null, centred: Boolean = false) =
        WindowChange(width, height, place, ownCaption = false, centred = centred).bounds(listOf(screen, second), screen, now, 16, 39)

    @Test
    fun aRememberedPlaceIsTakenAsItWas() {
        assertEquals(Bounds(2000, 10, 800, 600), change(place = WindowPlace(2000, 10, 800, 600)))
        // Partly past an edge, as a person may leave one.
        assertEquals(Bounds(-300, 100, 800, 600), change(place = WindowPlace(-300, 100, 800, 600)))
    }

    @Test
    fun aPlaceOnNoScreenGoesToTheMiddleOfThisOne() {
        assertEquals(Bounds(560, 260, 800, 600), change(place = WindowPlace(5000, 100, 800, 600)))
        assertEquals(Bounds(560, 260, 800, 600), change(place = WindowPlace(100, -900, 800, 600)))
    }

    @Test
    fun withoutAPlaceItsMiddleStaysOrIsTheScreens() {
        assertEquals(Bounds(442, 181, 1016, 739), change())
        assertEquals(Bounds(452, 190, 1016, 739), change(centred = true))
    }

    @Test
    fun aDialogOpensInTheMiddleOfItsWindowWholeOnItsScreen() {
        assertEquals(Bounds(700, 400, 500, 300), now.dialog(500, 300, screen))
        // Over a smaller window, and at each edge.
        assertEquals(Bounds(550, 250, 800, 600), now.dialog(800, 600, screen))
        assertEquals(Bounds(0, 40, 500, 300), Bounds(-600, -100, 700, 300).dialog(500, 300, screen))
        assertEquals(Bounds(1420, 780, 500, 300), Bounds(1800, 1000, 700, 500).dialog(500, 300, screen))
        // On the second screen, whose left edge is this one's right.
        assertEquals(Bounds(1920, 100, 500, 300), Bounds(1700, 0, 700, 500).dialog(500, 300, second))
        // Larger than the screen, its title bar is on it.
        assertEquals(Bounds(0, 40, 3000, 2000), now.dialog(3000, 2000, screen))
    }

    @Test
    fun itNeverGoesPastTheScreen() {
        assertEquals(screen, change(width = 4000, height = 3000))
        assertEquals(Bounds(442, 40, 1016, 1039), change(height = 1000))
    }
}
