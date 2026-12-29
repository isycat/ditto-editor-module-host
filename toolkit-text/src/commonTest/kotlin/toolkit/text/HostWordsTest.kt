package toolkit.text

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The host's own texts in other languages: whole in each, and behind what a program says itself. */
class HostWordsTest {
    @AfterTest
    fun english() {
        Languages.current = English
    }

    /** Each message's id with its English, which the line above it says, and what it is translated to. */
    private fun messages(file: String): Map<String, Pair<String, String>> {
        val found = LinkedHashMap<String, Pair<String, String>>()
        for (block in file.trim().split("\n\n").drop(1)) {
            val (english, message) = block.split('\n', limit = 2)
            val id = message.substringBefore(" =")
            assertNull(found.put(id, english.removePrefix("# ") to message.substringAfter(" =")), "$id is there once")
        }
        return found
    }

    @Test
    fun everyLanguageHasEveryTextWithItsPlaceholders() {
        val german = messages(HostWords.files.getValue("de"))
        assertTrue(german.size > 100, "${german.size}")
        for ((code, file) in HostWords.files) {
            Catalog.of(code, listOf(file)) { _, problem -> error("$code: $problem") }
            val messages = messages(file)
            assertEquals(german.mapValues { it.value.first }, messages.mapValues { it.value.first }, code)
            for ((id, said) in messages) {
                val (english, translated) = said
                val context = Regex(" \\((what [^)]*)\\)$").find(english)
                assertEquals(messageId(english.removeSuffix(context?.value ?: ""), context?.groupValues?.get(1)), id, "$code: $english")
                val names = Regex("\\{(\\w+)\\}").findAll(english).map { it.groupValues[1] }.toSet()
                assertEquals(names, Regex("\\{ \\$(\\w+)").findAll(translated).map { it.groupValues[1] }.toSet(), "$code: $english")
            }
        }
    }

    @Test
    fun theyStandBehindTheProgramsOwn() {
        Languages.add("ja", listOf("language-name = 日本語\n${messageId("Cancel", null)} = やめる\n"))
        Languages.current = assertNotNull(Languages.named("ja"))
        assertEquals("やめる", "Cancel".loc)
        assertEquals("フィードバックを送る", "Give feedback".loc)
        assertEquals("スペルミス 2 件", "{count} misspelled".loc(2, "{count} misspelled"))
        assertEquals("A text of the program's", "A text of the program's".loc)
    }

    @Test
    fun aProgramWithoutALanguageOffersNoneByThem() {
        assertNull(Languages.named("ko"))
        assertEquals(English, Languages.closest("ko-KR"))
    }

    @Test
    fun aCountrysLanguageHasTheTextsOfItsOwn() {
        for ((code, of) in listOf("de-AT" to "de", "sv_SE" to "sv", "zh" to "zh-Hans", "zh-CN" to "zh-Hans", "zh-TW" to "zh-Hant", "zh-Hant-HK" to "zh-Hant", "zh-Hans-HK" to "zh-Hans")) {
            assertEquals(HostWords.files[of], HostWords.of(code), code)
        }
        for (code in listOf("fr", "en-GB", "de-x-own")) assertNull(HostWords.of(code), code)
    }
}
