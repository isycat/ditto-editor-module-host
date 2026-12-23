package toolkit.shell

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import toolkit.files.FilePath

/** A test is no person at the program: links, files and programs it asks for start nothing, and are kept for it to read. */
class OutsideTest {
    @AfterTest
    fun forget() = Outside.forget()

    @Test
    fun whatIsAskedForInATestStartsNothingAndIsKept() {
        Outside.forget()
        assertFalse(Outside.allowed)
        assertFalse(Outside.browse("https://example.com/a?b=c"))
        assertFalse(Outside.open(FilePath.of("/tmp/notes.md")))
        assertFalse(Outside.start(listOf("idea", "--line", "3", "/tmp/Main.kt")))
        assertEquals(listOf("browse https://example.com/a?b=c", "open /tmp/notes.md", "idea --line 3 /tmp/Main.kt"), Outside.refused)
    }
}
