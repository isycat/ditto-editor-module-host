package toolkit.files

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The origin's files in a real browser, which itself moves files but no directory. */
class BrowserFilesTest {
    @Test
    fun aDirectoryMovesWholeAndOnlyOnce() = runTest {
        val at = BrowserFileStore.temporaryDirectory("move")
        val from = at.resolve("from")
        BrowserFileStore.write(from.resolve("1.txt"), "one".encodeToByteArray())
        BrowserFileStore.write(from.resolve("within").resolve("2.txt"), "two".encodeToByteArray())

        val moved = listOf("a", "b").map { name -> async { runCatching { BrowserFileStore.move(from, at.resolve(name)) }.isSuccess } }.awaitAll()
        assertEquals(1, moved.count { it }, "one of two moves of the same directory has it")
        val to = at.resolve(if (moved[0]) "a" else "b")
        assertEquals("one", BrowserFileStore.read(to.resolve("1.txt")).decodeToString())
        assertEquals("two", BrowserFileStore.read(to.resolve("within").resolve("2.txt")).decodeToString())
        assertNull(BrowserFileStore.kind(from))

        for (file in listOf(to.resolve("1.txt"), to.resolve("within").resolve("2.txt"), to.resolve("within"), to)) BrowserFileStore.delete(file)
    }
}
