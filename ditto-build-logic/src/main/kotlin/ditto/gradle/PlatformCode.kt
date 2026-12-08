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
import org.gradle.api.file.FileType
import org.gradle.work.ChangeType
import org.gradle.work.Incremental
import org.gradle.work.InputChanges
import java.io.File

/**
 * The modules run on Windows, Linux and macOS alike, so code that calls one system's own APIs (Win32, WGL, X11, EGL,
 * Cocoa, Metal, a system library by name) has a counterpart for each of the others. This finds every source file that
 * calls such APIs ([PlatformCode.platformsOf]) and checks it against the repository's `platform-code.txt`:
 *
 * - a file that covers all three systems itself (branching on the platform) needs nothing;
 * - a file whose plain Java or Kotlin serves some systems, which calls no API of theirs to be seen, says so
 *   (`covers <seam or file> <system> ...`, with a comment on how), once it has been run on them;
 * - files that each implement one thing for some systems are named together as a seam (`seam <name> = <file> ...`),
 *   which covers all three between them;
 * - what still lacks a system is listed as a gap (`gap <seam or file> <system> ...`), exactly the systems it lacks;
 * - code that serves a system but has never yet run on it, where no machine of it was at hand, is listed as untested
 *   (`untested <seam or file> <system> ...`) until it has run there: a counterpart written for it, or plain Java or
 *   Kotlin that would serve it as it serves the others. The list of what a first run on that system must check.
 *
 * The check fails on platform code that is in no seam and covers too few systems with no gap listed, on a gap that
 * names other systems than those missing (one filled in since is taken off the list), and on a seam or gap naming a file
 * that is gone. So nothing single-platform comes in unannounced, and the gaps only shrink.
 */
@CacheableTask
abstract class PlatformCodeCheck : DefaultTask() {
    /** The sources to look through, main code only: tests may be about one system. Of them, source code alone is read ([PlatformCode.isSource]). */
    @get:Incremental
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    /** The repository's root, which paths in [manifest] and reports are relative to. */
    @get:Internal
    abstract val root: DirectoryProperty

    /** Read whole on every run; incremental only so that a change to it rescans no source. */
    @get:Incremental
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val manifest: RegularFileProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    /**
     * What the last run found, a line a file that calls some system's APIs (`<path>\t<system>,<system>`): a run reads
     * again only the sources changed since it. Matching every marker over every source takes seconds of the fast build.
     */
    @get:OutputFile
    abstract val found: RegularFileProperty

    @TaskAction
    fun check(changes: InputChanges) {
        val base = root.get().asFile
        val foundFile = found.get().asFile
        val found = HashMap<String, Set<String>>()
        val toScan: List<File>
        if (changes.isIncremental && foundFile.isFile) {
            foundFile.forEachLine { line -> line.split('\t').let { found[it[0]] = it[1].split(',').toSet() } }
            val changed = changes.getFileChanges(sources).filter { it.fileType == FileType.FILE }
            changed.forEach { found.remove(it.file.relativeTo(base).invariantSeparatorsPath) }
            toScan = changed.filter { it.changeType != ChangeType.REMOVED }.map { it.file }
        } else {
            toScan = sources.files.filter { it.isFile }
        }
        // Each file on its own: the cores share them.
        toScan.parallelStream()
            .map { file -> file.relativeTo(base).invariantSeparatorsPath.let { it to PlatformCode.platformsOf(it, if (PlatformCode.isSource(it)) file.readText() else "") } }
            .filter { it.second.isNotEmpty() }
            .toList()
            .forEach { (path, systems) -> found[path] = systems }
        foundFile.writeText(found.entries.sortedBy { it.key }.joinToString("") { "${it.key}\t${it.value.sorted().joinToString(",")}\n" })
        val manifestFile = manifest.get().asFile
        val parsed = PlatformCode.parse(manifestFile.readLines())
        val problems = PlatformCode.check(found, parsed, exists = { base.resolve(it).isFile })
        report.get().asFile.writeText(
            buildString {
                appendLine("${found.size} files call a system's own APIs; ${parsed.gaps.size} known gaps in ${manifestFile.name}.")
                problems.forEach { appendLine(it) }
            },
        )
        if (problems.isNotEmpty()) {
            throw GradleException(
                "Platform code without a counterpart for every system (Windows, Linux, macOS), against ${manifestFile.name}:\n" +
                    problems.joinToString("\n") { "  $it" },
            )
        }
    }
}

/** What [PlatformCodeCheck] reads and decides, apart from Gradle, for its tests. */
object PlatformCode {
    const val WINDOWS = "windows"
    const val LINUX = "linux"
    const val MACOS = "macos"
    val ALL = setOf(WINDOWS, LINUX, MACOS)

