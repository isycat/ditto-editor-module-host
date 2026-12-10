package toolkit.libraries

import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * The file of one of the toolkit's or the program's own native libraries (crash handler, audio, render, IDE), each kept at
 * `<its package's directory>/native/<platform>/<file>` in its jar. A JVM loads a library only from a file, and none is ever
 * written to the system's temporary directory or the person's hidden directories:
 *
 * - A packaged app, player or export names its app directory in [DIRECTORY], where packaging put its libraries: they load
 *   from there and nowhere else.
 * - Where the class path holds the library as a file (a module's resources directory), it loads from there.
 * - Where it is only in a jar (a game project's own Gradle build, or its IDE's run, from the project's directory), it is
 *   copied once into that directory's `build/native-libraries`, named by its digest: inside the project, seen, and
 *   removed with the build. A run that is in no Gradle project's directory fails, saying so.
 */
actual object NativeLibraries {
    /** The system property naming the directory a packaged app's libraries are in (its launcher sets it to `$APPDIR`). */
    const val DIRECTORY = "toolkit.libraries"

    /** Where a game project's build keeps the libraries copied out of jars, under the project's directory. */
    const val BUILD_DIRECTORY = "build/native-libraries"

    /**
     * The file of [name] (as `System.mapLibraryName` names it) in [directory] (`toolkit/crash/native`), with each of
     * [beside] (its debug symbols) next to it where the build carries them; null where this build carries no [name]
     * for the platform (a dedicated server ships none).
     */
    fun file(owner: Class<*>, directory: String, name: String, beside: List<String> = emptyList()): Path? =
        file(owner.classLoader, directory, name, beside, System.getProperty(DIRECTORY)?.let(Path::of), Path.of(System.getProperty("user.dir")))

    internal fun file(loader: ClassLoader, directory: String, name: String, beside: List<String>, app: Path?, working: Path): Path? {
        val file = System.mapLibraryName(name)
        if (app != null) return app.resolve(file).takeIf { Files.isRegularFile(it) }
        val resources = "$directory/${platform()}"
        val url = loader.getResource("$resources/$file") ?: return null
        if (url.protocol == "file") return Path.of(url.toURI())
        check(Files.isRegularFile(working.resolve("build.gradle.kts")) || Files.isRegularFile(working.resolve("build.gradle")) ||
            Files.isRegularFile(working.resolve("settings.gradle.kts")) || Files.isRegularFile(working.resolve("settings.gradle"))) {
            "$file is only in a jar ($url) and this run is in no Gradle project's directory ($working): it is copied into a project's $BUILD_DIRECTORY and nowhere else"
        }
        val bytes = read(url)
        val into = Files.createDirectories(working.resolve(BUILD_DIRECTORY).resolve(digest(bytes)))
        for (other in beside) loader.getResource("$resources/$other")?.let { write(into.resolve(other), read(it)) }
        return write(into.resolve(file), bytes)
    }

    actual fun platform(): String {
        val os = System.getProperty("os.name").lowercase()
        val arch = when (val a = System.getProperty("os.arch").lowercase()) {
            "amd64", "x86_64" -> "x86_64"
            "aarch64", "arm64" -> "aarch64"
            else -> a
        }
        return when {
            os.startsWith("windows") -> "windows-$arch"
            os.startsWith("mac") -> "macos-$arch"
            else -> "linux-$arch"
        }
    }

    actual fun fileName(name: String): String = System.mapLibraryName(name)

    private fun read(url: URL): ByteArray = url.openStream().use { it.readBytes() }

    private fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(16)

    /** [bytes] at [target], unless it holds them already: whole or not at all, so a run starting meanwhile never loads half. */
    private fun write(target: Path, bytes: ByteArray): Path {
        if (Files.isRegularFile(target) && Files.size(target) == bytes.size.toLong()) return target
        val partial = Files.createTempFile(target.parent, target.fileName.toString(), ".partial")
        try {
            Files.write(partial, bytes)
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(partial)
        }
        return target
    }
}
