package ditto.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import java.io.File

/**
 * Brings [ZigLibrary] to a module whose code is partly C, built with the pinned [ZigToolchain], and [CargoLibrary] to one
 * partly Rust; and Compose's native desktop variants ([ComposeNativeVariants]) to its dependencies, with Skia's Windows
 * DLL beside its Windows programs ([SkiaWindowsRuntime]) and the Linux desktop's libraries to its Linux ones
 * ([LinuxLibraries]); and only as many Kotlin/Native links at once as the heap holds ([NativeLinks]).
 */
class NativePlugin : Plugin<Project> {
    override fun apply(project: Project) {
        ComposeNativeVariants.apply(project)
        SkiaWindowsRuntime.apply(project)
        LinuxLibraries.apply(project)
        NativeLinks.apply(project)
    }
}

/**
 * Compiles C sources into a shared library for [platform], the host's unless set, with the pinned Zig, into
 * [output]/`<resourcePath>/<platform>/<library file>`, so the library rides in the module's jar and loads from the
 * class path. Zig's own builds of the C library are cached once per machine; this task's objects stay in the build.
 */
@CacheableTask
abstract class ZigLibrary : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    /** Headers and other files the sources include, from their directories. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val includes: ConfigurableFileCollection

    /** The library's base name: `audio` makes audio.dll or libaudio.so. */
    @get:Input
    abstract val library: Property<String>

    /** Where in the class path it goes, as `com/example/audio/native`. */
    @get:Input
    abstract val resourcePath: Property<String>

    @get:Input
    abstract val flags: ListProperty<String>

    /**
     * Whether the library's debug symbols ride beside it (on Windows its .pdb), so a stack walked in the process names
     * its functions: for the crash handler, whose report reads its own frames.
     */
    @get:Input
    abstract val debugSymbols: Property<Boolean>

    /** The platform it is built for, as the native directories name it (`windows-x86_64`): the host's unless set. */
    @get:Input
    abstract val platform: Property<String>

    init {
        debugSymbols.convention(false)
        platform.convention(ZigToolchain.platform())
    }

    @get:Input
    val zigVersion: String = ZigToolchain.VERSION

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Internal
    abstract val gradleUserHome: DirectoryProperty

    @TaskAction
    fun compile() {
        val zig = ZigToolchain.zig(gradleUserHome.get().asFile)
        val platform = platform.get()
        val (target, file, system) = when {
            platform.startsWith("windows") -> Triple("x86_64-windows-gnu", "${library.get()}.dll", emptyList())
            platform.startsWith("macos") -> Triple(if (platform.endsWith("aarch64")) "aarch64-macos" else "x86_64-macos", "lib${library.get()}.dylib", emptyList())
            // glibc 2.28: every Linux distribution of the last six years runs it.
            else -> Triple("${platform.substringAfter('-')}-linux-gnu.2.28", "lib${library.get()}.so", listOf("-lm", "-lpthread", "-ldl"))
        }
        val directory = output.get().asFile.resolve("${resourcePath.get()}/$platform").apply { deleteRecursively(); mkdirs() }
        val includeDirs = includes.files.map { if (it.isDirectory) it else it.parentFile }.distinct()
        val command = listOf(zig.absolutePath, "cc", "-target", target, "-shared", "-O3", "-fno-math-errno", ZigToolchain.STRICT_FLOATS, "-std=c11", "-fvisibility=hidden", "-fno-sanitize=all") +
            flags.get() + includeDirs.map { "-I${it.absolutePath}" } + sources.files.map { it.absolutePath } + system +
            listOf("-o", File(directory, file).absolutePath)
        val local = temporaryDir.resolve("zig-cache")
        val global = gradleUserHome.get().asFile.resolve("caches/ditto/zig-cache/${ZigToolchain.VERSION}")
        val process = ProcessBuilder(command).redirectErrorStream(true).also {
            it.environment()["ZIG_LOCAL_CACHE_DIR"] = local.absolutePath
            it.environment()["ZIG_GLOBAL_CACHE_DIR"] = global.absolutePath
        }.start()
        val log = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "zig cc failed:\n$log" }
        // Only the library ships, with its debug symbols where asked: Windows import libraries stay out of the jar.
        val symbols = file.substringBeforeLast('.') + ".pdb"
        directory.listFiles()?.filter { it.name != file && !(debugSymbols.get() && it.name == symbols) }?.forEach { it.delete() }
        local.deleteRecursively()
    }
}

