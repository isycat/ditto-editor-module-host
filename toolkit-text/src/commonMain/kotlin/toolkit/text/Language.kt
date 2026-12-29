package toolkit.text

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.fluent.FluentArgs
import com.isycat.fluent.FluentBundle
import com.isycat.fluent.FluentError
import com.isycat.fluent.FluentFormatter
import com.isycat.fluent.FluentPattern
import com.isycat.fluent.BakedLocale
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * A language a program shows its text in: its [code] (BCP 47, "de", "pt-BR"), its [name] in itself ("Deutsch"), and
 * how it says an English [source] ([text]) and a number's plural ([plural]), each placeholder ({file}) filled from the
 * arguments of that name. Where it has no translation, the English shows.
 */
abstract class Language(val code: String, val name: String) {
    /** [source] in this language, in [context] where the English means more than one thing, filled from [arguments]. */
    abstract fun text(source: String, context: String?, arguments: Array<out Pair<String, Any?>>): String

    /**
     * The plural form of [one] and [other] (the English singular and plural) [count] takes in this language, its
     * {count} [count] and its other placeholders filled from [arguments].
     */
    abstract fun plural(one: String, other: String, count: Int, context: String?, arguments: Array<out Pair<String, Any?>>): String

    /**
     * [text], already in this language, as it reads inside one of its sentences (ICU's capitalisation for the middle of a
     * sentence): "Layers" in "Move layers into its own window". By default its first letter goes lower case, unless its
     * first word is all capitals ("UV"); a language whose nouns keep their capitals (German) keeps it as it is.
     */
    open fun inSentence(text: String): String = lowerFirst(text)

    /** The mark between a number's whole part and its fraction as this language writes it (CLDR's): "0.5", "0,5" in German. */
    open val decimal: Char get() = '.'

    /**
     * How much room its words need for what English says in 1: what a layout multiplies a width by that was chosen for
     * English names. Most translations of a short text are longer than it.
     */
    open val room: Float get() = 1f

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
    override fun text(source: String, context: String?, arguments: Array<out Pair<String, Any?>>) = fill(source, arguments, null)

    override fun plural(one: String, other: String, count: Int, context: String?, arguments: Array<out Pair<String, Any?>>) =
        fill(if (count == 1) one else other, arguments, count)
}

/**
 * Translations read from Fluent files (.ftl), every file of one language ([of]) in one bundle: the program's own and
 * those of its modules or a game with text of its own, the first file's message kept where two name the same text. Each
 * message is named by its English ([messageId]); its plural forms are those of the language's CLDR rules, selected by
 * `$count`. Two messages of its own say what the files cannot: `language-name` (its name in itself, "Deutsch") and
 * `language-sentence-case`, `keep` where its words keep their capitals inside a sentence ([inSentence]).
 *
 * One added to [Languages] is parsed as it is first asked for a text, from any thread: a program ships many languages and
 * shows one, and parsing them all held its start (EDITOR-11). Until then only its name is read.
 */
@OptIn(ExperimentalAtomicApi::class)
class Catalog private constructor(code: String, name: String, parse: () -> Parsed) : Language(code, name) {
    /** What its files say: their messages, whether its words keep their capitals, and what does not read, with its file's index. */
    private class Parsed(val bundle: FluentBundle, val keepsCapitals: Boolean, val problems: List<Pair<Int, String>>)

    private val parsed by lazy(parse)
    private val bundle: FluentBundle get() = parsed.bundle

    /** What of its files does not read as Fluent and is left out, with the file's index: asked for, it parses them. */
    internal val problems: List<Pair<Int, String>> get() = parsed.problems

    /** How many texts it translates. */
    val size: Int get() = bundle.messageIds.count { it != NAME && it != SENTENCE_CASE }

    override fun text(source: String, context: String?, arguments: Array<out Pair<String, Any?>>): String {
        val pattern = bundle.getMessage(messageId(source, context))?.value ?: return English.text(source, context, arguments)
        return format(pattern, arguments, null)
    }

