package com.isycat.editormodule.frame

import com.isycat.editormodule.host.EditorProgram
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A tab pulled off the bar goes to a window of its own where the platform opens windows and the program's documents can
 * each be drawn in one; a program whose documents share what one window draws ([EditorProgram.tearsOff] false) keeps
 * them in its window.
 */
class TearsOffTest {
    private val windows = object : FrameWindows by LayerWindows {
        override val tearsOff: Boolean get() = true
    }

    @Test
    fun aProgramWhoseDocumentsShareOneWindowsDrawingKeepsItsTabs() {
        assertTrue(tearsOffIn(windows, EditorProgram("notes", "Notes") {}))
        assertFalse(tearsOffIn(windows, EditorProgram("cad", "CAD", tearsOff = false) {}))
        assertFalse(tearsOffIn(LayerWindows, EditorProgram("notes", "Notes") {}), "a layer has no windows to tear off to")
    }
}