/**
 * The platforms a program exports for: a program that exports for other systems carries its native libraries for each
 * ([PLAYER_NATIVES]), to put in what it exports.
 */
val PLAYER_PLATFORMS = listOf("windows-x86_64", "linux-x86_64", "macos-aarch64", "macos-x86_64")

/** The configuration a native module offers its libraries for every platform games export for in ([playerNatives]). */
const val PLAYER_NATIVES = "playerNatives"

/**
 * Offers [library], a module's native library for the host, as the module's [PLAYER_NATIVES]: directories of resources as its
 * jar holds them (`<resourcePath>/<platform>/<file>`), for the host and for every other platform games export for, each
 * as [library] is configured and [configure] then sets for its platform: every build, an install's too, so an export for
 * any system never lacks one. Zig compiles each in seconds, and only when its sources change.
 */
fun Project.playerNatives(library: TaskProvider<ZigLibrary>, configure: ZigLibrary.(platform: String) -> Unit = {}) {
    val offered = configurations.create(PLAYER_NATIVES) {
        isCanBeConsumed = true
        isCanBeResolved = false
    }
    artifacts.add(offered.name, library.flatMap { it.output })
    val host = ZigToolchain.platform()
    for (platform in PLAYER_PLATFORMS.filter { it != host }) {
        val name = platform.split('-', '_').joinToString("") { it.replaceFirstChar(Char::uppercase) }
        val made = tasks.register("${library.name}$name", ZigLibrary::class.java) {
            val from = library.get()
            description = "${from.description} For $platform."
            sources.from(from.sources)
            includes.from(from.includes)
            this.library.set(from.library)
            resourcePath.set(from.resourcePath)
            flags.set(from.flags)
            debugSymbols.set(from.debugSymbols)
            gradleUserHome.set(from.gradleUserHome)
            this.platform.set(platform)
            output.set(layout.buildDirectory.dir("native-$platform"))
            configure(platform)
        }
        artifacts.add(offered.name, made.flatMap { it.output })
    }
}

/** A WebAssembly page, in bytes. */
private const val WASM_PAGE = 65536

/**
 * The pages a shared-memory web library starts with and may grow to: 16 MiB, and 2 GiB. The page that makes the memory
 * (the library's `.mjs`) asks for these, and for 1 GiB where a browser cannot reserve 2.
 */
val SHARED_MEMORY_PAGES = 512..32768

/**
 * Compiles C sources into a WebAssembly module for the browser with the pinned Zig, into [output]/`<module>.wasm`: the
 * same C a PC runs, for a web page to instantiate. WASI's libc gives it malloc, maths and a clock, so the one system
 * call it makes is the clock's, which the page supplies. Built the same on every host: the browser is the platform.
 */
