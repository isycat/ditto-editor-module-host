package com.isycat.editormodule.frame

import java.nio.file.Path
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals

/** Files macOS asks an app to open wait until its window can open them, then open there as they come. */
class FinderFilesTest {
    @Test
    fun filesAskedForBeforeTheWindowWaitAndLaterOnesOpenInIt() {
        FinderFiles.deliver(Path.of("/a.note"))
        val opened = ArrayList<Path>()
        assertEquals(listOf(Path.of("/a.note")), FinderFiles.openWith { opened.add(it) })
        FinderFiles.deliver(Path.of("/b.note"))
        SwingUtilities.invokeAndWait {}
        assertEquals(listOf(Path.of("/b.note")), opened)
    }
}
