package toolkit.shell

import platform.posix.usleep
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals

/** Programs started for the person on Windows: a program and a batch file each get their words as they are. */
class StartedProgramMingwTest {
    @Test
    fun aBatchFileGetsItsWordsAndRunsNoneOfThem() {
        val root = Disk.temporaryDirectory("toolkit started")
        try {
            val said = root.resolve("said.txt")
            // Each word as cmd.exe has it, its quotes on; then the file whole, by a rename.
            Disk.write(root.resolve("editor.cmd"), "@echo off\r\n>said.new echo %1\r\n>>said.new echo %2\r\n>>said.new echo %3\r\nren said.new said.txt\r\n".encodeToByteArray())
            assertEquals(null, startOrWhy(listOf("${root.text}/editor", "a&echo.>ran.txt&b.kt", "%OS% x", "D:\\a b\\c.kt:3"), root.text))
            var waited = 0
            while (Disk.kind(said) == null && waited++ < 400) usleep(50_000u)
            assertEquals(listOf("\"a&echo.>ran.txt&b.kt\"", "\"%OS% x\"", "\"D:\\a b\\c.kt:3\""), Disk.read(said).decodeToString().trim().lines().map { it.trim() })
            assertEquals(null, Disk.kind(root.resolve("ran.txt")), "nothing in a word is run")
            assertEquals(FileKind.FILE, Disk.kind(FilePath.of("${root.text}/editor.cmd")))
        } finally {
            // The batch file and its directory are cmd.exe's until it ends, a moment after its last line.
            var tries = 0
            while (runCatching { for (entry in Disk.entries(root)) Disk.delete(entry.path); Disk.delete(root) }.isFailure && tries++ < 200) usleep(50_000u)
        }
    }

    @Test
    fun aProgramThatIsNotThereIsSaid() {
        assertEquals("Could not start no-such-editor: there is no such program", startOrWhy(listOf("no-such-editor"), null))
        assertEquals("Could not start cmd: there is no directory C:/no such place", startOrWhy(listOf("cmd"), "C:/no such place"))
    }
}
