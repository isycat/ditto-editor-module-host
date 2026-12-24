package toolkit.files

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** A failure is told in Windows' own words, of the file saved. */
class WindowsWordsTest {
    @Test
    fun anErrorIsToldInWindowsWords() {
        for (code in listOf(FULL_DISK, BAD_NAME)) {
            val words = NativeFiles.windowsWords(code)
            assertFalse("$code" in words || words.endsWith(".") || words != words.trim(), words)
        }
        assertEquals("Windows error 536870911", NativeFiles.windowsWords(536870911u), "a number Windows has no words for")
    }

    @Test
    fun aSaveThatFailsBesideTheFileNamesTheFile() {
        val root = Disk.temporaryDirectory("save-failures")
        val file = root.resolve("plant?")
        try {
            val failure = assertFailsWith<FileProblem> { Disk.write(file, byteArrayOf(1)) }
            val why = NativeFiles.windowsWords(BAD_NAME)
            assertEquals("$file can't be read or written: $why", failure.message)
            assertEquals(why, failure.why)
        } finally {
            Disk.delete(root)
        }
    }

    private companion object {
        /** ERROR_DISK_FULL. */
        const val FULL_DISK = 112u

        /** ERROR_INVALID_NAME: a name Windows allows no file. */
        const val BAD_NAME = 123u
    }
}