@CacheableTask
abstract class ZigWebLibrary : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    /** Headers and other files the sources include, from their directories. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val includes: ConfigurableFileCollection

    /** The module's base name: `audio` makes audio.wasm. */
    @get:Input
    abstract val module: Property<String>

    /** The functions the page calls, besides the memory: those the C marks for export, and malloc and free. */
    @get:Input
    abstract val exports: ListProperty<String>

    @get:Input
    abstract val flags: ListProperty<String>

    /**
     * Built for memory shared between threads: the page and an AudioWorklet each instantiate it over one imported
     * [WebAssembly.Memory][SHARED_MEMORY_PAGES], as a PC's game thread and audio thread share the mixer. It exports what
     * a second instance needs to run on its own stack and thread-local storage. Only a cross-origin isolated page can
     * make such memory.
     */
    @get:Input
    abstract val shared: Property<Boolean>

    @get:Input
    val zigVersion: String = ZigToolchain.VERSION

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Internal
    abstract val gradleUserHome: DirectoryProperty

    init {
        shared.convention(false)
    }

    @TaskAction
    fun compile() {
        val zig = ZigToolchain.zig(gradleUserHome.get().asFile)
        val directory = output.get().asFile.apply { deleteRecursively(); mkdirs() }
        val includeDirs = includes.files.map { if (it.isDirectory) it else it.parentFile }.distinct()
        // Fixed-width SIMD, which every browser has run since 2023 (Chrome 91, Firefox 89, Safari 16.4): the mixer's
        // resampler and loops run four lanes at once.
        val cpu = if (shared.get()) "-mcpu=generic+atomics+bulk_memory+simd128" else "-mcpu=generic+simd128"
        val threads = if (!shared.get()) emptyList() else listOf("-pthread",
            "-Wl,--shared-memory", "-Wl,--import-memory",
            "-Wl,--initial-memory=${SHARED_MEMORY_PAGES.first.toLong() * WASM_PAGE}", "-Wl,--max-memory=${SHARED_MEMORY_PAGES.last.toLong() * WASM_PAGE}") +
            listOf("__stack_pointer", "__wasm_init_tls", "__tls_size", "__tls_align").map { "-Wl,--export=$it" }
        // A reactor: no main, its functions called by the page after _initialize. Stripped: names stay in the exports.
        val command = listOf(zig.absolutePath, "cc", "-target", "wasm32-wasi", "-mexec-model=reactor", "-O3", "-fno-math-errno", ZigToolchain.STRICT_FLOATS, "-std=c11",
            "-fvisibility=hidden", "-fno-sanitize=all", "-s", cpu) + threads +
            flags.get() + includeDirs.map { "-I${it.absolutePath}" } + sources.files.map { it.absolutePath } +
            // What the C marks for export (default visibility), and the extras named.
            listOf("-Wl,--export-dynamic") + exports.get().map { "-Wl,--export=$it" } + listOf("-o", File(directory, "${module.get()}.wasm").absolutePath)
        val local = temporaryDir.resolve("zig-cache")
        val global = gradleUserHome.get().asFile.resolve("caches/ditto/zig-cache/${ZigToolchain.VERSION}")
        val process = ProcessBuilder(command).redirectErrorStream(true).also {
            it.environment()["ZIG_LOCAL_CACHE_DIR"] = local.absolutePath
            it.environment()["ZIG_GLOBAL_CACHE_DIR"] = global.absolutePath
        }.start()
        val log = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "zig cc failed:\n$log" }
        local.deleteRecursively()
    }
}

/**
 * Compiles C sources into a Windows program with the pinned Zig, into [output]/`<resourcePath>/windows-x86_64/<program>.exe`,
 * so the program rides in the module's jar for the tools to write out. Zig compiles it on every host, so a Windows app
 * is written as one program on any machine.
 * [gui] makes it a windowed program, which opens no console.
 */
