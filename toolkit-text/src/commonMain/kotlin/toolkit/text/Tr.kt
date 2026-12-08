package toolkit.text

/**
 * English source text a declaration keeps and translates each time it is read ([tr]), so that what it names follows
 * the language when that changes: a command's title, a property's tooltip. Written as a plain string where it is
 * declared; the build's text check (`./gradlew visibleText`) reads it there for the translators' template.
 */
typealias SourceText = String

/** [source], English, in the current language ([Languages.current]). In composition, what calls it redraws when the language changes. */
fun tr(source: String): String = Languages.current.text(source, null, NO_ARGUMENTS)

/**
 * [source] in the current language, each of its placeholders ({file}) replaced by the argument of that name:
 * `tr("Saved {file}", "file" to name)`. `{{` writes a brace. [context] tells apart two meanings of one English text
 * ("Open" as a state, not a command): `tr("Open", context = "state")`.
 */
fun tr(source: String, vararg arguments: Pair<String, Any?>, context: String? = null): String =
    Languages.current.text(source, context, arguments)

/**
 * [one] or [other] (the English for one and for any other number), in the form [count] takes in the current language,
 * its {count} replaced by [count] and its other placeholders by [arguments]: `tr("{count} file", "{count} files", n)`.
 */
fun tr(one: String, other: String, count: Int, vararg arguments: Pair<String, Any?>, context: String? = null): String =
    Languages.current.plural(one, other, count, context, arguments)

/**
 * [text], already in the current language, as it reads inside a sentence of it, by that language's rule
 * ([Language.inSentence]): `tr("Move {panel} into its own window", "panel" to inSentence(tr(panel.title)))`.
 */
fun inSentence(text: String): String = Languages.current.inSentence(text)

/**
 * [items], already in the current language, as one of its sentences lists them: "Oak", "Oak and Ash", "Oak, Ash and
 * Elm". The patterns that join them are the language's own (as ICU's list patterns): two, and each item added after.
 */
fun listed(items: List<String>): String = when (items.size) {
    0 -> ""
    1 -> items[0]
    2 -> tr("{first} and {second}", "first" to items[0], "second" to items[1], context = "a list of two")
    else -> {
        var list = items[0]
        for (i in 1 until items.size - 1) list = tr("{list}, {item}", "list" to list, "item" to items[i], context = "a list, an item added")
        tr("{list} and {item}", "list" to list, "item" to items.last(), context = "a list, its last item added")
    }
}

private val NO_ARGUMENTS = emptyArray<Pair<String, Any?>>()

/** [text] with each {name} replaced by its argument, {count} by [count] where there is one. */
internal fun fill(text: String, arguments: Array<out Pair<String, Any?>>, count: Int?): String {
    if ('{' !in text) return text
    val out = StringBuilder(text.length + 16)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '{' && i + 1 < text.length && text[i + 1] == '{') {
            out.append('{')
            i += 2
            continue
        }
        if (c == '}' && i + 1 < text.length && text[i + 1] == '}') {
            out.append('}')
            i += 2
            continue
        }
        val end = if (c == '{') text.indexOf('}', i + 1) else -1
        if (end > i) {
            val name = text.substring(i + 1, end)
            val argument = arguments.firstOrNull { it.first == name }
            when {
                argument != null -> out.append(argument.second)
                name == "count" && count != null -> out.append(count)
                else -> out.append(text, i, end + 1)
            }
            i = end + 1
        } else {
            out.append(c)
            i++
        }
    }
    return out.toString()
}
