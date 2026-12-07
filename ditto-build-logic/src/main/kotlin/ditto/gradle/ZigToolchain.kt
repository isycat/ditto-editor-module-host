package ditto.gradle

import java.io.File
import java.net.URI
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * The pinned Zig, moonshine's C compiler for its native libraries (it cross-compiles for every PC platform from any
 * of them), downloaded once per machine into the Gradle user home and verified by SHA-256; and the pinned C sources
 * native code builds on.
 *
 * Bumping Zig means changing [VERSION] and every digest together; the old version is removed on first use of a new
 * one, so the cache never holds more than one Zig.
 */
object ZigToolchain {
    const val VERSION = "0.16.0"

    /**
     * Every C build's floating point: a * b + c stays two roundings, never fused into one. Clang fuses them by default
     * wherever the processor has a fused multiply-add (every ARM64 machine: an Apple Silicon Mac's mixer had 451), so
     * the same C gave different last bits on a Mac, a PC and in a browser. Unfused, it is the same to the bit on all.
     */
    const val STRICT_FLOATS = "-ffp-contract=off"

    private class Release(val asset: String, val sha256: String)

    private val releases = mapOf(
        "windows-x86_64" to Release("zig-x86_64-windows-$VERSION.zip", "68659eb5f1e4eb1437a722f1dd889c5a322c9954607f5edcf337bc3684a75a7e"),
        "linux-x86_64" to Release("zig-x86_64-linux-$VERSION.tar.xz", "70e49664a74374b48b51e6f3fdfbf437f6395d42509050588bd49abe52ba3d00"),
        "linux-aarch64" to Release("zig-aarch64-linux-$VERSION.tar.xz", "ea4b09bfb22ec6f6c6ceac57ab63efb6b46e17ab08d21f69f3a48b38e1534f17"),
        "macos-aarch64" to Release("zig-aarch64-macos-$VERSION.tar.xz", "b23d70deaa879b5c2d486ed3316f7eaa53e84acf6fc9cc747de152450d401489"),
        "macos-x86_64" to Release("zig-x86_64-macos-$VERSION.tar.xz", "0387557ed1877bc6a2e1802c8391953baddba76081876301c522f52977b52ba7"),
    )

    /**
     * Returns the `zig` executable, installing it under [gradleUserHome] if needed. Safe across concurrent builds (the
     * file lock) and tasks (synchronized: a JVM may hold one lock on a file, so two tasks locking it at once fail).
     */
    @Synchronized
    fun zig(gradleUserHome: File): File {
        val platform = platform()
        val release = releases[platform] ?: error("no pinned Zig release for $platform")
        val root = File(gradleUserHome, "caches/moonshine/zig")
        val home = File(root, "$VERSION/$platform")
        val exe = File(home, if (platform.startsWith("windows")) "zig.exe" else "zig")
        if (exe.isFile) return exe
        root.mkdirs()
        FileChannel.open(File(root, ".lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
            channel.lock().use {
                if (exe.isFile) return exe
                root.listFiles { f -> f.isDirectory && f.name != VERSION }?.forEach { it.deleteRecursively() }
                install(release, home)
            }
        }
        check(exe.isFile) { "Zig $VERSION installed without ${exe.name}" }
        if (!platform.startsWith("windows")) exe.setExecutable(true)
        return exe
    }

    /** A pinned source file, by URL and SHA-256, cached under [gradleUserHome]: what native code vendors without copying it in. */
    fun source(gradleUserHome: File, url: String, sha256: String): File {
        val file = File(gradleUserHome, "caches/moonshine/sources/$sha256/${url.substringAfterLast('/')}")
        if (file.isFile) return file
        file.parentFile.mkdirs()
        val partial = File.createTempFile("source-", ".partial", file.parentFile)
        try {
            URI(url).toURL().openStream().use { input -> Files.copy(input, partial.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            val digest = sha256(partial)
            check(digest == sha256) { "$url has SHA-256 $digest, expected $sha256" }
            Files.move(partial.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            partial.delete()
        }
        return file
    }

    private fun install(release: Release, home: File) =
        PinnedArchive.install("Zig", "https://ziglang.org/download/$VERSION/${release.asset}", release.sha256, home)

    private fun sha256(file: File): String = PinnedArchive.sha256(file)

    /** The host, as `windows-x86_64`. */
    fun platform(): String {
        val os = System.getProperty("os.name").lowercase()
        val arch = when (val a = System.getProperty("os.arch").lowercase()) {
            "amd64", "x86_64" -> "x86_64"
            "aarch64", "arm64" -> "aarch64"
            else -> a
        }
        val family = when {
            os.startsWith("windows") -> "windows"
            os.startsWith("mac") -> "macos"
            else -> "linux"
        }
        return "$family-$arch"
    }
}
