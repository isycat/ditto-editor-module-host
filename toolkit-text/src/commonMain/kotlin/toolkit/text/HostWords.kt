package toolkit.text

import toolkit.text.words.GERMAN_WORDS
import toolkit.text.words.JAPANESE_WORDS
import toolkit.text.words.KOREAN_WORDS
import toolkit.text.words.SIMPLIFIED_CHINESE_WORDS
import toolkit.text.words.SWEDISH_WORDS
import toolkit.text.words.TRADITIONAL_CHINESE_WORDS

/**
 * What the host's own parts say in other languages, so far the feedback card: it stands behind what a program adds to
 * [Languages] in one of them, on every target. A program that offers none of them offers no more languages by it.
 */
internal object HostWords {
    /** The languages it has, by their code. */
    val files: Map<String, String> = mapOf(
        "de" to GERMAN_WORDS,
        "sv" to SWEDISH_WORDS,
        "zh-Hans" to SIMPLIFIED_CHINESE_WORDS,
        "zh-Hant" to TRADITIONAL_CHINESE_WORDS,
        "ja" to JAPANESE_WORDS,
        "ko" to KOREAN_WORDS,
    )

    /** The Fluent file for a program's language [code], also where it names a country ("de-AT", "zh-TW"), or null for none. */
    fun of(code: String): String? {
        val parts = code.lowercase().replace('_', '-').split('-')
        // A program's private language is its own.
        if ("x" in parts) return null
        if (parts[0] != "zh") return files[parts[0]]
        val traditional = "hant" in parts || "hans" !in parts && parts.any { it in TRADITIONAL }
        return files[if (traditional) "zh-Hant" else "zh-Hans"]
    }

    /** Where Chinese is written in traditional letters. */
    private val TRADITIONAL = setOf("tw", "hk", "mo")
}
