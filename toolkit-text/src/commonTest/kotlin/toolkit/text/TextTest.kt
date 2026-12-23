package toolkit.text

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TextTest {
    @AfterTest
    fun english() {
        Languages.current = English
    }

    private fun id(source: String, context: String? = null) = messageId(source, context)

    private val germanFile = """
        language-name = Deutsch
        language-sentence-case = keep

        # The command that writes the open document to its file.
        ${id("Save")} = Speichern
        ${id("Open", "state")} = Geöffnet
        ${id("Open")} = Öffnen
        ${id("Saved {file}")} = { ${'$'}file } gespeichert
        ${id("{count} file")} =
            { ${'$'}count ->
                [one] { ${'$'}count } Datei
               *[other] { ${'$'}count } Dateien
            }
        ${id("Line one\nand \"two\"")} =
            Zeile eins
            und "zwei"
    """.trimIndent()

    private val german = Catalog.of("de", listOf(germanFile))

    @Test
    fun aNameInsideASentenceFollowsTheLanguage() {
        assertEquals("layers", inSentence("Layers"))
        assertEquals("UV sets", inSentence("UV sets"), "a first word all in capitals stays")
        Languages.current = german
        assertEquals("Ebenen", inSentence("Ebenen"), "German keeps its nouns' capitals")
        Languages.current = Pseudo
        assertEquals("[Ļåýéŕš·]", inSentence("[Ļåýéŕš·]"))
    }

    @Test
    fun englishIsTheSourceItself() {
        val source = "Save environment as…"
        assertSame(source, source.loc)
        assertEquals("Saved a.env", "Saved {file}".loc("file" to "a.env"))
        assertEquals("1 file", "{count} file".loc(1, "{count} files"))
        assertEquals("0 files", "{count} file".loc(0, "{count} files"))
        assertEquals("{literal} braces", "{{literal}} braces".loc("literal" to "x"))
    }

    @Test
    fun aCatalogTranslatesByTheEnglish() {
        Languages.current = german
        assertEquals("Speichern", "Save".loc)
        assertEquals("Öffnen", "Open".loc)
        assertEquals("Geöffnet", "Open".loc(context = "state"))
        assertEquals("a.env gespeichert", "Saved {file}".loc("file" to "a.env"))
        assertEquals("1 Datei", "{count} file".loc(1, "{count} files"))
        assertEquals("3 Dateien", "{count} file".loc(3, "{count} files"))
        assertEquals("Zeile eins\nund \"zwei\"", "Line one\nand \"two\"".loc)
        assertEquals("Deutsch", german.name)
    }

    @Test
    fun whatIsNotTranslatedShowsInEnglish() {
        Languages.current = german
        assertEquals("Not in the catalog", "Not in the catalog".loc)
        assertEquals("Saved a.env twice", "Saved {file} twice".loc("file" to "a.env"))
        assertEquals("2 trees", "{count} tree".loc(2, "{count} trees"))
    }

    @Test
    fun pluralsFollowTheLanguagesRules() {
        val polish = Catalog.of(
            "pl",
            listOf(
                """
                ${id("{count} file")} =
                    { ${'$'}count ->
                        [one] { ${'$'}count } plik
                        [few] { ${'$'}count } pliki
                       *[many] { ${'$'}count } plików
                    }
                """.trimIndent(),
            ),
        )
        Languages.current = polish
        assertEquals(listOf("1 plik", "2 pliki", "5 plików", "22 pliki", "25 plików"), listOf(1, 2, 5, 22, 25).map { "{count} file".loc(it, "{count} files") })
    }

    @Test
    fun catalogsOfOneLanguageMerge() {
        val program = "${id("Sketch")} = Skizze\n${id("Save")} = Sichern\n"
        Languages.current = Catalog.of("de", listOf(germanFile, program))
        assertEquals("Skizze", "Sketch".loc)
        assertEquals("Speichern", "Save".loc, "the first file's translation stands")
    }

    @Test
    fun theTemplateSaysEachTextAsTheCodeDoes() {
        val texts = listOf(
            "Save", "Saved {file}", "{{literal}} braces", "a } and a {", "Line one\nand \"two\"", " leading space", "trailing space ",
            "[not a variant", "*not a default", ".not an attribute", "Two lines\n  the second indented\n\nand a blank one", "100% {count}",
            "\nled by a break", "ended by a break\n", "{1}, {a b} and {} stay", "a\ttab", "\n", "ends in a tab\t",
        )
        val arguments = arrayOf<Pair<String, Any?>>("file" to "a.env", "literal" to "x", "count" to "3")
        val same = Catalog.of("en-x-template", listOf(texts.joinToString("\n") { fluentMessage(it, null, null) }))
        for (text in texts) assertEquals(English.text(text, null, arguments), same.text(text, null, arguments), text)
        val plural = Catalog.of("en-x-template", listOf(fluentMessage("{count} file in {place}", "{count} files in {place}", "a context")))
        for (count in listOf(1, 2)) {
            assertEquals("{count} file in {place}".loc(count, "{count} files in {place}", "place" to "a"), plural.plural("{count} file in {place}", "{count} files in {place}", count, "a context", arrayOf("place" to "a")))
        }
    }

    @Test
    fun aBrokenCatalogSaysWhereAndKeepsTheRest() {
        val problems = mutableListOf<String>()
        val broken = Catalog.of("de", listOf("${id("Save")} = Speichern\n${id("Open")} = { \n"), problem = { _, it -> problems += it })
        assertEquals(1, problems.size, problems.toString())
        Languages.current = broken
        assertEquals("Speichern", "Save".loc)
        assertEquals("Open", "Open".loc)
    }

    @Test
    fun idsAreStableAndApart() {
        assertEquals(id("Saved {file}"), id("Saved {file}"))
        assertTrue(id("Saved {file}").startsWith("saved-file-"))
        assertTrue(id("3D view").startsWith("text-3d-view-"))
        assertTrue(id("Open") != id("Open", "state"))
        assertTrue(Regex("[a-z][a-z0-9-]*").matches(id("Ünïcode — and 3D!")))
    }

    @Test
    fun pseudoKeepsPlaceholdersAndKeyLetters() {
        Languages.current = Pseudo
        assertEquals("[Šåṽé ţĥé ƒîľé {file}····]", Pseudo.text("Save the file {file}", null, emptyArray()))
        assertEquals("[&Såṽé·]", "&Save".loc)
        assertEquals("[Šåṽéđ a.env··]", "Saved {file}".loc("file" to "a.env"))
    }

    @Test
    fun aSystemLanguageFindsItsClosest() {
        Languages.add("de", listOf(germanFile))
        assertEquals("de", Languages.closest("de_AT").code)
        assertEquals("de", Languages.closest("de").code)
        assertSame(English, Languages.closest("sv-SE"))
        assertSame(Pseudo, Languages.available.last())
    }

    /** Languages added are parsed only as they are asked for a text, and say all they did parsed at once. */
    @Test
    fun aLanguageAddedReadsAsOneParsedAtOnce() {
        val names = listOf(
            "language-name = Deutsch\n", "# A comment\r\n\r\nlanguage-name = Deutsch\r\nlanguage-sentence-case = keep\r\n", "language-name=Deutsch", "language-name =\n    Deutsch\n    von hier\n",
            "language-name =\n\n    Deutsch\n", "language-names = Viele\nlanguage-name = Deutsch\n", "${id("Save")} = Sichern\n    language-name = kein Name\n", "language-name =\nlanguage-name = Deutsch\n",
            "language-name = Deutsch\nlanguage-name = Later\n", "language-name = { language-word } eins\nlanguage-word = Deutsch\n", "language-name = {\"Deutsch\"}\n", "language-name = Deutsch\n    .short = DE\n", "language-name =\n    .short = DE\n",
            "\uFEFFlanguage-name = Deutsch\n", "language-name\n", "language-name", "",
        )
        for ((i, first) in names.withIndex()) for (second in listOf(null, "language-name = Zweite\n")) {
            val code = "de-x-name$i${if (second == null) "" else "b"}"
            val files = listOfNotNull(first + "${id("Open")} = Öffnen\n", second)
            Languages.add(code, files)
            val added = Languages.named(code)!!
            val whole = Catalog.of(code, files)
            assertEquals(whole.name, added.name, "the name in $files")
            for (text in listOf("Open", "Save", "Missing")) assertEquals(whole.text(text, null, emptyArray()), added.text(text, null, emptyArray()), "$text in $files")
            assertEquals(whole.inSentence("Ebenen"), added.inSentence("Ebenen"))
            assertEquals(whole.decimal, added.decimal)
        }
    }

    @Test
    fun whatIsShownAndWhatDoesNotReadFollowWhatIsAdded() {
        val code = "de-x-added"
        Languages.add(code, listOf("language-name = Eins\n${id("Save")} = Speichern\n"))
        Languages.current = Languages.named(code)!!
        assertEquals("Speichern", "Save".loc)
        assertEquals("Sketch", "Sketch".loc, "English where it has none")
        // More of the language shown, its own standing before what is shipped: shown at once, its problems by its own files.
        val problems = Languages.add(code, listOf("${id("Save")} = Sichern\n", "${id("Sketch")} = Skizze\n${id("Open")} = { \n"), own = true)
        assertEquals("Sichern", "Save".loc)
        assertEquals("Skizze", "Sketch".loc)
        assertEquals("Eins", Languages.current.name)
        assertEquals(listOf(1), problems.map { it.first })
        // Its problems were said: files added after say theirs alone.
        assertEquals(emptyList(), Languages.add(code, listOf("${id("Close")} = Zu\n")))
        assertEquals("Zu", "Close".loc)
    }
}