@CacheableTask
abstract class ZigWindowsProgram : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    /** Directories of others' headers the sources include, whose own warnings are theirs. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val includes: ConfigurableFileCollection

    @get:Input
    abstract val program: Property<String>

    @get:Input
    abstract val resourcePath: Property<String>

    @get:Input
    abstract val flags: ListProperty<String>

    /** The Windows libraries it links with, as `kernel32`. */
    @get:Input
    abstract val libraries: ListProperty<String>

    @get:Input
    abstract val gui: Property<Boolean>

    @get:Input
    val zigVersion: String = ZigToolchain.VERSION

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Internal
    abstract val gradleUserHome: DirectoryProperty

    @TaskAction
    fun compile() {
        val directory = output.get().asFile.resolve("${resourcePath.get()}/windows-x86_64").apply { deleteRecursively(); mkdirs() }
        val zig = ZigToolchain.zig(gradleUserHome.get().asFile)
        val file = "${program.get()}.exe"
        val subsystem = if (gui.get()) listOf("-Wl,--subsystem,windows", "-municode") else listOf("-municode")
        val command = listOf(zig.absolutePath, "cc", "-target", "x86_64-windows-gnu", "-O2", ZigToolchain.STRICT_FLOATS, "-std=c11", "-fno-sanitize=all") +
            flags.get() + subsystem + includes.files.flatMap { listOf("-isystem", it.absolutePath) } + sources.files.map { it.absolutePath } + libraries.get().map { "-l$it" } +
            listOf("-o", File(directory, file).absolutePath)
        val local = temporaryDir.resolve("zig-cache")
        val global = gradleUserHome.get().asFile.resolve("caches/ditto/zig-cache/${ZigToolchain.VERSION}")
        val process = ProcessBuilder(command).redirectErrorStream(true).also {
            it.environment()["ZIG_LOCAL_CACHE_DIR"] = local.absolutePath
            it.environment()["ZIG_GLOBAL_CACHE_DIR"] = global.absolutePath
        }.start()
        val log = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "zig cc failed:\n$log" }
        directory.listFiles()?.filter { it.name != file }?.forEach { it.delete() }
        local.deleteRecursively()
    }
}

/**
 * Compiles C sources into a Linux program with the pinned Zig, into [output]/`<resourcePath>/linux-<arch>/<program>`,
 * against glibc 2.28, which every Linux distribution of the last six years runs, so the program rides in the module's
 * jar for the tools to write out. For the host only where [platform] is not set: on other hosts it then makes nothing.
 */
abstract class ZigLinuxProgram : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val program: Property<String>

    @get:Input
    abstract val resourcePath: Property<String>

    @get:Input
    abstract val flags: ListProperty<String>

    /** The libraries it links with, as `pthread`. */
    @get:Input
    abstract val libraries: ListProperty<String>

    @get:Input
    val zigVersion: String = ZigToolchain.VERSION

    /** The platform it is built for (`linux-x86_64`): the host's unless set, and nothing made where that is not Linux. */
    @get:Input
    abstract val platform: Property<String>

    init {
        platform.convention(ZigToolchain.platform())
    }

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Internal
    abstract val gradleUserHome: DirectoryProperty

    @TaskAction
    fun compile() {
        output.get().asFile.resolve(resourcePath.get()).listFiles()?.filter { it.name.startsWith("linux-") }?.forEach { it.deleteRecursively() }
        val platform = platform.get()
        if (!platform.startsWith("linux")) return
        val directory = output.get().asFile.resolve("${resourcePath.get()}/$platform").apply { mkdirs() }
        val zig = ZigToolchain.zig(gradleUserHome.get().asFile)
        val target = "${platform.substringAfter('-')}-linux-gnu.2.28"
        val command = listOf(zig.absolutePath, "cc", "-target", target, "-O2", ZigToolchain.STRICT_FLOATS, "-std=c11", "-fno-sanitize=all") +
            flags.get() + sources.files.map { it.absolutePath } + libraries.get().map { "-l$it" } +
            listOf("-o", File(directory, program.get()).absolutePath)
        val local = temporaryDir.resolve("zig-cache")
        val global = gradleUserHome.get().asFile.resolve("caches/ditto/zig-cache/${ZigToolchain.VERSION}")
        val process = ProcessBuilder(command).redirectErrorStream(true).also {
            it.environment()["ZIG_LOCAL_CACHE_DIR"] = local.absolutePath
            it.environment()["ZIG_GLOBAL_CACHE_DIR"] = global.absolutePath
        }.start()
        val log = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "zig cc failed:\n$log" }
        directory.listFiles()?.filter { it.name != program.get() }?.forEach { it.delete() }
        local.deleteRecursively()
    }
}

