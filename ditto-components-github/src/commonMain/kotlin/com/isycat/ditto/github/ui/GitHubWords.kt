package com.isycat.ditto.github.ui

import com.isycat.ditto.github.ui.words.GERMAN_GIT_WORDS
import com.isycat.ditto.github.ui.words.JAPANESE_GIT_WORDS
import com.isycat.ditto.github.ui.words.KOREAN_GIT_WORDS
import com.isycat.ditto.github.ui.words.SIMPLIFIED_CHINESE_GIT_WORDS
import com.isycat.ditto.github.ui.words.SWEDISH_GIT_WORDS
import com.isycat.ditto.github.ui.words.TRADITIONAL_CHINESE_GIT_WORDS

/**
 * What this module says in other languages than English, which a program adds for the languages it offers, behind those of its
 * own: `Languages.add("sv", listOfNotNull(own, GitHubWords.files["sv"]))`. A language nobody adds is not offered by it.
 */
object GitHubWords {
    /** The Fluent file of each language, by its code. */
    val files: Map<String, String> = mapOf(
        "de" to GERMAN_GIT_WORDS,
        "sv" to SWEDISH_GIT_WORDS,
        "zh-Hans" to SIMPLIFIED_CHINESE_GIT_WORDS,
        "zh-Hant" to TRADITIONAL_CHINESE_GIT_WORDS,
        "ja" to JAPANESE_GIT_WORDS,
        "ko" to KOREAN_GIT_WORDS,
    )
}
