package com.isycat.editormodule.frame

import java.awt.desktop.QuitResponse
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals

/** The system's quit asks the program's own, which asks about unsaved work, and never ends the program itself. */
class SystemQuitTest {
    @Test
    fun theSystemsQuitAsksTheProgramsAndGoesOnUntilItEnds() {
        val said = ArrayList<String>()
        val response = object : QuitResponse {
            override fun performQuit() { said += "ended" }
            override fun cancelQuit() { said += "goes on" }
        }
        SystemQuit.handler { said += "asked" }.handleQuitRequestWith(null, response)
        SwingUtilities.invokeAndWait {}
        assertEquals(listOf("goes on", "asked"), said)
    }
}