    override fun plural(one: String, other: String, count: Int, context: String?, arguments: Array<out Pair<String, Any?>>): String {
        val pattern = bundle.getMessage(messageId(one, context))?.value ?: return English.plural(one, other, count, context, arguments)
        return format(pattern, arguments, count)
    }

    override fun inSentence(text: String): String = if (parsed.keepsCapitals) text else lowerFirst(text)

    // As CLDR writes one and a half in this language: the mark between its digits.
    override val decimal: Char by lazy { StringBuilder().also { BakedLocale(code).number(it, 1.5) }.first { !it.isDigit() } }

    // English of another country is no longer than this one, and Chinese, Japanese and Korean say it in fewer, wider letters.
    override val room: Float get() = if (code.substringBefore('-').lowercase() in SHORT) 1f else 1.25f

    /** One formatting's formatter and arguments, kept for the next: one thread at a time takes it, any other makes its own. */
    private class Formatting(val formatter: FluentFormatter, val arguments: FluentArgs)

    private val idle = AtomicReference<Formatting?>(null)

    private fun format(pattern: FluentPattern, arguments: Array<out Pair<String, Any?>>, count: Int?): String {
        val formatting = idle.exchange(null) ?: Formatting(bundle.newFormatter(), FluentArgs())
        val args = formatting.arguments.clear()
        for ((name, value) in arguments) args[name] = value
        if (count != null) args["count"] = count
        try {
            return formatting.formatter.format(pattern, args)
        } finally {
            args.clear()
            idle.store(formatting)
        }
    }

    companion object {
        private const val NAME = "language-name"
        private const val SENTENCE_CASE = "language-sentence-case"

        /**
         * The language [code]'s catalog of the Fluent [files], the first file's message kept where two have one. What a
         * file has that does not read as Fluent is left out, and said to [problem] with the file's index.
         */
        fun of(code: String, files: List<String>, problem: (file: Int, problem: String) -> Unit = { _, _ -> }): Catalog {
            val parsed = parse(code, files)
            for ((file, message) in parsed.problems) problem(file, message)
            return Catalog(code, name(parsed.bundle) ?: code) { parsed }
        }

        /** As [of], its [files] parsed once a text of it is asked for. */
        internal fun later(code: String, files: List<String>): Catalog = Catalog(code, nameIn(code, files) ?: code) { parse(code, files) }

        private fun parse(code: String, files: List<String>): Parsed {
            // Isolation marks keep a name of the other direction in its place: needed in a right-to-left language, and in a
            // left-to-right one only marks in copied text, titles and logs.
            val bundle = FluentBundle(code, useIsolating = code.substringBefore('-').lowercase() in RIGHT_TO_LEFT)
            val problems = mutableListOf<Pair<Int, String>>()
            for ((i, file) in files.withIndex()) for (error in bundle.addResource(file)) {
                if (error.kind != FluentError.Kind.OVERRIDE) problems += i to error.message
            }
            return Parsed(bundle, bundle.said(SENTENCE_CASE)?.trim() == "keep", problems)
        }

        private fun name(bundle: FluentBundle): String? = bundle.said(NAME)

        private fun FluentBundle.said(id: String): String? = getMessage(id)?.value?.let { format(it) }

        /**
         * The language's name as its [files] say it, without parsing the rest of them: its message alone, from where a line
         * starts with it to the next line that is not indented, which is where a Fluent message ends.
         */
        private fun nameIn(code: String, files: List<String>): String? {
            for (file in files) {
                var at = file.indexOf(NAME)
                while (at >= 0) {
                    val end = if (at == 0 || file[at - 1] == '\n') messageEnd(file, at) else at
                    if (end > at) {
                        val message = file.substring(at, end)
                        // One made of other messages is read with them.
                        if ('{' in message) return name(parse(code, files).bundle)
                        val alone = FluentBundle(code, useIsolating = false)
                        alone.addResource(message)
                        // The first there is stands, whatever it says, as in the bundle.
                        if (alone.getMessage(NAME) != null) return name(alone)
                    }
                    at = file.indexOf(NAME, at + NAME.length)
                }
            }
            return null
        }

        /** Where the message whose name starts at [start] of [file] ends: before the next line that is neither indented nor blank. */
        private fun messageEnd(file: String, start: Int): Int {
            var end = file.indexOf('\n', start)
            while (end >= 0 && end + 1 < file.length && file[end + 1] in " \r\n") end = file.indexOf('\n', end + 1)
            return if (end < 0) file.length else end + 1
        }

        /** The languages whose names need no more room than the English, by their main code. */
        private val SHORT = setOf("en", "ja", "ko", "yue", "zh")

        /** The languages written right to left (CLDR's character order), by their main code. */
        private val RIGHT_TO_LEFT = setOf("ar", "dv", "fa", "he", "ks", "ku", "ps", "sd", "ug", "ur", "yi")
    }
}

