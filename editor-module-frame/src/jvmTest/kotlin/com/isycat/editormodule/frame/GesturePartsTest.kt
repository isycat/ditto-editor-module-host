package com.isycat.editormodule.frame

import kotlin.test.Test
import kotlin.test.assertEquals

/** A gesture's keys stand in caps in the shortcuts window, and its words as they are. Caps in brackets here. */
class GesturePartsTest {
    private fun read(gesture: String) = gestureParts(gesture).joinToString(" ") { if (it.key) "[${it.text}]" else it.text }

    @Test
    fun keysHaveCapsAndWordsDont() {
        assertEquals("[Ctrl] click, [Shift] click", read("Ctrl+click, Shift+click"))
        assertEquals("[Drag] from empty space", read("Drag from empty space"))
        assertEquals("[Q] [W] [E] [R]", read("Q W E R"))
        assertEquals("[Ctrl] [1] to [9]", read("Ctrl+1 to 9"))
        assertEquals("[Shift] , dragging the centre", read("Shift, dragging the centre"))
        assertEquals("Drop a file", read("Drop a file"))
    }

    @Test
    fun twoWordsAreOneKeyWhereTheyNameOne() {
        assertEquals("[Page Up] or [F2]", read("Page Up or F2"))
        assertEquals("[Right click]", read("Right click"))
        assertEquals("[Right drag] , [W] [A]", read("Right drag, W A"))
        assertEquals("[Right]", read("Right"))
    }
}