    /**
     * Calls into each system's own APIs, as Kotlin (LWJGL, JNA) and C/Zig/Rust sources make them, and the Vulkan
     * extensions of one system that code built on its own bindings names as Vulkan does.
     */
    private val markers: Map<String, Regex> = mapOf(
        WINDOWS to Regex(
            """org\.lwjgl\.system\.windows|org\.lwjgl\.opengl\.WGL|JAWTWin32|KHRWin32Surface|ExternalMemoryWin32|ExternalSemaphoreWin32|""" +
                """MemoryObjectWin32|SemaphoreWin32|OPAQUE_WIN32|com\.sun\.jna\.platform\.win32|""" +
                """"(?:kernel32|user32|dwmapi|shell32|ole32|advapi32|gdi32|ntdll|psapi|dbghelp|shcore|winmm)"|<windows\.h>|\b_WIN32\b|\bD3D1[12]|"DIRECT3D"|""" +
                """\bplatform\.windows\.|"VK_KHR_(?:win32_surface|external_memory_win32|external_semaphore_win32)"""",
        ),
        LINUX to Regex(
            """org\.lwjgl\.system\.linux|toolkit\.lwjgl\.Xlib\b|org\.lwjgl\.egl|JAWTX11|KHRXlibSurface|KHRXcbSurface|KHRWaylandSurface|ExternalMemoryFd|""" +
                """ExternalSemaphoreFd|MemoryObjectFD|SemaphoreFD|OPAQUE_FD|"lib(?:X11|Xi|Xfixes|EGL|xcb|wayland-client)\.so|__linux__|<X11/|<elf\.h>|<gnu/|<linux/|\bSYS_gettid\b|""" +
                """\bplatform\.linux\.|"VK_KHR_(?:xlib_surface|xcb_surface|wayland_surface|external_memory_fd|external_semaphore_fd)"""",
        ),
        MACOS to Regex(
            """org\.lwjgl\.system\.macosx|JAWTMacOSX|JAWTSurfaceLayers|KHRMetalSurface|EXTMetalSurface|MVKMacosSurface|CAMetalLayer|""" +
                """IOSurface|objc_msgSend|ObjCRuntime|__APPLE__|<Cocoa/|<Metal/|<CoreFoundation/|makeMetal|""" +
                """\bplatform\.(?:darwin|osx|Foundation|AppKit|CoreFoundation|CoreGraphics|Metal|QuartzCore|IOSurface)\.|""" +
                """"VK_(?:EXT_metal_objects|EXT_metal_surface|MVK_macos_surface)"""",
        ),
    )

    /**
     * POSIX calls, which Linux and macOS share: C headers, and Kotlin/Native's posix calls that Windows lacks. Its POSIX
     * threads are not among them: Kotlin/Native's mingw posix has them too (winpthreads).
     */
    private val posix = Regex(
        """<unistd\.h>|<pthread\.h>|<signal\.h>|\bsigaction\b|<dlfcn\.h>|<sys/mman\.h>|\bclock_gettime\b|""" +
            """\bplatform\.posix\.(?:dlopen|dlsym|dlerror|dlclose|readlink|realpath|mmap)\b""",
    )

    /** Kotlin/Native source sets of one system's targets: what is in them builds for that system alone, whatever it calls. */
    private val sourceSets = mapOf(
        WINDOWS to Regex("""(?:^|/)src/mingw\w*Main/"""),
        LINUX to Regex("""(?:^|/)src/linux\w*Main/"""),
        MACOS to Regex("""(?:^|/)src/(?:macos|apple)\w*Main/"""),
    )

    /**
     * Kotlin/Native source sets of the systems after the desktops (Android, iOS): what is in them builds for a phone or
     * tablet alone, whose POSIX calls are its own, and is none of the desktops' parity.
     */
    private val mobileSourceSets = Regex("""(?:^|/)src/(?:androidNative|ios|tvos|watchos)\w*Main/""")

    /** Extensions of the source code calls are made in: fonts, pictures and data call no system. */
    private val sourceExtensions = setOf("kt", "kts", "java", "c", "h", "cc", "cpp", "hpp", "m", "mm", "rs", "zig", "swift", "rc")

    /** Whether the file at [path] is source code, which [platformsOf] reads; anything else calls nothing. */
    fun isSource(path: String): Boolean = path.substringAfterLast('/').substringAfterLast('.', "") in sourceExtensions

    /**
     * The desktops [source], at [path] in the repository, is for: its source set's system, none for a mobile system's
     * source set, else those whose APIs it calls.
     */
    fun platformsOf(path: String, source: String): Set<String> {
        if (mobileSourceSets.containsMatchIn(path)) return emptySet()
        return sourceSets.filterValues { it.containsMatchIn(path) }.keys.ifEmpty { platformsOf(source) }
    }

