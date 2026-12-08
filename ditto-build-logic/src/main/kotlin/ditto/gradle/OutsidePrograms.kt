package ditto.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * A program starts another program on the person's screen (their code editor, their file manager, their
 * browser, a game just built) in one place alone, `toolkit.shell.Outside`, which does it only where a person is at
 * the program: so no test, check or capture ever puts another program's window in front of whoever uses the machine.
 * This finds every source file that starts a program or reaches the system's desktop ([OutsidePrograms.startsIn]) and
 * checks it against the repository's `outside-programs.txt`:
 *
 * - main code that does so is `Outside` itself, or is listed with what it runs, which shows no window
 *   (`quiet <file> <what it runs>`): a compiler, an archiver, the system's own settings;
 * - only a program's own `main` says a person is at it (`person <file>`), and no test ever does.
 *
 * The check fails on a start that is not listed, on a file listed that is gone or starts nothing any more, and on
 * anything but a listed `main` saying a person is there. So a new way out of the program comes through `Outside`, or
 * with a line saying why it shows nothing.
 */
@CacheableTask
abstract class OutsideProgramsCheck : DefaultTask() {
    /** Main sources, which may start a program only as [manifest] lists. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    /** Test sources, which never say a person is at the program. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val tests: ConfigurableFileCollection

    /** The repository's root, which paths in [manifest] and reports are relative to. */
    @get:Internal
    abstract val root: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val manifest: RegularFileProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val base = root.get().asFile
        fun read(files: ConfigurableFileCollection) = files.files.filter { it.isFile }.associate { it.relativeTo(base).invariantSeparatorsPath to it.readText() }
        // Each file's comments are blanked once, for every question asked of it.
        val main = read(sources).mapValues { OutsidePrograms.code(it.value) }
        val manifestFile = manifest.get().asFile
        val problems = OutsidePrograms.checkCode(main, read(tests).mapValues { OutsidePrograms.code(it.value) }, OutsidePrograms.parse(manifestFile.readLines()))
        report.get().asFile.writeText(
            buildString {
                appendLine("${main.count { OutsidePrograms.startsInCode(it.value).isNotEmpty() }} main source files start a program or reach the desktop.")
                problems.forEach { appendLine(it) }
            },
        )
        if (problems.isNotEmpty()) {
            throw GradleException(
                "Programs started outside toolkit.shell.Outside, against ${manifestFile.name}:\n" + problems.joinToString("\n") { "  $it" },
            )
        }
    }
}

/** What [OutsideProgramsCheck] reads and decides, apart from Gradle, for its tests. */
object OutsidePrograms {
    /**
     * The one place that starts a program for the person at the screen: `toolkit.shell.Outside`, on the JVM, and in a
     * native program with each system's file manager call it makes (FileManager.<system>.kt, Spawn.<system>.kt).
     */
    val OUTSIDE = Regex("""toolkit-shell/src/\w+Main/kotlin/toolkit/shell/(?:Outside|FileManager|Spawn)(?:\.\w+)?\.kt""")

    /** How Java and Kotlin start a program or hand a file or a link to the system's desktop, each by what it is called here. */
    private val starts: Map<String, Regex> = linkedMapOf(
        "ProcessBuilder" to Regex("""\bProcessBuilder\s*\("""),
        "Runtime.exec" to Regex("""\bgetRuntime\(\)\s*\.exec\b"""),
        "Desktop" to Regex("""\bDesktop\s*\.\s*getDesktop\b"""),
        // Kotlin/Native's: a POSIX program started, Windows' shell, macOS's workspace.
        "posix_spawn" to Regex("""\bposix_spawnp?\s*\("""),
        "ShellExecute" to Regex("""\bShellExecute(?:Ex)?[AW]?\s*\("""),
        "NSWorkspace" to Regex("""\bNSWorkspace\b"""),
    )

    /** Code saying a person is at the program: `Outside.forPerson = true`. */
    private val person = Regex("""\bforPerson\s*=\s*true\b""")

    /** [source] as the check reads it: with its comments blanked, as what they say starts nothing. */
    fun code(source: String): String = PlatformCode.withoutComments(source)

    /** How [source] starts programs or reaches the desktop, outside its comments; empty for code that does neither. */
    fun startsIn(source: String): Set<String> = startsInCode(code(source))

    /** [startsIn] for source already read as [code]. */
    internal fun startsInCode(code: String): Set<String> = starts.filterValues { it.containsMatchIn(code) }.keys

    /** Whether [source] says a person is at the program, outside its comments. */
    fun saysPerson(source: String): Boolean = saysPersonCode(code(source))

    /** [saysPerson] for source already read as [code]. */
    internal fun saysPersonCode(code: String): Boolean = person.containsMatchIn(code)

    /** [quiet]: each file that starts programs showing no window, with what it runs; [person]: the mains a person starts. */
    class Manifest(val quiet: Map<String, String>, val person: Set<String>)

    /** Reads `outside-programs.txt`: `quiet <file> <what it runs>`, `person <file>`, `#` comments. */
    fun parse(lines: List<String>): Manifest {
        val quiet = LinkedHashMap<String, String>()
        val person = LinkedHashSet<String>()
        lines.forEachIndexed { index, raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachIndexed
            val words = line.split(Regex("""\s+"""), limit = 3)
            when (words[0]) {
                "quiet" -> {
                    require(words.size == 3) { "line ${index + 1}: it is `quiet <file> <what it runs, which shows no window>`" }
                    require(quiet.put(words[1], words[2]) == null) { "line ${index + 1}: ${words[1]} is listed twice" }
                }
                "person" -> {
                    require(words.size == 2) { "line ${index + 1}: it is `person <file>`" }
                    require(person.add(words[1])) { "line ${index + 1}: ${words[1]} is listed twice" }
                }
                else -> throw IllegalArgumentException("line ${index + 1}: lines are `quiet`, `person` or `#` comments")
            }
        }
        return Manifest(quiet, person)
    }

    /**
     * What is wrong with the [main] and [tests] sources, each by its path, against [manifest]: one line a problem, none
     * when every start is `Outside`'s or listed, every listing still holds, and only the listed mains say a person is there.
     */
    fun check(main: Map<String, String>, tests: Map<String, String>, manifest: Manifest): List<String> =
        checkCode(main.mapValues { code(it.value) }, tests.mapValues { code(it.value) }, manifest)

    /** [check] for sources already read as [code]. */
    internal fun checkCode(main: Map<String, String>, tests: Map<String, String>, manifest: Manifest): List<String> {
        val problems = ArrayList<String>()
        for ((path, source) in main) {
            val found = startsInCode(source)
            if (found.isNotEmpty() && !OUTSIDE.matches(path) && path !in manifest.quiet) {
                problems += "$path starts a program (${found.joinToString()}): through toolkit.shell.Outside where a person is to see it, else listed `quiet` with what it runs"
            }
            if (saysPersonCode(source) && path !in manifest.person) problems += "$path says a person is at the program: only a program's own main does, listed `person`"
        }
        for ((path, source) in tests) {
            if (saysPersonCode(source)) problems += "$path says a person is at the program: a test never does, so nothing it runs starts a program on the screen"
        }
        for (path in manifest.quiet.keys) {
            val source = main[path]
            if (source == null) problems += "quiet $path is gone" else if (startsInCode(source).isEmpty()) problems += "quiet $path starts nothing any more: it is taken off the list"
        }
        for (path in manifest.person) {
            val source = main[path]
            if (source == null) problems += "person $path is gone" else if (!saysPersonCode(source)) problems += "person $path no longer says a person is at it: it is taken off the list"
        }
        return problems
    }
}
