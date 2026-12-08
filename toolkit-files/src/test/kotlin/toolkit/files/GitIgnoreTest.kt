package toolkit.files

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Git's ignore rules as git reads them (gitignore(5)), checked against `git check-ignore` where git is installed. */
class GitIgnoreTest {
    private val root = Files.createTempDirectory("moonshine-gitignore")
    private val home = Files.createDirectories(root.resolve("home"))
    private val tree = Files.createDirectories(root.resolve("tree"))

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    private fun write(path: String, text: String = ""): Path = tree.resolve(path).also { it.parent.createDirectories() }.also { it.writeText(text) }

    private fun rules(): GitIgnore = assertNotNull(GitIgnore.of(tree, home) { null })

    @Test
    fun noWorkTreeNoRules() {
        assertNull(GitIgnore.of(tree, home) { null })
    }

    @Test
    fun theRulesOfEveryLevelAsGitHasThem() {
        Files.createDirectories(tree.resolve(".git/info"))
        write(".gitignore", "# a comment\n*.log\n!keep.log\nbuild/\n/top.txt\ndocs/**/*.tmp\nout/**\n\\#hash\nspace\\ \nfoo/\n[abc]x.bin\n")
        write("sub/.gitignore", "*.txt\n!top.txt\n")
        write(".git/info/exclude", "local.cfg\n")
        Files.createDirectories(home.resolve(".config/git"))
        home.resolve(".config/git/ignore").writeText("*.swp\n")
        val files = listOf(
            "a.log", "keep.log", "sub/deep/b.log", "sub/keep.log",
            "build/x.kt", "src/build/y.kt", "build.txt",
            "top.txt", "sub/top.txt", "sub/other.txt", "sub/deep/c.txt",
            "docs/a/b/x.tmp", "docs/x.tmp", "x.tmp",
            "out/a/b.kt", "#hash", "space ", "foo", "bar/foo/z.kt",
            "ax.bin", "dx.bin", "local.cfg", "sub/local.cfg", "notes.swp", "Main.kt",
        ).filter { possible(it) }
        for (file in files) write(file)
        val rules = rules()
        val git = gitIgnored(files)
        for (file in files) {
            val expected = git?.contains(file) ?: EXPECTED.contains(file)
            assertEquals(expected, rules.ignored(tree.resolve(file)), file)
        }
        // What this test expects is what git says, where git is here to ask.
        if (git != null) assertEquals(EXPECTED.filter { possible(it) }.toSet(), git, "git check-ignore")
        assertTrue(rules.ignored(tree.resolve("build"), directory = true), "the directory itself")
        assertFalse(rules.ignored(tree.resolve("foo")), "a directory's pattern leaves a file of its name")
    }

    @Test
    fun aDirectoriesEntriesAreJudgedAsOneByOne() {
        Files.createDirectories(tree.resolve(".git/info"))
        write(".gitignore", "*.log\n!keep.log\nbuild/\n/top.txt\nout/**\n")
        write("sub/.gitignore", "*.txt\n!top.txt\n")
        write(".git/info/exclude", "local.cfg\n")
        for (file in listOf("a.log", "keep.log", "top.txt", "Main.kt", "local.cfg", "sub/top.txt", "sub/b.txt", "sub/deep/c.txt",
            "sub/deep/keep.log", "build/x.kt", "build/deep/y.kt", "out/a/b.kt", "src/build/y.kt")) write(file)
        val rules = rules()
        // Every directory of the tree, the top included, each entry asked of both, a directory as a directory.
        val directories = Files.walk(tree).use { paths -> paths.filter { Files.isDirectory(it) && !it.startsWith(tree.resolve(".git")) }.toList() }
        var asked = 0
        for (dir in directories) {
            val within = rules.within(dir)
            Files.list(dir).use { it.toList() }.forEach { entry ->
                val directory = Files.isDirectory(entry)
                assertEquals(rules.ignored(entry, directory), within.ignored(entry.fileName.toString(), directory), "$entry")
                asked++
            }
        }
        assertTrue(asked > 20)
        assertFalse(rules.within(tree.parent).ignored("anything", false), "outside the work tree")
    }

    @Test
    fun anIgnoreFileChangedIsReadAgain() {
        Files.createDirectories(tree.resolve(".git"))
        val ignore = write(".gitignore", "*.log\n")
        val file = write("a.log")
        val rules = rules()
        assertTrue(rules.ignored(file))
        ignore.writeText("*.tmp\n")
        Files.setLastModifiedTime(ignore, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5_000))
        assertFalse(rules.ignored(file))
    }

    @Test
    fun theExcludesFileTheConfigNames() {
        Files.createDirectories(tree.resolve(".git"))
        tree.resolve(".git/config").writeText("[core]\n\tbare = false\n[core]\n\texcludesFile = ~/my-ignore\n")
        home.resolve("my-ignore").writeText("*.bak\n")
        assertTrue(rules().ignored(write("a.bak")))
        assertFalse(rules().ignored(write("a.kt")))
    }

    @Test
    fun globs() {
        val glob = GitIgnore.Pattern.Companion::glob
        assertTrue(glob("*.kt", "Main.kt"))
        assertFalse(glob("*.kt", "Main.kts"))
        assertTrue(glob("a?c", "abc"))
        assertTrue(glob("[!a]x", "bx"))
        assertFalse(glob("[!a]x", "ax"))
        assertTrue(glob("[a-c]", "b"))
        assertTrue(glob("\\*", "*"))
        assertFalse(glob("\\*", "a"))
    }

    /** What git check-ignore says of [files] in the tree, or null where git cannot be run. */
    private fun gitIgnored(files: List<String>): Set<String>? = runCatching {
        val environment = mapOf("HOME" to home.toString(), "XDG_CONFIG_HOME" to home.resolve(".config").toString(), "GIT_CONFIG_NOSYSTEM" to "1")
        val init = ProcessBuilder("git", "init", "-q").directory(tree.toFile()).also { it.environment().putAll(environment) }.redirectErrorStream(true).start()
        if (init.waitFor() != 0) return null
        val check = ProcessBuilder(listOf("git", "check-ignore", "--no-index") + files).directory(tree.toFile())
            .also { it.environment().putAll(environment) }.redirectErrorStream(true).start()
        val out = check.inputStream.bufferedReader().readLines()
        check.waitFor()
        out.map { it.trim('"') }.toSet()
    }.getOrNull()

    /** Whether the system can name a file [path]: Windows names none ending in a space. */
    private fun possible(path: String): Boolean = !(System.getProperty("os.name").startsWith("Windows") && path.endsWith(' '))

    private companion object {
        val EXPECTED = setOf(
            "a.log", "sub/deep/b.log", "build/x.kt", "src/build/y.kt", "top.txt", "sub/other.txt", "sub/deep/c.txt",
            "docs/a/b/x.tmp", "docs/x.tmp", "out/a/b.kt", "#hash", "space ", "bar/foo/z.kt", "ax.bin",
            "local.cfg", "sub/local.cfg", "notes.swp",
        )
    }
}