    /** The systems whose own APIs [source] calls, outside its comments; empty for code that calls none. */
    fun platformsOf(source: String): Set<String> {
        val code = withoutComments(source)
        val found = markers.filterValues { it.containsMatchIn(code) }.keys.toMutableSet()
        // POSIX serves macOS too only in code that calls nothing of Linux's own beside it: POSIX beside <elf.h> or
        // X11 is Linux's code.
        if (posix.containsMatchIn(code)) found += if (LINUX in found && MACOS !in found) setOf(LINUX) else setOf(LINUX, MACOS)
        return found
    }

    /** [source] with its block and line comments blanked: what they say of a system is not a call to it. */
    internal fun withoutComments(source: String): String =
        source.replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("""(?m)(^|[^:"])//.*$"""), "$1")

    class Manifest(
        val seams: Map<String, List<String>>,
        val gaps: Map<String, Set<String>>,
        val covers: Map<String, Set<String>> = emptyMap(),
        val untested: Map<String, Set<String>> = emptyMap(),
    )

    /** Reads `platform-code.txt`: `seam <name> = <file> ...`, `covers`/`gap`/`untested <seam or file> <system> ...`, `#` comments. */
    fun parse(lines: List<String>): Manifest {
        val seams = LinkedHashMap<String, List<String>>()
        val gaps = LinkedHashMap<String, Set<String>>()
        val covers = LinkedHashMap<String, Set<String>>()
        val untested = LinkedHashMap<String, Set<String>>()
        lines.forEachIndexed { index, raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachIndexed
            val words = line.split(Regex("""\s+"""))
            when (words[0]) {
                "seam" -> {
                    require(words.size >= 4 && words[2] == "=") { "line ${index + 1}: a seam is `seam <name> = <file> <file> ...`" }
                    require(words[1] !in seams) { "line ${index + 1}: seam ${words[1]} is named twice" }
                    seams[words[1]] = words.drop(3)
                }
                "gap", "covers", "untested" -> {
                    require(words.size >= 3) { "line ${index + 1}: it is `${words[0]} <seam or file> <system> ...`" }
                    val systems = words.drop(2).toSet()
                    require(systems.all { it in ALL }) { "line ${index + 1}: systems are $ALL" }
                    val into = when (words[0]) {
                        "gap" -> gaps
                        "covers" -> covers
                        else -> untested
                    }
                    require(words[1] !in into) { "line ${index + 1}: ${words[0]} ${words[1]} is listed twice" }
                    into[words[1]] = systems
                }
                else -> throw IllegalArgumentException("line ${index + 1}: lines are `seam`, `covers`, `gap`, `untested` or `#` comments")
            }
        }
        return Manifest(seams, gaps, covers, untested)
    }

    /**
     * What is wrong with [found] (each file calling some system's APIs, by path, with those systems) against [manifest]:
     * one line a problem, none when every unit, a seam or a file in none, covers every system or lists exactly the gap.
     */
    fun check(found: Map<String, Set<String>>, manifest: Manifest, exists: (String) -> Boolean): List<String> {
        val problems = ArrayList<String>()
        val inSeam = HashMap<String, String>()
        for ((name, files) in manifest.seams) for (file in files) {
            if (!exists(file)) problems += "seam $name names $file, which is gone"
            inSeam.put(file, name)?.let { problems += "$file is in seams $it and $name" }
        }
        // Each unit and the systems it covers: every seam, and every file calling a system's APIs in none.
        val units = LinkedHashMap<String, Set<String>>()
        for ((name, files) in manifest.seams) units[name] = files.flatMap { found[it].orEmpty() }.toSet()
        for ((file, systems) in found) if (file !in inSeam) units[file] = systems
        for ((unit, calls) in units) {
            val covered = calls + manifest.covers[unit].orEmpty() + manifest.untested[unit].orEmpty()
            val missing = ALL - covered
            val listed = manifest.gaps[unit].orEmpty()
            when {
                missing.isEmpty() && listed.isNotEmpty() -> problems += "$unit covers every system now: take `gap $unit` off the list"
                missing.isNotEmpty() && listed.isEmpty() -> problems += "$unit calls ${covered.sorted()} APIs only: add its ${missing.sorted()} counterparts (a seam), not a new gap"
                missing != listed -> problems += "$unit lacks ${missing.sorted()}, but its gap lists ${listed.sorted()}"
            }
        }
        for (unit in manifest.covers.keys) if (unit !in units) problems += "covers $unit names nothing that calls a system's own APIs"
        for ((unit, systems) in manifest.untested) {
            if (unit !in units) problems += "untested $unit names nothing that calls a system's own APIs"
            manifest.covers[unit].orEmpty().intersect(systems).takeIf { it.isNotEmpty() }?.let { problems += "$unit is listed both covering and untested on ${it.sorted()}" }
        }
        for (gap in manifest.gaps.keys) if (gap !in units) problems += if (exists(gap)) "$gap calls no system's own APIs: take `gap $gap` off the list" else "gap $gap names nothing that exists"
        return problems
    }
}
