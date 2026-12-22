package toolkit.ui.spell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The layer [SpellSession] puts in front of the system's checker: what it lets through, and the typos it still catches. */
class SpellLexiconTest {
    /** A system dictionary of plain English that knows none of the trade's words. */
    private val english = setOf(
        "the", "a", "and", "of", "in", "is", "work", "tree", "call", "back", "smooth", "step", "play", "head", "welded",
        "filtered", "parent", "till", "sue", "red", "begin", "beginning", "until", "pursue", "rendered", "pass", "chain",
        "swap", "exports", "come", "out", "as", "its", "do", "mesh", "uses", "engine", "notice", "noticeable", "every", "time", "cede", "outline",
    )
    private val checker = object : SpellChecker {
        override val name = "plain English"
        override fun misspelled(word: String) = word.lowercase() !in english
        override fun suggestions(word: String, limit: Int) = emptyList<String>()
        override fun addToDictionary(word: String) {}
    }

    private fun marked(text: String, project: Collection<String> = emptyList()): List<String> =
        SpellSession(checker).apply { if (project.isNotEmpty()) addProjectWords(project) }.check(text).map { it.text }

    @Test
    fun aWordWrittenTwiceRunningIsMarkedAsRepeated() {
        val text = "the mesh uses the the engine, as The the head and its. Its work"
        val session = SpellSession(checker)
        val words = session.check(text)
        assertEquals(listOf("the" to 18..20, "the" to 37..39), words.map { it.text to it.range })
        assertTrue(words.all { session.repeats(text, it) }, "marked as repeated, not misspelled")
        assertFalse(session.repeats("the mesh", SpellWord("mesh", 4..7)))
        // Across punctuation or a line, it is two sentences or two lines' words, as Windows reads them.
        assertEquals(emptyList(), marked("the work. work\nthe\nthe"))
        // A word a right sentence doubles is not marked: dittoCODE's own comments and docs.
        assertEquals(emptyList(), marked("what each of those calls calls, of what it overrides those nothing else overrides overrides"))
        assertEquals(emptyList(), marked("as IntelliJ's Shift Shift opens it, Ctrl Ctrl+arrows clone carets, that that had had"))
        assertEquals(listOf("to", "an", "and", "a", "I"), marked("go to to it as an an edge and and more, a a mesh as I I said"))
        assertTrue(SpellSession(checker).let { it.repeats("a a", it.check("a a").single()) }, "a one-letter repeat is marked as repeated")
        // One-letter words are not otherwise spell checked.
        assertEquals(emptyList(), marked("a b c x I"))
    }

    @Test
    fun theTradesShortWordsAndScriptCodesAreRight() {
        assertEquals(emptyList(), marked("sized in ems from the icls of Beng, as javac compiles"))
    }

    @Test
    fun technicalWordsAreRightInTheirForms() {
        assertEquals(emptyList(), marked("the retargeters and inertialised swapchains and texels and the prepass and Vulkan"))
        assertEquals(emptyList(), marked("the inertialized retargeting"), "-ize as -ise")
        assertEquals(emptyList(), marked("the devops work is preferenced"))
    }

    @Test
    fun aCapitalisedWordInsideASentenceIsAName() {
        assertEquals(emptyList(), marked("its Zorbly exports and Ogg Vorbis come out as Unreal's do"))
        // At a sentence's start a capital says nothing, so the word is checked.
        assertEquals(listOf("Zorbly"), marked("Zorbly exports come out."))
        assertEquals(listOf("Zorbly"), marked("the mesh. Zorbly exports come out"))
        assertEquals(listOf("Zorbly"), marked("- Zorbly exports"))
        assertEquals(listOf("Zorbly"), marked("the mesh\n\nZorbly exports"))
        assertEquals(listOf("Zorbly"), marked("## Zorbly exports"))
        // A line wrapped inside a sentence goes on with it.
        assertEquals(emptyList(), marked("the mesh and\nZorbly exports"))
        assertEquals(emptyList(), marked("the (**Zorbly** exports)"))
    }

    @Test
    fun abbreviationsAreLeftAlone() {
        assertEquals(emptyList(), marked("the gltf and fbx in ms and px and sfx"))
    }

    @Test
    fun wordsTheSystemHasThePartsOfAreRight() {
        assertEquals(emptyList(), marked("the worktree and callback and smoothstep and playhead and texelpass"))
        assertEquals(emptyList(), marked("the unwelded and prefiltered and reparent"))
    }

    @Test
    fun typosAreStillCaught() {
        // A short word with a prefix, and short parts run together, are not taken as words.
        assertEquals(listOf("untill", "persue", "rendred", "teh", "recieve"), marked("untill persue rendred teh recieve"))
        // Two plain words run together, a short word under a prefix, the wrong plural, a kept e, a short stem's forms.
        assertEquals(listOf("everytime", "supercede", "meshs", "outlineing", "lated"), marked("the everytime supercede meshs outlineing lated"))
        // A heading's words are capitalised as a title's are, so each is checked.
        assertEquals(listOf("Renderng"), marked("## The Renderng Mesh"))
    }

    @Test
    fun theProjectsWordsAreRightAsTheyAreAndAsPluralsOnly() {
        val project = setOf("blockout", "begin", "notice")
        assertEquals(emptyList(), marked("the blockout and blockouts", project))
        assertEquals(listOf("begining", "noticable"), marked("the begining and noticable", project))
    }

    @Test
    fun theProjectsWordsAreItsNamesNotItsCommentsOrStrings() {
        val words = HashSet<String>()
        val code = """
            // recieve in a comment
            /* teh in a block */
            class SkinnedMeshRetargeter(val blend_space: Int) {
                val text = "seperate ${'$'}{format("untill")} ${'$'}{blockoutTool.size} wierd"
                val raw = ${"\"\"\""}definately${"\"\"\""}
                val c = 'x'
            }
        """.trimIndent()
        val names = HashSet<String>().also { ProjectWords.identifiers(code, it) }
        for (name in names) ProjectWords.parts(name, words)
        assertTrue(words.containsAll(listOf("skinned", "mesh", "retargeter", "blend", "space", "blockout", "tool", "format")), "$words")
        for (typo in listOf("recieve", "teh", "seperate", "untill", "wierd", "definately")) assertFalse(typo in words, "$typo is in a comment or string")
    }

    @Test
    fun `a template's code is read, however deep strings and templates nest`() {
        fun names(code: String) = HashSet<String>().also { ProjectWords.identifiers(code, it) }
        val quotes = "\"\"\""
        val code = "a = \"no \${b + \"no \${ { c } } no\" + d} no\" + e; ${quotes}no \" \${f} no$quotes g }} h \"no\n i \"no \\\${no} no\" j"
        assertEquals(setOf("a", "b", "c", "d", "e", "f", "g", "h", "i", "j"), names(code))
        assertEquals(setOf("a", "b"), names("a = " + "\"\${".repeat(100_000) + "b" + "}\"".repeat(100_000)))
        assertEquals(setOf("a"), names("a = \"\${"))
        assertEquals(setOf("a"), names("a = \"\\"))
    }
}
