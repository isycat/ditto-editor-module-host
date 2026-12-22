package ditto.gradle

import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Downloads the build pins by SHA-256 and unpacks: its toolchains' archives ([ZigToolchain], [GameJava]). */
object PinnedArchive {
    /**
     * Downloads the archive at [url], checks it is the one [sha256] names and unpacks it as [home], which then holds
     * what the archive's one top directory held (or all of it, where it has several). [what] names it in failures.
     */
    fun install(what: String, url: String, sha256: String, home: File) {
        val name = url.substringAfterLast('/')
        // A NuGet package is a zip under a name of its own.
        val zipped = name.endsWith(".zip") || name.endsWith(".nupkg")
        val archive = File.createTempFile("ditto-", if (zipped) ".zip" else ".tar")
        try {
            URI(url).toURL().openStream().use { input -> Files.copy(input, archive.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            val digest = sha256(archive)
            check(digest == sha256) { "$what download $url has SHA-256 $digest, expected $sha256" }
            val staging = File(home.parentFile, "${home.name}.partial").apply { deleteRecursively(); mkdirs() }
            if (zipped) {
                ZipFile(archive).use { zip ->
                    for (entry in zip.entries()) {
                        val target = File(staging, entry.name).canonicalFile
                        check(target.toPath().startsWith(staging.canonicalFile.toPath())) { "$what archive entry escapes: ${entry.name}" }
                        if (entry.isDirectory) target.mkdirs() else {
                            target.parentFile.mkdirs()
                            zip.getInputStream(entry).use { Files.copy(it, target.toPath(), StandardCopyOption.REPLACE_EXISTING) }
                        }
                    }
                }
            } else {
                // Every system these run on has a tar that reads gzip and xz, which it tells apart itself.
                val process = ProcessBuilder("tar", "-xf", archive.absolutePath, "-C", staging.absolutePath).inheritIO().start()
                check(process.waitFor() == 0) { "could not unpack $url" }
            }
            val inner = staging.listFiles()?.singleOrNull { it.isDirectory } ?: staging
            home.deleteRecursively()
            check(inner.renameTo(home)) { "could not move $what into $home" }
            staging.deleteRecursively()
        } finally {
            archive.delete()
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
