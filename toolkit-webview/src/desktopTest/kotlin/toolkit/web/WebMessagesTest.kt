package toolkit.web

import androidx.compose.ui.input.key.Key
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The messages toolkit-web is asked with and answers with, byte for byte as its web.h has them. */
class WebMessagesTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun aMessageHoldsItsLengthItsKindAndItsFields() {
        assertContentEquals(bytes(13, 0, 0, 0, 1, 0x20, 3, 0, 0, 0x58, 2, 0, 0, 0, 0, 0xC0, 0x3F), WebMessage.size(800, 600, 1.5f))
        assertContentEquals(bytes(8, 0, 0, 0, 2, 1, 0, 0, 0, 'a'.code, 0xC3, 0xA9), WebMessage.show("a", "é"))
        assertContentEquals(bytes(1, 0, 0, 0, 7), WebMessage.taken())
    }

    @Test
    fun aMessageLongerThanItsFirstRoomIsWhole() {
        val text = "x".repeat(100_000)
        val message = WebMessage.show("file:///a.html", text)
        assertEquals(message.size - 4, message.intAt(0))
        assertEquals(text, message.decodeToString(4 + 1 + 4 + 14))
    }

    @Test
    fun messagesAreReadInWhateverPiecesTheyCome() {
        val sent = ByteArray(200) { it.toByte() }
        var at = 0
        val reader = WebReader { into ->
            val count = minOf(7, sent.size - at, into.size)
            sent.copyInto(into, 0, at, at + count)
            at += count
            if (count == 0) -1 else count
        }
        val first = ByteArray(5)
        val rest = ByteArray(195)
        assertTrue(reader.fill(first))
        assertTrue(reader.fill(rest))
        assertContentEquals(sent, first + rest)
        assertFalse(reader.fill(ByteArray(1)))
    }

    @Test
    fun aChoiceIsReadWithItsGroups() {
        val said = """{"x":8.5,"y":20,"width":61,"chosen":1,"options":[{"text":"one","disabled":false,"group":""},{"text":"two","disabled":true,"group":"more"}]}"""
        val choice = assertIs<WebNews.Choice>(WebNews.of(5, said.encodeToByteArray()))
        assertEquals(8.5f, choice.x)
        assertEquals(1, choice.chosen)
        assertEquals(listOf("one" to true, "two" to false), choice.options.map { it.text to it.enabled })
        assertEquals("more", choice.options[1].group)
        assertNull(WebNews.of(5, "{".encodeToByteArray()))
    }

    @Test
    fun aKeyIsNamedAsThePageHearsIt() {
        val letter = assertNotNull(PageKey.of(Key.A, 'a'.code))
        assertEquals(listOf("a", "KeyA", "a"), listOf(letter.name, letter.code, letter.text))
        assertEquals(0x41, letter.virtual)
        // With Ctrl held a system gives the control character: the key is its letter still, and types nothing.
        val chord = assertNotNull(PageKey.of(Key.A, 1))
        assertEquals(listOf("a", "KeyA", ""), listOf(chord.name, chord.code, chord.text))
        assertEquals("Enter", PageKey.of(Key.Enter, '\n'.code)?.name)
        // A letter of a layout with no such key in the table types itself all the same.
        assertEquals("é", PageKey.of(Key.Unknown, 'é'.code)?.text)
        assertNull(PageKey.of(Key.F5, 0xFFFF))
    }

    @Test
    fun aFilesAddressIsAsABrowserWritesIt() {
        assertEquals("file:///home/a%20b/%C3%A9%23.html", addressOf(FilePath.of("/home/a b/é#.html")))
        assertEquals("file:///D:/w/page.html", addressOf(FilePath.of("D:/w/page.html")))
    }
}
