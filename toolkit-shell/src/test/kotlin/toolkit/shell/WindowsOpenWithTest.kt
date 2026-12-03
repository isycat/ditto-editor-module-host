package toolkit.shell

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * On Windows, a program that takes no file's default (the IDE) listed under Open with through the registry itself,
 * reg.exe and all, with its classes under a scratch key of the test's own (HKCU\Software\moonshine-test-…\Classes),
 * never the person's: its OpenWithProgids entries written, the extension's own class and content type left as they
 * were, and the scratch key deleted after. The shell is not told (no SHChangeNotify), as nothing of the person's changed.
 * Elsewhere it does nothing: Linux and macOS have their own tests.
 */
class WindowsOpenWithTest {
    private val ide = object : FileOpener {
        override val id = "ide"
        override val name = "moonshine IDE"
        override val fileTypes = listOf(
            FileType("kt", "Kotlin source", "text/x-kotlin", "org.kotlinlang.kotlin", declares = false),
            FileType("slang", "Slang shader", "text/x-slang", "cat.isy.moonshine.slang"),
        )
        override val takesDefault = false
    }

    @Test
    fun theIdeIsListedUnderOpenWithInTheRegistryAndTheDefaultStays() {
        if (!System.getProperty("os.name").startsWith("Windows")) return
        val scratch = "Software\\moonshine-test-${java.util.UUID.randomUUID()}"
        val registry = WindowsRegistry(root = "$scratch\\Classes")
        try {
            // The person's own choice for .kt, as another program made it.
            registry.write(listOf(RegistryValue(".kt", null, "SomeIde.kt"), RegistryValue(".kt", "Content Type", "text/plain")))
            var told = 0
            val windows = WindowsAssociations(registry) { told++ }
            val launcher = Path.of("C:\\Program Files\\moonshine IDE\\moonshine-ide.exe")
            assertFalse(windows.associated(ide, launcher))
            val said = windows.ensure(ide, launcher)
            assertTrue(said.isNotEmpty())
            assertEquals(1, told)
            assertEquals("", registry.read(".kt\\OpenWithProgids", "moonshine.ide.kt"))
            assertEquals("", registry.read(".slang\\OpenWithProgids", "moonshine.ide.slang"))
            assertEquals("\"C:\\Program Files\\moonshine IDE\\moonshine-ide.exe\" \"%1\"", registry.read("moonshine.ide.kt\\shell\\open\\command"))
            assertEquals("SomeIde.kt", registry.read(".kt"), "the program a double-click starts stays the person's")
            assertEquals("text/plain", registry.read(".kt", "Content Type"))
            assertNull(registry.read(".slang"), "no extension is given a class")
            assertTrue(windows.associated(ide, launcher))
            assertTrue(windows.ensure(ide, launcher).isEmpty(), "so already, nothing is written again")
        } finally {
            val reg = System.getenv("SystemRoot")?.let { Path.of(it, "System32", "reg.exe").toString() } ?: "reg.exe"
            Commands.run(listOf(reg, "delete", "HKCU\\$scratch", "/f"))
        }
        val reg = System.getenv("SystemRoot")?.let { Path.of(it, "System32", "reg.exe").toString() } ?: "reg.exe"
        assertTrue(Commands.run(listOf(reg, "query", "HKCU\\$scratch"))?.exit != 0, "the scratch key is gone")
    }
}
