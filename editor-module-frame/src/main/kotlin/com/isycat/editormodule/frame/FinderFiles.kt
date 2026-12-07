package com.isycat.editormodule.frame

import java.awt.Desktop
import java.nio.file.Path
import javax.swing.SwingUtilities
import com.isycat.editormodule.host.Dock

/**
 * The files macOS asks a program to open: Finder, the Dock and `open` pass a double-clicked file to a running or starting
 * program as an Apple event, not on its command line, as Windows and Linux do. Taken through AWT's open-file handler from as
 * early as the program starts ([install]); those that come before its window can open them wait, and are handed to it as
 * it does ([openWith]), and later ones open in it on AWT's event thread. Nothing on other systems.
 */
object FinderFiles {
    private val waiting = ArrayList<Path>()
    private var opener: ((Path) -> Unit)? = null

    /** Takes the files macOS asks the app to open from here on; called once, as early as the app starts. */
    fun install() {
        if (!System.getProperty("os.name").orEmpty().startsWith("Mac") || !Desktop.isDesktopSupported()) return
        val desktop = Desktop.getDesktop()
        if (!desktop.isSupported(Desktop.Action.APP_OPEN_FILE)) return
        desktop.setOpenFileHandler { event -> event.files.forEach { deliver(it.toPath().toAbsolutePath().normalize()) } }
    }

    @Synchronized
    internal fun deliver(file: Path) {
        val open = opener
        if (open == null) waiting.add(file) else SwingUtilities.invokeLater { open(file) }
    }

    /** Opens the files asked for from here on with [open]; the files asked for before, to open now. */
    @Synchronized
    fun openWith(open: (Path) -> Unit): List<Path> {
        opener = open
        return waiting.toList().also { waiting.clear() }
    }
}
