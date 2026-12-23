package com.isycat.editormodule.frame

import java.awt.Desktop
import java.awt.desktop.QuitHandler
import javax.swing.SwingUtilities

/**
 * Quit as macOS asks it (Cmd+Q, the program's own menu and the Dock's, logging out), which AWT would answer by ending the
 * program at once, its unsaved work with it: the program's own Quit is asked instead, on AWT's event thread, and ends it
 * once nothing is left to ask, as on the native macOS window. Nothing on other systems, which ask by closing the window.
 */
internal object SystemQuit {
    /** Has the system's quit ask [quit] from here on. */
    fun asks(quit: () -> Unit) {
        if (!Desktop.isDesktopSupported()) return
        val desktop = Desktop.getDesktop()
        if (desktop.isSupported(Desktop.Action.APP_QUIT_HANDLER)) desktop.setQuitHandler(handler(quit))
    }

    /** Answers the system that the program goes on, and asks [quit]. */
    internal fun handler(quit: () -> Unit) = QuitHandler { _, response ->
        response.cancelQuit()
        SwingUtilities.invokeLater(quit)
    }
}
