package ditto.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.util.zip.ZipFile

/**
 * `third-party/third-party.txt`: what a program ships that others made, each line a kind (`lib` or `file`), the file
 * names or repository paths it covers, what it is, its licences, where it comes from and its licence texts.
 */
class ThirdPartyRegistry(val allowed: Set<String>, val entries: List<Entry>) {
    class Entry(val kind: String, val globs: List<String>, val what: String, val licences: List<String>, val from: String, val texts: List<String>, val line: Int) {
        private val patterns = globs.map(::pattern)
        fun matches(name: String) = patterns.any { it.matches(name) }

        /** The projects a `file` line's files are in, by their directories. */
        val projects: Set<String> get() = globs.map { it.substringBefore('/') }.toSet()
    }

    /** The `lib` line that covers a library named [name]: a jar, a Kotlin library, a native library or a WebAssembly module. */
    fun lib(name: String): Entry? = entries.firstOrNull { it.kind == "lib" && it.matches(name) }

    /** What is wrong with the registry itself: a licence outside `allow`, a licence text missing. */
    fun problems(textRoot: (Entry) -> File): List<String> = entries.flatMap { entry ->
        entry.licences.filter { it !in allowed }.map { "line ${entry.line}: licence $it is not among those allowed" } +
            entry.texts.filterNot { textRoot(entry).resolve(it).isFile }.map { "line ${entry.line}: no licence text $it" }
    }

    companion object {
        /** The file names of the libraries a program ships, which `lib` lines name. */
        val LIBRARY = Regex(".+\\.(jar|klib|so|dylib|dll|wasm)")

        /** A pattern of the registry: `*` is any run of characters, `**` any run across directories, nothing else special. */
        fun pattern(glob: String): Regex = Regex(glob.split("**").joinToString(".*") { part -> part.split("*").joinToString("[^/]*") { Regex.escape(it) } })

        fun read(file: File): ThirdPartyRegistry {
            var allowed = emptySet<String>()
            val entries = ArrayList<Entry>()
            file.readLines().forEachIndexed { index, raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
                val fields = line.split("|").map { it.trim() }
                fun words(i: Int) = fields.getOrElse(i) { "" }.split(" ").filter { it.isNotEmpty() }
                when (fields[0]) {
                    "allow" -> allowed = words(1).toSet()
                    "lib", "file" -> {
                        if (fields.size != 6) throw GradleException("${file.name}:${index + 1}: a ${fields[0]} line has six fields, this one ${fields.size}")
                        entries += Entry(fields[0], words(1), fields[2], words(3), fields[4], words(5), index + 1)
                    }
                    "doubt" -> {
                        if (fields.size != 3) throw GradleException("${file.name}:${index + 1}: a doubt line has three fields, this one ${fields.size}")
                        entries += Entry("doubt", words(1), fields[2], emptyList(), "", emptyList(), index + 1)
                    }
                    else -> throw GradleException("${file.name}:${index + 1}: no kind ${fields[0]}")
                }
            }
            return ThirdPartyRegistry(allowed, entries)
        }
    }
}

/**
 * Writes THIRD-PARTY-NOTICES.txt for the libraries a program ships ([libraries]: jars, the Kotlin libraries a native or
 * web program is built from, native libraries and WebAssembly modules, given as files or directories): for each that is not
 * its maker's own ([own], the names of this build's projects and of the maker's libraries it takes), what made it and on what terms from [registry], the
 * licence texts named there in full, and every NOTICE file the jars carry, as the Apache licence asks of a copy. A
 * library no `lib` line matches and no project names fails the task, so nothing ships whose terms are not known. Native
 * libraries inside the maker's own jars are listed where a `lib` line names them, as what they are built from comes from
 * elsewhere. [files] are the `file` lines of the projects the program ships, by name: those repository files travel
 * inside the maker's own jars.
 */
