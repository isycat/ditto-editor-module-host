package toolkit.shell

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import toolkit.files.FilePath

/** A test is no person at the program: links and files it asks to open start nothing, and are kept for it to read. */
class OutsideTest {
    @AfterTest
    fun forget() = Outside.forget()

    @Test
    fun aLinkOrFileAskedForInATestOpensNothingAndIsKept() {
        Outside.forget()
        assertFalse(Outside.allowed)
        assertFalse(Outside.browse("https://example.com/a?b=c"))
        assertFalse(Outside.open(FilePath.of("/tmp/notes.md")))
        assertEquals(listOf("browse https://example.com/a?b=c", "open /tmp/notes.md"), Outside.refused)
    }
}
