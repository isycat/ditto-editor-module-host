package toolkit.pictures

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Views of the same pictures opened, closed and opened again, on a system that gives a closed handle's number to the
 * next thing opened, as Windows does, and with a driver that answers each export of an object with one number.
 */
class PictureHandlesTest {
    /** What each open number names. */
    private val open = HashMap<Long, String>()
    private val wrong = ArrayList<String>()
    private val gone = HashSet<SharedPictures.Picture>()

    private fun opens(what: String): Long = generateSequence(4L) { it + 4 }.first { it !in open }.also { open[it] = what }

    private val handles = PictureHandles(object : PictureHandles.System {
        override fun twin(handle: Long) = open[handle]?.let(::opens) ?: 0L
        override fun same(one: Long, other: Long) = one in open && open[one] == open[other]
        override fun close(handle: Long) {
            if (open.remove(handle) == null) wrong += "closed $handle, no open handle"
        }

        override fun weakly(picture: SharedPictures.Picture): () -> SharedPictures.Picture? = { picture.takeUnless { it in gone } }
    })

    private inner class Drawn(val name: String) : SharedPictures.Picture {
        override val width = 1
        override val height = 1
        override val memorySize = 4L
        override var retired = false
        var exports = 0
        private var exported: SharedPictures.Handles? = null

        override fun takeHandles(): SharedPictures.Handles {
            exports++
            return exported ?: SharedPictures.Handles(opens("$name memory"), opens("$name ready"), opens("$name done")).also { exported = it }
        }
    }

    /** What importing [picture] by the handles given finds under their numbers. */
    private fun imports(picture: Drawn) {
        val given = handles.of(picture)
        assertEquals(listOf("memory", "ready", "done").map { "${picture.name} $it" }, listOf(given.memory, given.ready, given.done).map { open[it] })
    }

    @AfterTest
    fun closedOnlyItsOwn() = assertEquals(emptyList(), wrong)

    @Test
    fun aViewClosedAndOpenedAgainImportsTheSamePictures() {
        val pictures = List(3) { Drawn("picture $it") }
        repeat(5) { round ->
            // Two views of one source at once.
            repeat(2) { pictures.forEach(::imports) }
            opens("another's $round")
            repeat(2) { pictures.forEach(handles::letGo) }
        }
        assertEquals(listOf(1, 1, 1), pictures.map { it.exports })
        pictures.forEach { it.retired = true }
        assertFalse(handles.sweep())
        assertEquals(List(5) { "another's $it" }, open.values.sorted(), "only the others' are left open")
    }

    @Test
    fun aRetiredPictureStaysWhileAViewHasIt() {
        val picture = Drawn("picture")
        imports(picture)
        picture.retired = true
        handles.sweep()
        imports(picture)
        handles.letGo(picture)
        assertTrue(open.isNotEmpty())
        handles.letGo(picture)
        assertTrue(open.isEmpty())
    }

    @Test
    fun aPictureGoneWithItsSourceIsClosed() {
        val picture = Drawn("picture")
        imports(picture)
        handles.letGo(picture)
        assertTrue(handles.sweep(), "one waits, with no view to say when it goes")
        gone += picture
        assertFalse(handles.sweep())
        assertTrue(open.isEmpty())
    }

    @Test
    fun aNumberClosedByAnotherIsLeftToWhoHasItNow() {
        val picture = Drawn("picture")
        val given = handles.of(picture)
        // As a driver that closed what it imported.
        open.remove(given.memory)
        assertEquals(given.memory, opens("another's"))
        handles.letGo(picture)
        val again = handles.of(picture)
        assertNotEquals(given.memory, again.memory)
        assertEquals("picture memory", open[again.memory])
        handles.letGo(picture)
        picture.retired = true
        handles.sweep()
        assertEquals(listOf("another's"), open.values.toList())
    }

    @Test
    fun aPictureWrappedAnewIsClosedOnce() {
        val first = Drawn("picture")
        imports(first)
        val again = object : SharedPictures.Picture by first {
            override var retired = false
        }
        val given = handles.of(again)
        first.retired = true
        handles.letGo(first)
        assertEquals("picture memory", open[given.memory], "the newer still has it")
        again.retired = true
        handles.letGo(again)
        assertTrue(open.isEmpty())
    }
}
