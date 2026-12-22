package toolkit.shell

import toolkit.files.Install
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * A program of the toolkit's own that a JVM program carries in its classes, for each system, and starts beside itself
 * (toolkit-keeper, toolkit-web): a system starts one only from a file, so it is written out once for each version of it,
 * into the install's cache ([Install.cache]).
 */
object PackedProgram {
    /**
     * The file of [name] for this system, kept at `[directory]/<system>/` in [loader]'s classes, with each of [beside]
     * (a library it loads) next to it where the classes hold it for this system; null where they hold no [name] for it.
     */
    fun file(loader: ClassLoader, directory: String, name: String, beside: List<String> = emptyList()): Path? {
        val os = System.getProperty("os.name").orEmpty()
        val arch = when (System.getProperty("os.arch").lowercase()) {
            "amd64", "x86_64" -> "x86_64"
            "aarch64", "arm64" -> "aarch64"
            else -> return null
        }
        val windows = os.startsWith("Windows")
        val system = (if (windows) "windows-" else if (os.startsWith("Mac")) "macos-" else "linux-") + arch
        fun read(file: String): ByteArray? = loader.getResourceAsStream("$directory/$system/$file")?.use { it.readBytes() }
        val program = if (windows) "$name.exe" else name
        val files = listOf(program to (read(program) ?: return null)) + beside.mapNotNull { other -> read(other)?.let { other to it } }
        val digest = MessageDigest.getInstance("SHA-256")
        for ((_, bytes) in files) digest.update(bytes)
        val into = Install.cache(name).resolve(digest.digest().take(8).joinToString("") { "%02x".format(it) })
        // The program last: one that is there has all it loads beside it.
        for ((file, bytes) in files.asReversed()) write(into.resolve(file), bytes)
        return into.resolve(program)
    }

    /** [bytes] at [file], unless it holds them already: whole or not at all, so a run starting meanwhile never starts half. */
    private fun write(file: Path, bytes: ByteArray) {
        if (Files.isRegularFile(file) && Files.size(file) == bytes.size.toLong()) return
        Files.createDirectories(file.parent)
        val partial = Files.createTempFile(file.parent, file.fileName.toString(), ".partial")
        try {
            Files.write(partial, bytes)
            partial.toFile().setExecutable(true)
            Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(partial)
        }
    }
}