@CacheableTask
abstract class ThirdPartyNotices : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val libraries: ConfigurableFileCollection

    /**
     * Programs the program ships beside its libraries and starts (dittoCODE's rust-analyzer), each covered by a `lib` line
     * that names its file, as a library is.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val programs: ConfigurableFileCollection

    /** What the program is built from that ships as no file: Kotlin/Native's standard library, compiled into the program. */
    @get:Input
    abstract val builtIn: SetProperty<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val registry: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val licences: DirectoryProperty

    /** The repository, which `file` lines' texts are named from. */
    @get:Internal
    abstract val root: DirectoryProperty

    /** The names of the maker's own projects and libraries (`ditto-ide`, `editor-module-api`, `toolkit-ui`, ...). */
    @get:Input
    abstract val own: SetProperty<String>

    /**
     * Of [own], the maker's libraries from outside this build (the editor-module host and its toolkit), whose jars carry
     * the notices of others' files they hold (`META-INF/NOTICE-<module>.txt`, [ModuleNotices]), which are passed on.
     */
    @get:Input
    abstract val ownLibraries: SetProperty<String>

    /** Directories of the repository the program carries beside its libraries (the editor's `examples`), whose `file` lines it lists too. */
    @get:Input
    abstract val alsoShips: SetProperty<String>

    init {
        builtIn.convention(emptySet())
        alsoShips.convention(emptySet())
    }

    /** The program the notices are for, as their first line names it (`dittoCODE`). */
    @get:Input
    abstract val product: Property<String>

    /** The licence the registry names the maker's own files by (`isycat`), which are no one else's and noticed nowhere. */
    @get:Input
    abstract val ownLicence: Property<String>

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun write() {
        val registry = ThirdPartyRegistry.read(registry.get().asFile)
        val licences = licences.get().asFile
        val root = root.get().asFile
        val problems = registry.problems { if (it.kind == "lib") licences else root }.toMutableList()
        val shipped = libraries.files.flatMap { if (it.isDirectory) it.walkTopDown().filter(File::isFile).toList() else listOf(it) }
            .filter { ThirdPartyRegistry.LIBRARY.matches(it.name) }.distinctBy { it.name }.sortedBy { it.name }
        // The maker's projects the program ships, and of those the ones it ships as Kotlin libraries alone (a native or web
        // program), whose JVM-only files it does not carry.
        val ownNames = HashSet<String>()
        val ownJarNames = HashSet<String>()
        val used = LinkedHashMap<ThirdPartyRegistry.Entry, MutableList<String>>()
        fun use(name: String, entry: ThirdPartyRegistry.Entry) = used.getOrPut(entry) { ArrayList() }.add(name)
        val ownJars = ArrayList<File>()
        for (library in shipped) {
            val entry = registry.lib(library.name)
            val project = owner(library.name)
            when {
                entry != null -> use(library.name, entry)
                project != null -> {
                    ownNames += project
                    if (library.name.endsWith(".jar")) { ownJarNames += project; ownJars += library }
                }
                else -> problems += "${library.name} is no project of this build's and no lib line of ${this.registry.get().asFile.name} covers it"
            }
        }
        for (program in programs.files.sortedBy { it.name }) {
            registry.lib(program.name)?.let { use(program.name, it) } ?: run { problems += "${program.name} is shipped as a program and no lib line covers it" }
        }
        for (jar in ownJars) for (native in nativesIn(jar)) registry.lib(native.substringAfterLast('/'))?.let { use("${jar.name}!/$native", it) }
        for (name in builtIn.get().sorted()) registry.lib(name)?.let { use(name, it) } ?: run { problems += "$name is built in and no lib line covers it" }
        fun ships(line: ThirdPartyRegistry.Entry) = line.projects.any { project ->
            project in ownJarNames || project in alsoShips.get() || project in ownNames && line.globs.none { "/src/jvmMain/" in it || "/src/main/" in it }
        }
        // Files recorded as the maker's own (made for it, kept in the registry so the check knows them) are no one else's.
        val files = registry.entries.filter { it.kind == "file" && ships(it) && it.licences != listOf(ownLicence.get()) && it.globs.none { glob -> "/src/test" in glob || "Test/" in glob } }
        if (problems.isNotEmpty()) throw GradleException("Third-party notices cannot be written:\n" + problems.joinToString("\n") { "  $it" })

        val notices = shipped.filter { it.name.endsWith(".jar") && (it !in ownJars || owner(it.name) in ownLibraries.get()) }.flatMap { jar -> noticesIn(jar).map { (path, text) -> "${jar.name}!/$path" to text } }
        // Each text once, though a `lib` line names it from the licences and a `file` line from the repository.
        val texts = LinkedHashMap<File, String>()
        for (entry in used.keys) for (text in entry.texts) texts.putIfAbsent(licences.resolve(text).canonicalFile, text)
        for (entry in files) for (text in entry.texts) texts.putIfAbsent(root.resolve(text).canonicalFile, text)
        val rule = "-".repeat(100)
        output.get().asFile.writeText(buildString {
            append("Third-party software in this program\n\n")
            append("${product.get()} is built on the work of others, listed here with the terms it is used under. The licence texts follow\n")
            append("the list, then the NOTICE files the libraries carry.\n\n")
            for ((entry, names) in used) {
                append("$rule\n${entry.what}\n  Licence: ${entry.licences.joinToString(", ")}\n  From: ${entry.from}\n  Texts: ${entry.texts.joinToString(", ")}\n  Files: ${names.joinToString(", ")}\n")
            }
            for (entry in files) {
                append("$rule\n${entry.what}\n  Licence: ${entry.licences.joinToString(", ")}\n  From: ${entry.from}\n  Texts: ${entry.texts.joinToString(", ")}\n")
            }
            for ((file, name) in texts) append("\n$rule\n$name\n$rule\n\n${file.readText().trimEnd()}\n")
            for ((name, text) in notices) append("\n$rule\n$name\n$rule\n\n${text.trimEnd()}\n")
        })
    }

    /**
     * The project of this build a library named [name] is: `toolkit-ui-0.1.0.jar` and
     * `toolkit-text-linuxX64Main-0.1.0.klib` are toolkit-ui's and toolkit-text's.
     */
    private fun owner(name: String): String? {
        val stem = name.substringBeforeLast('.')
        return own.get().filter { stem == it || stem.startsWith("$it-") }.maxByOrNull { it.length }
    }

    /** The native libraries and WebAssembly modules inside [jar], by their paths there. */
    private fun nativesIn(jar: File): List<String> = ZipFile(jar).use { zip ->
        zip.entries().asSequence().filter { !it.isDirectory && !it.name.endsWith(".jar") && ThirdPartyRegistry.LIBRARY.matches(it.name.substringAfterLast('/')) }.map { it.name }.toList()
    }

    /** The NOTICE files in [jar], which carry what the Apache licence asks to be passed on. */
    private fun noticesIn(jar: File): List<Pair<String, String>> = ZipFile(jar).use { zip ->
        zip.entries().asSequence().filter { !it.isDirectory && it.name.substringAfterLast('/').uppercase().startsWith("NOTICE") }
            .map { it.name to zip.getInputStream(it).readBytes().decodeToString() }.toList()
    }
}