/**
 * The pseudolocale (qps-ploc, as Windows and Android have it): the English with its letters accented, a third longer
 * and in brackets, "[Šåvé·]". A picture in it shows what is not translatable (no brackets) and what a longer language
 * would cut off. Placeholders ({file}) and the key letter after & stay as they are.
 */
object Pseudo : Language("qps-ploc", "Pseudo") {
    override fun text(source: String, context: String?, arguments: Array<out Pair<String, Any?>>) = fill(pseudo(source), arguments, null)

    override fun plural(one: String, other: String, count: Int, context: String?, arguments: Array<out Pair<String, Any?>>) =
        fill(pseudo(if (count == 1) one else other), arguments, count)

    /** As it was translated: its bracket first, the English rule would change nothing a picture shows. */
    override fun inSentence(text: String) = text

    /** As a translation's, so that its pictures are laid out as one's are. */
    override val room: Float get() = 1.25f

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
    private var catalogs: Map<String, Catalog> by toolkit.text.processStateOf(emptyMap())

    /** Each language's Fluent files as added: a person's own first, then those shipped, each in the order added. */
    private val own = HashMap<String, List<String>>()
    private val shipped = HashMap<String, List<String>>()

    /** The language shown now. */
    var current: Language by toolkit.text.processStateOf<Language>(English)

    /** English, each catalog's language by name, and the pseudolocale last. */
    val available: List<Language> get() = listOf(English) + catalogs.values.sortedBy { it.name } + Pseudo

    /**
     * Adds the Fluent files [ftl] to the language [code]: shipped with a program, whose messages already added are kept
     * where both have one, or a person's [own], which stand before every shipped one. What the host's own parts say in
     * the language ([HostWords]) stands behind them all. Returns what of them does not read
     * as Fluent, which is left out, with each file's index in [ftl]: looking at it parses them, which otherwise waits until a
     * text in the language is asked for.
     */
    fun add(code: String, ftl: List<String>, own: Boolean = false): List<Pair<Int, String>> {
        val kept = if (own) this.own else shipped
        val before = kept.getOrElse(code) { emptyList() }
        kept[code] = before + ftl
        val all = this.own.getOrElse(code) { emptyList() } + shipped.getOrElse(code) { emptyList() } + listOfNotNull(HostWords.of(code))
        // Where the new files stand among all, so their problems alone are said.
        val first = (if (own) 0 else this.own.getOrElse(code) { emptyList() }.size) + before.size
        val catalog = Catalog.later(code, all)
        catalogs = catalogs + (code to catalog)
        if (current.code == code) current = catalog
        return Problems(catalog, first until first + ftl.size)
    }

    /** What of the files at [among] in [catalog]'s does not read, each by its place among them: known once it is looked at. */
    private class Problems(private val catalog: Catalog, private val among: IntRange) : AbstractList<Pair<Int, String>>() {
        private val found by lazy { catalog.problems.filter { it.first in among }.map { (file, problem) -> file - among.first to problem } }
        override val size: Int get() = found.size
        override fun get(index: Int) = found[index]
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