/**
 * Compiles C sources into a macOS program with the pinned Zig, into [output]/`<resourcePath>/macos-<arch>/<program>`,
 * against Zig's own copy of macOS's C headers and system library stubs, so it builds on any machine and rides in the
 * module's jar for the tools to put in place. For the host only where [platform] is not set: on other hosts it then
 * makes nothing.
 */
abstract class ZigMacProgram : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val program: Property<String>

    @get:Input
    abstract val resourcePath: Property<String>

    @get:Input
    abstract val flags: ListProperty<String>

    @get:Input
    val zigVersion: String = ZigToolchain.VERSION

    /** The platform it is built for (`macos-aarch64`): the host's unless set, and nothing made where that is not macOS. */
    @get:Input
    abstract val platform: Property<String>

    init {
        platform.convention(ZigToolchain.platform())
    }

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Internal
    abstract val gradleUserHome: DirectoryProperty

    @TaskAction
    fun compile() {
        output.get().asFile.resolve(resourcePath.get()).listFiles()?.filter { it.name.startsWith("macos-") }?.forEach { it.deleteRecursively() }
        val platform = platform.get()
        if (!platform.startsWith("macos")) return
        val directory = output.get().asFile.resolve("${resourcePath.get()}/$platform").apply { mkdirs() }
        val zig = ZigToolchain.zig(gradleUserHome.get().asFile)
        val target = if (platform.endsWith("aarch64")) "aarch64-macos" else "x86_64-macos"
        val command = listOf(zig.absolutePath, "cc", "-target", target, "-O2", ZigToolchain.STRICT_FLOATS, "-std=c11", "-fno-sanitize=all") +
            flags.get() + sources.files.map { it.absolutePath } + listOf("-o", File(directory, program.get()).absolutePath)
        val local = temporaryDir.resolve("zig-cache")
        val global = gradleUserHome.get().asFile.resolve("caches/ditto/zig-cache/${ZigToolchain.VERSION}")
        val process = ProcessBuilder(command).redirectErrorStream(true).also {
            it.environment()["ZIG_LOCAL_CACHE_DIR"] = local.absolutePath
            it.environment()["ZIG_GLOBAL_CACHE_DIR"] = global.absolutePath
        }.start()
        val log = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "zig cc failed:\n$log" }
        directory.listFiles()?.filter { it.name != program.get() }?.forEach { it.delete() }
        local.deleteRecursively()
    }
}

/**
 * Compiles C or C++ sources into a shared library for one desktop, [target], from any machine with the pinned Zig,
 * into [output]/<library file>: what a native program carries beside itself for each system it ships on. Only the
 * functions whose names start with [exports] leave the library, and C++'s own runtime is linked in, so the library
 * needs only the system's C library. (On macOS the linker still exports libc++'s weak operators new and delete; like
 * the system's, they allocate with malloc, so the process's other C++ is unaffected.)
 */