/**
 * Every file this repository holds from elsewhere is covered by a `file` line of the registry, with its licence beside
 * it: what [kinds] matches (fonts, grammars, themes, word lists, vendored code, others' test cases, recordings) and no
 * line covers fails, as does a line that covers nothing or names a licence or text it should not.
 */
@CacheableTask
abstract class ThirdPartyFilesCheck : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val files: ConfigurableFileCollection

    @get:Internal
    abstract val root: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val registry: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val licences: DirectoryProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val root = root.get().asFile
        val registry = ThirdPartyRegistry.read(registry.get().asFile)
        val problems = registry.problems { if (it.kind == "lib") licences.get().asFile else root }.toMutableList()
        val paths = files.files.map { it.relativeTo(root).invariantSeparatorsPath }.sorted()
        val lines = registry.entries.filter { it.kind != "lib" }
        val uncovered = paths.filter { path -> KINDS.any { it.matches(path) } && lines.none { it.matches(path) } }
        problems += uncovered.map { "$it is of a kind taken from elsewhere and no file line covers it" }
        problems += lines.filter { line -> paths.none(line::matches) }.map { "line ${it.line} (${it.what}) covers no file" }
        val doubts = registry.entries.filter { it.kind == "doubt" }
        report.get().asFile.writeText(
            paths.filter { path -> lines.any { it.matches(path) } }.joinToString("\n", postfix = "\n") +
                doubts.joinToString("") { doubt -> "\nNot recorded: ${doubt.what}\n" + paths.filter(doubt::matches).joinToString("") { "  $it\n" } },
        )
        for (doubt in doubts) logger.warn("third-party: ${doubt.what}")
        if (problems.isNotEmpty()) throw GradleException("third-party/third-party.txt does not cover what the repository holds:\n" + problems.joinToString("\n") { "  $it" })
    }

    companion object {
        /** The kinds of file a repository takes from elsewhere rather than writes, as Gradle's file patterns. */
        val ANT_KINDS = listOf(
            "**/*.ttf", "**/*.otf", "**/*.woff", "**/*.woff2",
            "**/resources/**/grammars/**", "**/resources/**/vscode-themes/**", "**/resources/**/schemes/**", "**/resources/**/textmate/**",
            "**/vendor/**", "**/fidelityfx/**", "**/resources/conformance/**",
            "**/*.ogg", "**/*.flac", "**/*.wav", "**/*.mp3",
        )

        /** [ANT_KINDS] as the registry's patterns, `**` across directories at the front matching from the root too. */
        val KINDS = ANT_KINDS.map { ThirdPartyRegistry.pattern(it.removePrefix("**/")) }.map { Regex("(.*/)?" + it.pattern) }
    }
}

