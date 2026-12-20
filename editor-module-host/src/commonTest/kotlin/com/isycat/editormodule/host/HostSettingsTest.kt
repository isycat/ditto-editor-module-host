package com.isycat.editormodule.host

import com.isycat.editormodule.Command
import toolkit.appshell.keys.KeyScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** A program's settings with no store keep the defaults, and its keymap binds the commands it was given. */
class HostSettingsTest {
    @Test
    fun withNoStoreTheDefaultsHoldAndTheKeymapIsTheProgramsCommands() {
        val settings = HostSettings(null, Command.STANDARD, listOf(KeyScope.EVERYWHERE))
        assertEquals(1.0, settings.interfaceSize)
        settings.stepInterfaceSize(1)
        kotlin.test.assertTrue(settings.interfaceSize > 1.0)
        kotlin.test.assertTrue(settings.keepUnsavedWork)
        settings.keepUnsavedWork = false
        kotlin.test.assertFalse(settings.keepUnsavedWork)
        kotlin.test.assertFalse(settings.interfaceSettings.keepUnsavedWork)
        assertSame(Command.UNDO, settings.keymap.commands.first { it == Command.UNDO })
        assertSame(settings.keymap, settings.keymap)
    }
}
