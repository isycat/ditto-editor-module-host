package toolkit.text

/**
 * One text of a gettext PO file: its [context] (`msgctxt`), the English [source] (`msgid`) and its plural ([plural],
 * `msgid_plural`), the [translations] (`msgstr`, or `msgstr[0]`, `msgstr[1]`… for a plural), what the translator is
 * told ([notes], `#.`), where it is used ([places], `#:`) and its [flags] (`#,`: fuzzy, a guess no one has checked).
 */
data class PoEntry(
    val context: String?,
    val source: String,
    val plural: String? = null,
    val translations: List<String> = emptyList(),
    val notes: List<String> = emptyList(),
    val places: List<String> = emptyList(),
    val flags: Set<String> = emptySet(),
) {
    val fuzzy: Boolean get() = "fuzzy" in flags
}

/**
 * A gettext PO file, as Poedit, Weblate and Crowdin edit it: its [header] fields (`Language`, `Plural-Forms` and the
 * others, from the entry whose source is empty) and its [entries]. Read with [Po.read], written with [Po.write]. No
 * dependencies, so the build's text check reads and writes catalogs with this same file.
 */
class Po(val header: Map<String, String>, val entries: List<PoEntry>) {
    companion object {
        /** The PO file [text] says. Throws [IllegalArgumentException] naming the line where it is not one. */
        fun read(text: String): Po {
            val entries = mutableListOf<PoEntry>()
            var header = emptyMap<String, String>()
            var context: String? = null
            var source: String? = null
            var plural: String? = null
            val translations = mutableMapOf<Int, String>()
            val notes = mutableListOf<String>()
            val places = mutableListOf<String>()
            val flags = mutableSetOf<String>()
            // Which string a continued line ("…") adds to: msgctxt, msgid, msgid_plural, or msgstr[index].
            var field = ""
            var index = 0
            var obsolete = false

            fun end() {
                val id = source
                if (id != null && !obsolete) {
                    if (id.isEmpty() && context == null) header = headerFields(translations[0].orEmpty())
                    else entries += PoEntry(context, id, plural, List(if (translations.isEmpty()) 0 else translations.keys.max() + 1) { translations[it].orEmpty() }, notes.toList(), places.toList(), flags.toSet())
                }
                context = null; source = null; plural = null; obsolete = false
                translations.clear(); notes.clear(); places.clear(); flags.clear(); field = ""
            }

            fun append(line: Int, value: String) {
                when (field) {
                    "msgctxt" -> context = context.orEmpty() + value
                    "msgid" -> source = source.orEmpty() + value
                    "msgid_plural" -> plural = plural.orEmpty() + value
                    "msgstr" -> translations[index] = translations[index].orEmpty() + value
                    else -> throw IllegalArgumentException("line $line: a string with no field before it")
                }
            }

            text.lineSequence().forEachIndexed { i, raw ->
                val line = i + 1
                val content = raw.trim()
                when {
                    content.isEmpty() -> end()
                    content.startsWith("#~") -> {
                        if (source != null && !obsolete) end()
                        obsolete = true
                    }
                    content.startsWith("#.") -> notes += content.substring(2).trim()
                    content.startsWith("#:") -> places += content.substring(2).trim().split(' ').filter { it.isNotEmpty() }
                    content.startsWith("#,") -> flags += content.substring(2).split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    content.startsWith("#") -> {}
                    content.startsWith("\"") -> append(line, unquote(line, content))
                    else -> {
                        val keyword = content.substringBefore(' ').substringBefore('"').trim()
                        val value = unquote(line, content.substring(keyword.length).trim())
                        when {
                            keyword == "msgctxt" -> {
                                if (source != null) end()
                                field = "msgctxt"; context = value
                            }
                            keyword == "msgid" -> {
                                if (source != null) end()
                                field = "msgid"; source = value
                            }
                            keyword == "msgid_plural" -> { field = "msgid_plural"; plural = value }
                            keyword == "msgstr" -> { field = "msgstr"; index = 0; translations[0] = value }
                            keyword.startsWith("msgstr[") && keyword.endsWith("]") -> {
                                index = keyword.substring(7, keyword.length - 1).toIntOrNull() ?: throw IllegalArgumentException("line $line: \"$keyword\"")
                                field = "msgstr"; translations[index] = value
                            }
                            else -> throw IllegalArgumentException("line $line: \"$keyword\" is not a PO field")
                        }
                    }
                }
            }
            end()
            return Po(header, entries)
        }

        /** [header] and [entries] as a PO file, sources in the order given, every string escaped as gettext does. */
        fun write(header: Map<String, String>, entries: List<PoEntry>): String = buildString {
            append("msgid \"\"\nmsgstr \"\"\n")
            for ((name, value) in header) append('"').append(escape("$name: $value\n")).append("\"\n")
            for (entry in entries) {
                append('\n')
                entry.notes.forEach { append("#. ").append(it).append('\n') }
                if (entry.places.isNotEmpty()) append("#: ").append(entry.places.joinToString(" ")).append('\n')
                if (entry.flags.isNotEmpty()) append("#, ").append(entry.flags.joinToString(", ")).append('\n')
                entry.context?.let { append("msgctxt \"").append(escape(it)).append("\"\n") }
                append("msgid \"").append(escape(entry.source)).append("\"\n")
                if (entry.plural != null) {
                    append("msgid_plural \"").append(escape(entry.plural)).append("\"\n")
                    val forms = entry.translations.ifEmpty { listOf("", "") }
                    forms.forEachIndexed { i, form -> append("msgstr[").append(i).append("] \"").append(escape(form)).append("\"\n") }
                } else {
                    append("msgstr \"").append(escape(entry.translations.firstOrNull().orEmpty())).append("\"\n")
                }
            }
        }

        private fun headerFields(text: String): Map<String, String> =
            text.lines().filter { ':' in it }.associate { it.substringBefore(':').trim() to it.substringAfter(':').trim() }

        private fun unquote(line: Int, quoted: String): String {
            require(quoted.length >= 2 && quoted.first() == '"' && quoted.last() == '"') { "line $line: a string is not in quotes" }
            val out = StringBuilder(quoted.length)
            var i = 1
            while (i < quoted.length - 1) {
                val c = quoted[i]
                if (c == '\\' && i + 1 < quoted.length - 1) {
                    i++
                    out.append(
                        when (val e = quoted[i]) {
                            'n' -> '\n'
                            't' -> '\t'
                            'r' -> '\r'
                            '"' -> '"'
                            '\\' -> '\\'
                            else -> throw IllegalArgumentException("line $line: \\$e is not a PO escape")
                        },
                    )
                } else out.append(c)
                i++
            }
            return out.toString()
        }

        private fun escape(text: String): String = buildString(text.length + 8) {
            for (c in text) when (c) {
                '\n' -> append("\\n")
                '\t' -> append("\\t")
                '\r' -> append("\\r")
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                else -> append(c)
            }
        }
    }
}
