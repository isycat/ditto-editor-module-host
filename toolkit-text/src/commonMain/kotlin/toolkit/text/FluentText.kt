package toolkit.text

// No dependencies, so the build's text check and template name messages and write them with this same file.

/**
 * The Fluent message id of the English [source] in [context]: its first words, for a translator to read, and a hash of
 * the whole text and its context, so that two texts never share an id and the same text always has the same one.
 * "Saved {file}" is `saved-file-1c2b3a4d`. A plural is named by its English singular.
 */
fun messageId(source: String, context: String?): String {
    val words = StringBuilder()
    var count = 0
    var inWord = false
    for (c in source) {
        val letter = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'
        if (letter) {
            if (!inWord) {
                if (count == MAX_WORDS || words.length >= MAX_SLUG) break
                if (words.isNotEmpty()) words.append('-')
                count++
                inWord = true
            }
            words.append(c.lowercaseChar())
        } else inWord = false
    }
    // An id starts with a letter: a text that does not ("3D view") is named after the word "text".
    val slug = if (words.isEmpty() || words[0] !in 'a'..'z') "text" + (if (words.isEmpty()) "" else "-$words") else words.toString()
    var hash = 0x811c9dc5.toInt()
    fun mix(text: String) { for (c in text) hash = (hash xor c.code) * 0x01000193 }
    if (context != null) {
        mix(context)
        mix("\u0004")
    }
    mix(source)
    return slug + "-" + (hash.toLong() and 0xffffffffL).toString(16).padStart(8, '0')
}

private const val MAX_WORDS = 5
private const val MAX_SLUG = 40

/**
 * [text], written as loc takes it ({file} a placeholder, `{{` and `}}` a brace), as a Fluent pattern: `{ $file }`, and
 * what Fluent would read otherwise as a string literal: a brace, a `{name}` whose name is no Fluent identifier, a line's
 * leading blank or its first `[`, `*` or `.`, the text's last blank and a line break at its start or end. A text with a
 * line break inside is written as a block, each line indented.
 */
fun fluentPattern(text: String): String {
    val out = StringBuilder(text.length + 16)
    fun literal(c: Char) {
        out.append("{\"")
        when (c) {
            '\n' -> out.append("\\u000A")
            '\t' -> out.append("\\u0009")
            else -> out.append(c)
        }
        out.append("\"}")
    }
    var block = false
    var lineStart = true
    var i = 0
    while (i < text.length) {
        val c = text[i]
        val last = i == text.length - 1
        when {
            c == '\n' && i != 0 && !last -> {
                out.append("\n    ")
                block = true
                lineStart = true
                i++
                continue
            }
            c == '\n' -> literal(c).also { i++ }
            text.startsWith("{{", i) -> { literal('{'); i += 2 }
            text.startsWith("}}", i) -> { literal('}'); i += 2 }
            c == '{' && isIdentifier(text, i + 1, text.indexOf('}', i + 1)) -> {
                val end = text.indexOf('}', i + 1)
                out.append("{ $").append(text, i + 1, end).append(" }")
                i = end + 1
            }
            c == '{' || c == '}' -> { literal(c); i++ }
            (c == ' ' || c == '\t') && (lineStart || last) -> { literal(c); i++ }
            lineStart && (c == '[' || c == '*' || c == '.') -> { literal(c); i++ }
            else -> { out.append(c); i++ }
        }
        lineStart = false
    }
    return if (block) "\n    $out" else out.toString()
}

/** Whether [text] from [start] to [end] (exclusive) is a Fluent identifier: a letter, then letters, digits, `_` and `-`. */
private fun isIdentifier(text: String, start: Int, end: Int): Boolean {
    if (end <= start) return false
    val first = text[start]
    if (first !in 'a'..'z' && first !in 'A'..'Z') return false
    for (i in start + 1 until end) {
        val c = text[i]
        if (c !in 'a'..'z' && c !in 'A'..'Z' && c !in '0'..'9' && c != '_' && c != '-') return false
    }
    return true
}

/** The Fluent message of [source] (and its plural [other], selected by `$count`), as `id = pattern`. */
fun fluentMessage(source: String, other: String?, context: String?): String {
    val id = messageId(source, context)
    if (other == null) return "$id = ${fluentPattern(source)}"
    return "$id =\n    { \$count ->\n        [one] ${fluentPattern(source).trimStart()}\n       *[other] ${fluentPattern(other).trimStart()}\n    }"
}
