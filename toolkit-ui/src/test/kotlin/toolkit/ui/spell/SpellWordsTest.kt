package toolkit.ui.spell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpellWordsTest {
    private fun words(text: String) = SpellWords.find(text).map { it.text }

    @Test
    fun proseIsReadAsWordsWithInnerApostrophesAndRanges() {
        assertEquals(listOf("This", "isn't", "wrong"), words("This isn't wrong."))
        val found = SpellWords.find("a teh cat")
        assertEquals(listOf("teh", "cat"), found.map { it.text })
        assertEquals(2..4, found.first().range)
        assertEquals(listOf("quoted"), words("'quoted'"))
    }

    @Test
    fun whatIsNotAWordToSpellIsLeftOut() {
        assertEquals(listOf("see", "or", "mail"), words("see https://example.com/a_path?x=1 or mail me@example.com"))
        assertEquals(listOf("and"), words("C:\\Users\\a\\file.txt and src/main/Thing.kt"))
        assertEquals(listOf("run", "and", "with"), words("run evalall.ps1 and notes.md. with -Pditto.native.targets=all."))
        assertEquals(emptyList(), words("HTTP SQL x 42 v2 abc123"))
        assertEquals(listOf("hello", "world", "times"), words("hello, world. 3 times"))
    }

    @Test
    fun namesAreReadAsTheirParts() {
        assertEquals(listOf("camel", "Case", "Name"), words("camelCaseName"))
        assertEquals(listOf("Http", "Server"), words("HttpServer"))
        assertEquals(listOf("Server"), words("HTTPServer"), "HTTP is an acronym")
        assertEquals(listOf("snake", "case", "name"), words("snake_case_name"))
        assertEquals(listOf("well", "known"), words("well-known"))
    }

    @Test
    fun onlyTheRangesGivenAreRead() {
        val text = "teh # teh"
        assertEquals(listOf(6), SpellWords.find(text, listOf(5..8)).map { it.range.first })
    }

    @Test
    fun aSessionAsksTheSystemOnceIgnoresForTheRunAndAddsToTheUserDictionary() {
        val asked = ArrayList<String>()
        val added = ArrayList<String>()
        val checker = object : SpellChecker {
            override val name = "test"
            override fun misspelled(word: String): Boolean = word.also { asked += it } in setOf("teh", "zorbly")
            override fun suggestions(word: String, limit: Int) = if (word == "teh") listOf("the", "tech") else emptyList()
            override fun addToDictionary(word: String) {
                added += word
            }
        }
        val session = SpellSession(checker)
        assertEquals(listOf("teh", "zorbly"), session.check("teh zorbly cat").map { it.text })
        session.check("teh teh")
        assertEquals(1, asked.count { it == "teh" }, "asked of the system once")
        assertTrue(session.isMisspelledKnown("teh"))
        assertEquals(listOf("the", "tech"), session.suggestions("teh"))
        val before = session.revision
        session.ignore("Teh")
        assertFalse(session.isMisspelledKnown("teh"))
        assertEquals(listOf("zorbly"), session.check("teh zorbly").map { it.text })
        session.addToDictionary("zorbly")
        assertEquals(listOf("zorbly"), added)
        assertEquals(emptyList(), session.check("zorbly"))
        assertTrue(session.revision > before)
    }
}
