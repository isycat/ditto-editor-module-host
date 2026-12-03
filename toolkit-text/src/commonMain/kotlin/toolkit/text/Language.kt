package toolkit.text

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * A language a program shows its text in: its [code] (BCP 47, "de", "pt-BR"), its [name] in itself ("Deutsch"), and
 * how it says an English [source] ([text]) and a number's plural ([plural]). Where it has no translation, the English
 * shows.
 */
abstract class Language(val code: String, val name: String) {
    /** [source] in this language, in [context] where the English means more than one thing. */
    abstract fun text(source: String, context: String?): String

    /** The plural form of [one] and [other] (the English singular and plural) [count] takes in this language. */
    abstract fun plural(one: String, other: String, count: Long, context: String?): String

    /**
     * [text], already in this language, as it reads inside one of its sentences (ICU's capitalisation for the middle of a
     * sentence): "Layers" in "Move layers into its own window". By default its first letter goes lower case, unless its
     * first word is all capitals ("UV"); a language whose nouns keep their capitals (German) keeps it as it is.
     */
    open fun inSentence(text: String): String = lowerFirst(text)

    override fun toString() = "$name ($code)"

    protected companion object {
        fun lowerFirst(text: String): String {
            val first = text.substringBefore(' ')
            return if (first.length > 1 && first.all { it.isUpperCase() }) text else text.replaceFirstChar { it.lowercaseChar() }
        }
    }
}

/** The English a program is written in: each text as its source says it. */
object English : Language("en", "English") {
    override fun text(source: String, context: String?) = source
    override fun plural(one: String, other: String, count: Long, context: String?) = if (count == 1L) one else other
}

/**
 * Translations read from PO files ([of]), as many as name the same language merged into one ([with]): the program's own
 * and those of its modules or a game with text of its own.
 */
class Catalog private constructor(
    code: String,
    name: String,
    val plurals: PluralForms,
    private val texts: Map<String, List<String>>,
    private val keepsCapitals: Boolean,
) : Language(code, name) {
    /** How many texts it translates. */
    val size: Int get() = texts.size

    override fun text(source: String, context: String?): String =
        texts[key(source, context)]?.firstOrNull()?.takeIf { it.isNotEmpty() } ?: source

    override fun plural(one: String, other: String, count: Long, context: String?): String {
        val forms = texts[key(one, context)] ?: return English.plural(one, other, count, context)
        return forms.getOrNull(plurals.of(count))?.takeIf { it.isNotEmpty() } ?: English.plural(one, other, count, context)
    }

    override fun inSentence(text: String): String = if (keepsCapitals) text else lowerFirst(text)

    /** This catalog and [other]'s texts in one, this one's translation kept where both have one. */
    fun with(other: Catalog): Catalog {
        require(other.code == code) { "$other is not $this" }
        return Catalog(code, name, plurals, other.texts + texts, keepsCapitals || other.keepsCapitals)
    }

    companion object {
        /**
         * The PO file [po]'s translations: unchecked guesses (fuzzy) and empty ones left out, as gettext leaves them. Its
         * header's `X-Sentence-Case: keep` says the language keeps a word's capital inside a sentence ([inSentence]).
         */
        fun of(po: Po): Catalog {
            val code = po.header["Language"]?.takeIf { it.isNotEmpty() }?.replace('_', '-')
                ?: throw IllegalArgumentException("a catalog names its language in its header (Language: de)")
            val plurals = po.header["Plural-Forms"]?.let(PluralForms::parse) ?: PluralForms.ENGLISH
            val texts = HashMap<String, List<String>>(po.entries.size * 2)
            for (entry in po.entries) {
                if (entry.fuzzy || entry.translations.all { it.isEmpty() }) continue
                texts[key(entry.source, entry.context)] = entry.translations
            }
            return Catalog(code, po.header["X-Language-Name"]?.takeIf { it.isNotEmpty() } ?: code, plurals, texts, po.header["X-Sentence-Case"]?.trim() == "keep")
        }

        /** Where a text is kept: its source, after its context and gettext's separator where it has one. */
        private fun key(source: String, context: String?) = if (context == null) source else "$context\u0004$source"
    }
}

/**
 * The pseudolocale (qps-ploc, as Windows and Android have it): the English with its letters accented, a third longer
 * and in brackets, "[Šåvé·]". A picture in it shows what is not translatable (no brackets) and what a longer language
 * would cut off. Placeholders ({file}) and the key letter after & stay as they are.
 */
object Pseudo : Language("qps-ploc", "Pseudo") {
    override fun text(source: String, context: String?) = pseudo(source)
    override fun plural(one: String, other: String, count: Long, context: String?) = pseudo(if (count == 1L) one else other)

    /** As it was translated: its bracket first, the English rule would change nothing a picture shows. */
    override fun inSentence(text: String) = text

    private const val PLAIN = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val ACCENTED = "åƀçđéƒĝĥîĵķľɱñöþǫŕšţûṽŵẋýžÅƁÇĐÉƑĜĤÎĴĶĽṀÑÖÞǪŔŠŢÛṼŴẊÝŽ"

    fun pseudo(source: String): String = buildString(source.length * 3 / 2 + 2) {
        append('[')
        var letters = 0
        var i = 0
        while (i < source.length) {
            val c = source[i]
            when {
                c == '{' && source.indexOf('}', i) > i -> {
                    val end = source.indexOf('}', i)
                    append(source, i, end + 1)
                    i = end
                }
                c == '&' && i + 1 < source.length -> {
                    append(c).append(source[i + 1])
                    i++
                }
                else -> {
                    val at = PLAIN.indexOf(c)
                    if (at >= 0) {
                        append(ACCENTED[at])
                        letters++
                    } else append(c)
                }
            }
            i++
        }
        repeat((letters + 2) / 3) { append('·') }
        append(']')
    }
}

/**
 * The languages a program can show ([available]) and the one it shows now ([current]), which every program
 * in one process shares. [current] is snapshot state, so what reads it in composition redraws when it changes.
 */
object Languages {
    private var catalogs: Map<String, Catalog> by mutableStateOf(emptyMap())

    /** The language shown now. */
    var current: Language by mutableStateOf<Language>(English)

    /** English, each catalog's language by name, and the pseudolocale last. */
    val available: List<Language> get() = listOf(English) + catalogs.values.sortedBy { it.name } + Pseudo

    /** Adds [catalog]'s translations, merged into those of its language already added. */
    fun add(catalog: Catalog) {
        val known = catalogs[catalog.code]
        val merged = known?.with(catalog) ?: catalog
        catalogs = catalogs + (catalog.code to merged)
        if (current.code == catalog.code) current = merged
    }

    /** The language whose [code][Language.code] is [code], or null where there is none. */
    fun named(code: String): Language? = available.firstOrNull { it.code.equals(code, ignoreCase = true) }

    /**
     * The language closest to [tag], a system's language ("de-AT", "pt_BR"): the language itself, else its main one
     * ("de"), else English.
     */
    fun closest(tag: String): Language {
        val code = tag.replace('_', '-')
        return named(code) ?: named(code.substringBefore('-')) ?: English
    }
}
