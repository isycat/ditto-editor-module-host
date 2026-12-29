package ditto.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

/**
 * Builds a Rust crate's shared library for [platform], the host's unless set, into
 * [output]/`<resourcePath>/<platform>/<library file>`, so it rides in the module's jar and loads from the class path, as
 * [ZigLibrary] does for C. Windows' is built from any other system with Rust's MinGW target, linked by MinGW-w64's
 * linker (`x86_64-w64-mingw32-gcc`, Cargo's own choice for it), which the machine must have. Linux' is linked, and the C its
 * crates bring compiled, by the pinned Zig against glibc 2.28, as [ZigLibrary]'s is: linked by the machine's own compiler
 * it asked for the machine's glibc, and one made on a new system loaded on no older one (EDITOR-35). The crate's
 * `rust-toolchain.toml` pins the Rust it builds with, which rustup installs on first use, and its `Cargo.lock` the
 * crates (`--locked`); Cargo's own builds stay in [targetDirectory].
 */
@CacheableTask
abstract class CargoLibrary : DefaultTask() {
    /** The crate: its `Cargo.toml`, `Cargo.lock`, `rust-toolchain.toml` and sources. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val crate: DirectoryProperty

    /** The crate's library name (`[lib] name`), as `ditto_ide`. */
    @get:Input
    abstract val crateLibrary: Property<String>

    /** The library's base name in the jar: `ditto-ide` makes ditto-ide.dll or libditto-ide.so. */
    @get:Input
    abstract val library: Property<String>

    /** Where in the class path it goes, as `ditto/ide/native`. */
    @get:Input
    abstract val resourcePath: Property<String>

    /** The platform it is built for, as the native directories name it: `windows-x86_64`. */
    @get:Input
    abstract val platform: Property<String>

    /** The Zig that links Linux' library ([linuxLinker]). */
    @get:Input
    val zigVersion: String = ZigToolchain.VERSION

    init {
        platform.convention(ZigToolchain.platform())
        gradleUserHome.convention(project.objects.directoryProperty().fileValue(project.gradle.gradleUserHomeDir))
    }

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Internal
    abstract val targetDirectory: DirectoryProperty

    /** Where the pinned Zig is kept: this build's Gradle user home unless set. */
    @get:Internal
    abstract val gradleUserHome: DirectoryProperty

    @TaskAction
    fun build() {
        val platform = this.platform.get()
        val host = platform == ZigToolchain.platform()
        // Another system's by its Rust target, and Linux' too, so that what runs in the build itself (build scripts, macros) is
        // linked as ever; any other host's as Cargo builds by default.
        val linux = host && platform.startsWith("linux")
        val target = if (linux) "${platform.substringAfter('-')}-unknown-linux-gnu" else if (host) null else RUST_TARGETS[platform] ?: error("${library.get()} is built for ${RUST_TARGETS.keys.joinToString()} from another system, not $platform")
        val command = listOf(cargo(), "build", "--release", "--locked", "--lib", "--target-dir", targetDirectory.get().asFile.absolutePath) +
            (target?.let { listOf("--target", it) } ?: emptyList())
        val process = ProcessBuilder(command).directory(crate.get().asFile).redirectErrorStream(true).also {
            // The crate's rust-toolchain.toml says which Rust, not a toolchain the environment names.
            it.environment().remove("RUSTUP_TOOLCHAIN")
            if (linux) it.environment().putAll(linuxLinker(target!!, "${platform.substringAfter('-')}-linux-gnu.$OLDEST_GLIBC"))
        }.start()
        val log = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "cargo build failed:\n$log" }
        val (built, file) = when {
            platform.startsWith("windows") -> "${crateLibrary.get()}.dll" to "${library.get()}.dll"
            platform.startsWith("macos") -> "lib${crateLibrary.get()}.dylib" to "lib${library.get()}.dylib"
            else -> "lib${crateLibrary.get()}.so" to "lib${library.get()}.so"
        }
        val dir = output.get().asFile.resolve("${resourcePath.get()}/$platform").apply { deleteRecursively(); mkdirs() }
        targetDirectory.get().asFile.resolve("${target?.let { "$it/" } ?: ""}release/$built").copyTo(File(dir, file))
    }

    /**
     * What has Cargo link [target]'s library, and its crates compile their C, with the pinned Zig against [system]'s glibc:
     * Cargo takes one program with no arguments of its own, so each of Zig's tools is a script here.
     */
    private fun linuxLinker(target: String, system: String): Map<String, String> {
        val userHome = gradleUserHome.get().asFile
        val zig = ZigToolchain.zig(userHome).absolutePath
        fun tool(name: String, arguments: String): String {
            val script = targetDirectory.get().asFile.resolve("zig/$name")
            script.parentFile.mkdirs()
            script.writeText("#!/bin/sh\nexec '$zig' $arguments \"$@\"\n")
            check(script.setExecutable(true)) { "$script cannot be made a program" }
            return script.absolutePath
        }
        val compiler = tool("cc", "cc -target $system")
        val variables = target.replace('-', '_')
        return mapOf(
            "CARGO_TARGET_${variables.uppercase()}_LINKER" to compiler,
            "CC_$variables" to compiler,
            "CXX_$variables" to tool("c++", "c++ -target $system"),
            "AR_$variables" to tool("ar", "ar"),
            // Zig names the target itself, in words of its own: the cc crate's, which wants Rust's, is left out.
            "CRATE_CC_NO_DEFAULTS" to "1",
            "CFLAGS_$variables" to "-O2 -fPIC -fno-sanitize=all",
            "CXXFLAGS_$variables" to "-O2 -fPIC -fno-sanitize=all",
            "ZIG_LOCAL_CACHE_DIR" to targetDirectory.get().asFile.resolve("zig/cache").absolutePath,
            "ZIG_GLOBAL_CACHE_DIR" to userHome.resolve("caches/ditto/zig-cache/${ZigToolchain.VERSION}").absolutePath,
        )
    }

    /**
     * Cargo through rustup, which honours the crate's pinned toolchain: `CARGO`, else rustup's own, else the path's.
     * Without rustup, the build says where to get it.
     */
    private fun cargo(): String {
        System.getenv("CARGO")?.let { return it }
        val exe = if (ZigToolchain.platform().startsWith("windows")) "cargo.exe" else "cargo"
        val home = System.getenv("CARGO_HOME")?.let(::File) ?: File(System.getProperty("user.home"), ".cargo")
        home.resolve("bin/$exe").takeIf { it.isFile }?.let { return it.absolutePath }
        System.getenv("PATH").orEmpty().split(File.pathSeparator).map { File(it, exe) }.firstOrNull { it.isFile }?.let { return it.absolutePath }
        error("building ${library.get()} needs Rust through rustup (https://rustup.rs); the crate's rust-toolchain.toml names the version")
    }
}

/** The Rust targets [CargoLibrary] builds other systems' libraries with, by the native directories' names for the platforms. */
private val RUST_TARGETS = mapOf("windows-x86_64" to "x86_64-pc-windows-gnu")

/** Every Linux distribution of the last six years runs it: what [ZigLibrary] builds for too. */
internal const val OLDEST_GLIBC = "2.28"
