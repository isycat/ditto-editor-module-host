package toolkit.shell

import org.junit.Assume
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** What a program starts outside itself for the person at it, which a test is not: here nothing is ever started. */
class OutsideTest {
    /** A program that is certainly on this machine and would certainly start: the Java running this test. */
    private val java: Path = Path.of(System.getProperty("java.home"), "bin", if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java")

    private fun children() = ProcessHandle.current().children().map { it.pid() }.toList().toSet()

    @BeforeTest
    fun forget() = Outside.forget()

    @Test
    fun noPersonIsAtATest() {
        assertFalse(Outside.forPerson, "only a program's own main says a person is at it")
        assertFalse(Outside.allowed)
    }

    @Test
    fun aProgramThatWouldStartIsNotStartedAndIsKept() {
        assertEquals(true, Files.isRegularFile(java), "the test's own Java is there to be started: $java")
        val before = children()
        assertFalse(Outside.start(listOf(java.toString(), "-version")))
        assertFalse(Outside.start(listOf(java.toString(), "-version"), Path.of(System.getProperty("java.home"))))
        assertEquals(before, children(), "no process was started")
        assertEquals(listOf("$java -version", "$java -version"), Outside.refused)
    }

    @Test
    fun filesAndLinksAreNotOpenedAndAreKept() {
        val directory = Files.createTempDirectory("moonshine-outside")
        try {
            val before = children()
            assertFalse(Outside.open(directory))
            assertFalse(Outside.browse(URI("https://example.com/docs")))
            assertEquals(before, children(), "no process was started")
            assertEquals(listOf("open $directory", "browse https://example.com/docs"), Outside.refused)
        } finally {
            Files.delete(directory)
        }
    }

    @Test
    fun aFileShownInTheFileManagerIsNotShownAndIsKept() {
        val directory = Files.createTempDirectory("moonshine-outside")
        val file = Files.createFile(directory.resolve("Lamp post.plant"))
        try {
            val before = children()
            var failed: String? = null
            assertFalse(Outside.reveal(file) { failed = it })
            assertFalse(Outside.desktopOpen(directory))
            assertEquals(null, Outside.waitFor(listOf(java.toString(), "-version"), 1))
            assertEquals(before, children(), "no process was started")
            assertEquals(listOf("reveal $file"), Outside.refused)
            assertEquals(null, failed, "refused is not failed: nothing was tried")
        } finally {
            Files.delete(file)
            Files.delete(directory)
        }
    }

    @Test
    fun linuxsFileManagerIsAskedToSelectTheFileByItsAddress() {
        Assume.assumeTrue("a Linux path is one only on Linux", System.getProperty("os.name") == "Linux")
        val file = Path.of("/home/someone/My plants/Lamp post.plant")
        val command = FileManager.linuxShowItems(file)
        assertEquals("dbus-send", command.first())
        assertEquals("org.freedesktop.FileManager1.ShowItems", command[6])
        assertEquals("array:string:file:///home/someone/My%20plants/Lamp%20post.plant", command[7], "one argument, spaces and all")
    }

    @Test
    fun explorerIsAskedToSelectTheFileWithItsPathQuotedAfterTheSwitch() {
        assertEquals("/select,\"C:\\games\\Door.sfx\"", FileManager.explorerSelectParameters("C:\\games\\Door.sfx"))
        assertEquals(
            "/select,\"C:\\Users\\Ella Cat\\My Games\\Lamp post, tall.plant\"",
            FileManager.explorerSelectParameters("C:\\Users\\Ella Cat\\My Games\\Lamp post, tall.plant"),
            "spaces and commas inside the quotes, the switch outside them",
        )
        val unicode = "D:\\Musique\\Nocturne n°2 — 夜想曲\\Ünïcødé ✿.sfx"
        assertEquals("/select,\"$unicode\"", FileManager.explorerSelectParameters(unicode), "every letter as it was")
        assertEquals("\\\\server\\share\\a b.env", FileManager.explorerSelectParameters("\\\\server\\share\\a b.env").removePrefix("/select,\"").removeSuffix("\""))
    }

    @Test
    fun onlyTheLatestOfWhatWasRefusedIsKept() {
        repeat(100) { Outside.open(Path.of("file-$it")) }
        assertEquals(64, Outside.refused.size)
        assertEquals("open file-99", Outside.refused.last())
        assertEquals("open file-36", Outside.refused.first())
        Outside.forget()
        assertEquals(emptyList(), Outside.refused)
    }
}
