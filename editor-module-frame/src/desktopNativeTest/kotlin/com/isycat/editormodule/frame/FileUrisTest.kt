package com.isycat.editormodule.frame

import androidx.compose.ui.platform.FileUris
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The file list a native window's clipboard carries as `text/uri-list` on X11: names, spaces, UTF-8 and `%` survive it. */
class FileUrisTest {
    @Test
    fun aPathIsWrittenAsAUriTheJvmWritesIt() {
        assertEquals("file:///home/a%20b/%C3%A9t%C3%A9%25.txt", FileUris.encode("/home/a b/été%.txt"))
        assertEquals("file:///tmp/a+b-c_d.e~f", FileUris.encode("/tmp/a+b-c_d.e~f"))
    }

    @Test
    fun aPathComesBackAsItWas() {
        for (path in listOf("/home/a b/été%.txt", "/tmp/x", "/tmp/😀 face/file#1?.md", "/a/100%")) {
            assertEquals(path, FileUris.decode(FileUris.encode(path)), path)
        }
    }

    @Test
    fun aListKeepsTheFilesInOrderAndDropsComments() {
        val list = "# copied\r\nfile:///a/one.txt\r\nhttps://example.com/x\r\nfile://localhost/b/t%20wo\r\n\r\n"
        assertEquals(listOf("/a/one.txt", "/b/t wo"), FileUris.paths(list))
        assertNull(FileUris.decode("https://example.com/x"))
    }
}