@CacheableTask
abstract class ZigTargetLibrary : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    /** Headers the sources include: a directory as it is, or a file from its own directory. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val includes: ConfigurableFileCollection

    /** The library's base name: `vma` makes vma.dll, libvma.so or libvma.dylib. */
    @get:Input
    abstract val library: Property<String>

    /** The Kotlin/Native target it is for (ditto.gradle.NativeTargets). */
    @get:Input
    abstract val target: Property<String>

    /** The prefixes of the exported functions' names, as `vma`. */
    @get:Input
    abstract val exports: ListProperty<String>

    @get:Input
    abstract val flags: ListProperty<String>

    @get:Input
    val zigVersion: String = ZigToolchain.VERSION

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Internal
    abstract val gradleUserHome: DirectoryProperty

    @TaskAction
    fun compile() {
        val zig = ZigToolchain.zig(gradleUserHome.get().asFile)
        val name = library.get()
        val directory = output.get().asFile.apply { deleteRecursively(); mkdirs() }
        val work = temporaryDir.apply { deleteRecursively(); mkdirs() }
        // Windows exports what the sources mark __declspec(dllexport); the others are told which names leave.
        val versionScript = { work.resolve("exports.map").apply { writeText("{ global: ${exports.get().joinToString(" ") { "$it*;" }} local: *; };\n") } }
        // Android's C library, from the NDK's sysroot, where the target is Android's.
        val android = AndroidNdk.TRIPLES[target.get()]
        val (zigTarget, file, linking) = when (target.get()) {
            "mingwX64" -> Triple("x86_64-windows-gnu", "$name.dll", emptyList())
            // glibc 2.28: every Linux distribution of the last six years runs it.
            "linuxX64" -> Triple("x86_64-linux-gnu.2.28", "lib$name.so", listOf("-Wl,--version-script,${versionScript()}", "-Wl,-soname,lib$name.so"))
            // Named as found beside the program, not by where it was built.
            "macosArm64" -> Triple("aarch64-macos", "lib$name.dylib", listOf("-Wl,-exported_symbols_list,${work.resolve("exports.txt").apply { writeText(exports.get().joinToString("") { "_$it*\n" }) }}",
                "-Wl,-install_name,@rpath/lib$name.dylib"))
            // Android 10 on; segments on 16 KB pages, which devices with 16 KB pages need. libc++, where the sources are
            // C++, is linked in, so no libc++_shared.so ships beside it. Every symbol it takes from the system is found
            // in Android 10's libraries as it links, so none is missing where it loads.
            "androidNativeArm64", "androidNativeX64" -> Triple("$android.${AndroidNdk.API}", "lib$name.so",
                listOf("-Wl,--version-script,${versionScript()}", "-Wl,-soname,lib$name.so", "-Wl,-z,max-page-size=16384", "-Wl,--no-undefined"))
            else -> throw org.gradle.api.GradleException("no library for ${target.get()}")
        }
        val cplusplus = sources.files.any { it.extension in setOf("cpp", "cc") }
        val includeDirs = includes.files.map { if (it.isDirectory) it else it.parentFile }.distinct()
        val command = listOf(zig.absolutePath, if (cplusplus) "c++" else "cc", "-target", zigTarget, "-shared", "-O2", "-s", ZigToolchain.STRICT_FLOATS,
            if (cplusplus) "-std=c++17" else "-std=c11", "-fvisibility=hidden", "-fno-sanitize=all") +
            (if (cplusplus) listOf("-fno-exceptions", "-fno-rtti") else emptyList()) +
            flags.get() + includeDirs.map { "-I${it.absolutePath}" } + sources.files.map { it.absolutePath } + linking +
            listOf("-o", File(directory, file).absolutePath)
        val local = work.resolve("zig-cache")
        val global = gradleUserHome.get().asFile.resolve("caches/ditto/zig-cache/${ZigToolchain.VERSION}")
        val libc = android?.let { AndroidNdk.libcFile(gradleUserHome.get().asFile, it, work.resolve("libc.txt")) }
        val process = ProcessBuilder(command).redirectErrorStream(true).also {
            it.environment()["ZIG_LOCAL_CACHE_DIR"] = local.absolutePath
            it.environment()["ZIG_GLOBAL_CACHE_DIR"] = global.absolutePath
            if (libc != null) it.environment()["ZIG_LIBC"] = libc.absolutePath
        }.start()
        val log = process.inputStream.bufferedReader().readText()
        if (process.waitFor() != 0) throw org.gradle.api.GradleException("zig could not build $file for ${target.get()}:\n$log")
        // Only the library ships: Windows' import library and debug symbols stay out.
        directory.listFiles()?.filter { it.name != file }?.forEach { it.delete() }
        local.deleteRecursively()
        if (android != null) AndroidNdk.checkLibrary(File(directory, file), flags.get().filter { it.startsWith("-l") }.mapTo(HashSet()) { "lib${it.removePrefix("-l")}.so" })
    }
}
