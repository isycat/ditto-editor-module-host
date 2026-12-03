package toolkit.text

// No dependencies, so the build's text check names placeholders with this same file.

/** The placeholders ({file}) [text] names, in order, each once: what a translation of it must name as well. */
fun placeholders(text: String): List<String> {
    val names = mutableListOf<String>()
    var i = 0
    while (i < text.length) {
        if (text.startsWith("{{", i)) { i += 2; continue }
        if (text[i] == '{') {
            val end = text.indexOf('}', i + 1)
            if (end > i) {
                val name = text.substring(i + 1, end)
                if (name !in names) names += name
                i = end + 1
                continue
            }
        }
        i++
    }
    return names
}
