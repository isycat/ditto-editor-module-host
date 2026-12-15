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
    const val VERSION = "25.0.5"
    const val BUILD = "8"

    /** One platform's archive of the release: its file name after the vendor's prefix, its SHA-256, and the JDK's home directory in it. */
    class Release(val asset: String, val sha256: String, val home: String = "")

    /** The JDK's archive for each platform, as [platform] names one. */
    val releases = mapOf(
        "windows-x86_64" to Release("x64_windows_hotspot_${VERSION}_$BUILD.zip", "636bdc13dc649ddc7d5921c5c7d23cca6e44fd19d662b45cc9c02135a6c96c42"),
        "linux-x86_64" to Release("x64_linux_hotspot_${VERSION}_$BUILD.tar.gz", "68982529869257d0ee6b824ec5aa270ff8b118bb438670da0b97ebdab178d7fb"),
        "linux-aarch64" to Release("aarch64_linux_hotspot_${VERSION}_$BUILD.tar.gz", "bb5b2ded252f21c6090cf780b0a408ad0d83bbb557e702955643557f13231880"),
        "macos-aarch64" to Release("aarch64_mac_hotspot_${VERSION}_$BUILD.tar.gz", "36dc14d797aaff6d89aab302cd053fdba6207dfdcf772052fa7b023a94b0e857", "Contents/Home"),
        "macos-x86_64" to Release("x64_mac_hotspot_${VERSION}_$BUILD.tar.gz", "32cd4d2151c91aa00d0fc911edfd05245ed40fa6b1aa894d5f35c928cd67a59d", "Contents/Home"),
    )

    fun downloadUrl(platform: String): String? = releases[platform]?.let {
        "https://github.com/adoptium/temurin25-binaries/releases/download/jdk-$VERSION%2B$BUILD/OpenJDK25U-jdk_${it.asset}"
    }

    /**
     * The JDK's home directory, installing it under [gradleUserHome] if needed. Safe across concurrent builds (the file
     * lock) and tasks (synchronized: a JVM may hold one lock on a file, so two tasks locking it at once fail).
     */
    @Synchronized
    fun home(gradleUserHome: File, platform: String = ZigToolchain.platform()): File {
        val release = releases[platform] ?: error("no pinned Java $VERSION for $platform")
        val root = File(gradleUserHome, "caches/ditto/java")
        val installed = File(root, "$VERSION+$BUILD/$platform")
        val home = location(gradleUserHome, platform)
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

    /**
     * Where [home] installs the JDK's home directory (of [platform], this machine's unless a package for another system is made: its `jmods` are what jlink makes that system's runtime from) under [gradleUserHome], without installing it: for a task's
     * configuration, whose run installs it first ([home] in a task it depends on).
     */
    fun location(gradleUserHome: File, platform: String = ZigToolchain.platform()): File {
        val release = releases[platform] ?: error("no pinned Java $VERSION for $platform")
        val installed = File(gradleUserHome, "caches/ditto/java/$VERSION+$BUILD/$platform")
        return if (release.home.isEmpty()) installed else File(installed, release.home)
    }

    /** The command [name] of the JDK, as `jpackage`, installing the JDK under [gradleUserHome] if needed. */
    fun command(gradleUserHome: File, name: String): File =
        File(home(gradleUserHome), if (ZigToolchain.platform().startsWith("windows")) "bin/$name.exe" else "bin/$name")
}
