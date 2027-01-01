package com.isycat.ditto.github.ui

import toolkit.text.Languages
import toolkit.text.messageId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the panel and its dialogs say in other languages: whole in each, every text under its name with its placeholders. */
class GitHubWordsTest {
    /** Each message's id with its English, which the line above it says, and what it is translated to. */
    private fun messages(file: String): Map<String, Pair<String, String>> {
        val found = LinkedHashMap<String, Pair<String, String>>()
        for (block in file.trim().split("\n\n")) {
            val (english, message) = block.split('\n', limit = 2)
            val id = message.substringBefore(" =")
            assertNull(found.put(id, english.removePrefix("# ") to message.substringAfter(" =")), "$id is there once")
        }
        return found
    }

    @Test
    fun everyLanguageHasEveryTextWithItsPlaceholders() {
        assertEquals(setOf("de", "sv", "zh-Hans", "zh-Hant", "ja", "ko"), GitHubWords.files.keys)
        val german = messages(GitHubWords.files.getValue("de"))
        assertTrue(german.size > 150, "${german.size}")
        for ((code, file) in GitHubWords.files) {
            assertEquals(emptyList(), Languages.add(code, listOf("language-name = $code\n", file)).toList(), code)
            val messages = messages(file)
            assertEquals(german.mapValues { it.value.first }, messages.mapValues { it.value.first }, code)
            for ((id, said) in messages) {
                val (english, translated) = said
                assertEquals(messageId(english, null), id, "$code: $english")
                val names = Regex("\\{(\\w+)\\}").findAll(english).map { it.groupValues[1] }.toSet()
                assertEquals(names, Regex("\\{ \\$(\\w+)").findAll(translated).map { it.groupValues[1] }.toSet(), "$code: $english")
            }
        }
    }
}
