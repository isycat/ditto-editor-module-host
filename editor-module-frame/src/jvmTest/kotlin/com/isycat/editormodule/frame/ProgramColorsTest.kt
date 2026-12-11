package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.Color
import com.isycat.editormodule.host.EditorProgram
import toolkit.ui.EditorColors
import toolkit.ui.LocalColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A program's own colours go over the host's base in its frame; a program with none keeps what is provided around it. */
class ProgramColorsTest {
    @Test
    fun aProgramsOwnColoursAreProvidedAndItsIconTakesTheirAccent() {
        val own = EditorColors(accent = Color(0xFF9085E9))
        val program = EditorProgram("notes", "Notes", colors = own) {}
        val provided = programColors(program).single()
        assertSame(LocalColors, provided.compositionLocal)
        assertSame(own, provided.value)
        assertEquals(own.accent, program.accent)
    }

    @Test
    fun aProgramWithNoColoursKeepsThoseAroundIt() {
        val program = EditorProgram("notes", "Notes") {}
        assertTrue(programColors(program).isEmpty())
        assertEquals(EditorColors().accent, program.accent)
    }
}
