package toolkit.text

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class TextTest {
    @AfterTest
    fun english() {
        Languages.current = English
    }

    private val german = Catalog.of(
        Po.read(
            """
            msgid ""
            msgstr ""
            "Language: de\n"
            "X-Language-Name: Deutsch\n"
            "Plural-Forms: nplurals=2; plural=(n != 1);\n"
            "X-Sentence-Case: keep\n"

            #. The command that writes the open document to its file.
            #: moonshine-app-shell/src/main/kotlin/moonshine/appshell/SavePrompt.kt
            msgid "Save"
            msgstr "Speichern"

            msgctxt "state"
            msgid "Open"
            msgstr "Geöffnet"

            msgid "Open"
            msgstr "Öffnen"

            msgid "Saved {file}"
            msgstr "{file} gespeichert"

            msgid "{count} file"
            msgid_plural "{count} files"
            msgstr[0] "{count} Datei"
            msgstr[1] "{count} Dateien"

            #, fuzzy
            msgid "Close"
            msgstr "Schließen"

            msgid "Line one\n"
            "and \"two\""
            msgstr "Zeile eins\n"
            "und \"zwei\""

            msgid "Untranslated"
            msgstr ""
            """.trimIndent(),
        ),
    )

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
        assertSame(source, tr(source))
        assertEquals("Saved a.env", tr("Saved {file}", "file" to "a.env"))
        assertEquals("1 file", tr("{count} file", "{count} files", 1))
        assertEquals("0 files", tr("{count} file", "{count} files", 0))
        assertEquals("{literal} braces", tr("{{literal}} braces", "literal" to "x"))
    }

    @Test
    fun aCatalogTranslatesByTheEnglish() {
        Languages.current = german
        assertEquals("Speichern", tr("Save"))
        assertEquals("Öffnen", tr("Open"))
        assertEquals("Geöffnet", tr("Open", context = "state"))
        assertEquals("a.env gespeichert", tr("Saved {file}", "file" to "a.env"))
        assertEquals("1 Datei", tr("{count} file", "{count} files", 1))
        assertEquals("3 Dateien", tr("{count} file", "{count} files", 3))
        assertEquals("Zeile eins\nund \"zwei\"", tr("Line one\nand \"two\""))
        assertEquals("Deutsch", german.name)
    }

    @Test
    fun whatIsNotTranslatedShowsInEnglish() {
        Languages.current = german
        assertEquals("Close", tr("Close"), "a fuzzy guess is not shown")
        assertEquals("Untranslated", tr("Untranslated"))
        assertEquals("Not in the catalog", tr("Not in the catalog"))
        assertEquals("2 trees", tr("{count} tree", "{count} trees", 2))
    }

    @Test
    fun pluralRules() {
        val polish = PluralForms.parse("nplurals=3; plural=(n==1 ? 0 : n%10>=2 && n%10<=4 && (n%100<10 || n%100>=20) ? 1 : 2);")
        assertEquals(listOf(2, 0, 1, 1, 2, 2, 2, 1, 2), listOf(0L, 1, 2, 4, 5, 12, 14, 22, 25).map(polish::of))
        val arabic = PluralForms.parse("nplurals=6; plural=(n==0 ? 0 : n==1 ? 1 : n==2 ? 2 : n%100>=3 && n%100<=10 ? 3 : n%100>=11 ? 4 : 5);")
        assertEquals(listOf(0, 1, 2, 3, 4, 5), listOf(0L, 1, 2, 5, 11, 100).map(arabic::of))
        val french = PluralForms.parse("nplurals=2; plural=(n > 1);")
        assertEquals(listOf(0, 0, 1), listOf(0L, 1, 2).map(french::of))
        val japanese = PluralForms.parse("nplurals=1; plural=0;")
        assertEquals(listOf(0, 0), listOf(1L, 7).map(japanese::of))
        assertFailsWith<IllegalArgumentException> { PluralForms.parse("nplurals=2; plural=(n !! 1);") }
        assertFailsWith<IllegalArgumentException> { PluralForms.parse("plural=(n != 1);") }
    }

    @Test
    fun catalogsOfOneLanguageMerge() {
        val program = Catalog.of(Po.read("msgid \"\"\nmsgstr \"Language: de\\n\"\n\nmsgid \"Sketch\"\nmsgstr \"Skizze\"\n\nmsgid \"Save\"\nmsgstr \"Sichern\"\n"))
        Languages.current = german.with(program)
        assertEquals("Skizze", tr("Sketch"))
        assertEquals("Speichern", tr("Save"), "the first catalog's translation stands")
    }

    @Test
    fun poWritesWhatItReads() {
        val entries = listOf(
            PoEntry(null, "Save", notes = listOf("A command."), places = listOf("a/B.kt")),
            PoEntry("state", "Open"),
            PoEntry(null, "{count} file", plural = "{count} files"),
            PoEntry(null, "Tab\there, \"quoted\"\\ and\nnew line"),
        )
        val read = Po.read(Po.write(mapOf("Language" to "de"), entries))
        assertEquals(mapOf("Language" to "de"), read.header)
        assertEquals(entries.map { it.copy(translations = emptyList()) }, read.entries.map { if (it.translations.all(String::isEmpty)) it.copy(translations = emptyList()) else it })
    }

    @Test
    fun aBrokenCatalogSaysWhere() {
        val e = assertFailsWith<IllegalArgumentException> { Po.read("msgid \"Save\"\nmsgstr \"Speichern\"\nmsgwhat \"x\"\n") }
        assertEquals("line 3: \"msgwhat\" is not a PO field", e.message)
        assertFailsWith<IllegalArgumentException> { Catalog.of(Po.read("msgid \"Save\"\nmsgstr \"Speichern\"\n")) }
    }

    @Test
    fun pseudoKeepsPlaceholdersAndKeyLetters() {
        Languages.current = Pseudo
        assertEquals("[Šåṽé ţĥé ƒîľé {file}····]", Pseudo.text("Save the file {file}", null))
        assertEquals("[&Såṽé·]", tr("&Save"))
        assertEquals("[Šåṽéđ a.env··]", tr("Saved {file}", "file" to "a.env"))
    }

    @Test
    fun aSystemLanguageFindsItsClosest() {
        Languages.add(german)
        assertEquals("de", Languages.closest("de_AT").code)
        assertEquals("de", Languages.closest("de").code)
        assertSame(English, Languages.closest("sv-SE"))
        assertSame(Pseudo, Languages.available.last())
    }
}
