package ditto.gradle

import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

/**
 * The pinned Java programs on the toolkit are packaged with (jpackage, its runtime and its class cache, Java 25's AOT
 * cache), installed on this machine: downloaded once into the Gradle user home and verified by SHA-256, as [ZigToolchain]
 * is. Bumping the release removes the old one on first use of the new.
 */
object PinnedJava {
    const val VERSION = "25.0.1"
    const val BUILD = "8"

    /** One platform's archive of the release: its file name after the vendor's prefix, its SHA-256, and the JDK's home directory in it. */
    class Release(val asset: String, val sha256: String, val home: String = "")

    /** The JDK's archive for each platform, as [platform] names one. */
    val releases = mapOf(
        "windows-x86_64" to Release("x64_windows_hotspot_${VERSION}_$BUILD.zip", "46897db80b6df8fad1f6cccce9e8514210bfd0181085dcd346f5c710a70a0d58"),
        "linux-x86_64" to Release("x64_linux_hotspot_${VERSION}_$BUILD.tar.gz", "8daf77d1aacffe38c9889689bc224a13557de77559d9a5bb91991e6a298baa0d"),
        "linux-aarch64" to Release("aarch64_linux_hotspot_${VERSION}_$BUILD.tar.gz", "5c83b7d2121ed482fd06831a1eba1633dbab818aba6addddf48e075b97e6e9b8"),
        "macos-aarch64" to Release("aarch64_mac_hotspot_${VERSION}_$BUILD.tar.gz", "964ffce1ff9f24e8d29df4e4201b5b96499026dc8387cf35bb39fe969ffea2bb", "Contents/Home"),
        "macos-x86_64" to Release("x64_mac_hotspot_${VERSION}_$BUILD.tar.gz", "720829aa4e4bddf3e95171cc059a52f7b9c56f443313dfef05114701bf60da06", "Contents/Home"),
    )

    fun downloadUrl(platform: String): String? = releases[platform]?.let {
        "https://github.com/adoptium/temurin25-binaries/releases/download/jdk-$VERSION%2B$BUILD/OpenJDK25U-jdk_${it.asset}"
    }

    /**
     * The JDK's home directory, installing it under [gradleUserHome] if needed. Safe across concurrent builds (the file
     * lock) and tasks (synchronized: a JVM may hold one lock on a file, so two tasks locking it at once fail).
     */
    @Synchronized
    fun home(gradleUserHome: File): File {
        val platform = ZigToolchain.platform()
        val release = releases[platform] ?: error("no pinned Java $VERSION for $platform")
        val root = File(gradleUserHome, "caches/ditto/java")
        val installed = File(root, "$VERSION+$BUILD/$platform")
        val home = if (release.home.isEmpty()) installed else File(installed, release.home)
        val java = File(home, if (platform.startsWith("windows")) "bin/java.exe" else "bin/java")
        if (java.isFile) return home
        root.mkdirs()
        FileChannel.open(File(root, ".lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
            channel.lock().use {
                if (java.isFile) return home
                root.listFiles { f -> f.isDirectory && f.name != "$VERSION+$BUILD" }?.forEach { it.deleteRecursively() }
                PinnedArchive.install("Java $VERSION", downloadUrl(platform)!!, release.sha256, installed)
            }
        }
        check(java.isFile) { "Java $VERSION installed without ${java.name}" }
        return home
    }

    /** The command [name] of the JDK, as `jpackage`, installing the JDK under [gradleUserHome] if needed. */
    fun command(gradleUserHome: File, name: String): File =
        File(home(gradleUserHome), if (ZigToolchain.platform().startsWith("windows")) "bin/$name.exe" else "bin/$name")
}