/**
 * The notice a module's jar carries of the files others made that it holds, as the registry's `file` lines under the
 * module's directory list them: what each is, its licence, where it comes from, and its licence texts. A program taking
 * the module from outside its own build passes it on ([ThirdPartyNotices.ownLibraries]). Writes nothing where the module
 * holds none.
 */
@CacheableTask
abstract class ModuleNotices : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val registry: RegularFileProperty

    /** The repository, which the `file` lines' paths and texts are relative to. */
    @get:Internal
    abstract val root: DirectoryProperty

    /** The texts the module's lines name, as inputs. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val texts: ConfigurableFileCollection

    @get:Input
    abstract val module: Property<String>

    /** The directory written: `META-INF/NOTICE-<module>.txt` in it, where the module holds others' files. */
    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun write() {
        val registry = ThirdPartyRegistry.read(registry.get().asFile)
        val root = root.get().asFile
        val out = output.get().asFile.apply { deleteRecursively() }
        val lines = registry.entries.filter { it.kind == "file" && module.get() in it.projects && it.globs.none { glob -> "/src/test" in glob || "Test/" in glob } }
        if (lines.isEmpty()) return
        val rule = "-".repeat(100)
        File(out, "META-INF/NOTICE-${module.get()}.txt").apply { parentFile.mkdirs() }.writeText(buildString {
            append("${module.get()} holds files others made, listed here with the terms it uses them under, then their licence texts.\n")
            for (entry in lines) append("$rule\n${entry.what}\n  Licence: ${entry.licences.joinToString(", ")}\n  From: ${entry.from}\n  Texts: ${entry.texts.joinToString(", ")}\n")
            for (text in lines.flatMap { it.texts }.distinct()) append("\n$rule\n$text\n$rule\n\n${root.resolve(text).readText().trimEnd()}\n")
        })
    }
}
