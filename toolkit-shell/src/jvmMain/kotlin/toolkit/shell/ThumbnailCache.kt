package toolkit.shell

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Per-user thumbnail cache shared between ditto desktop apps (which write a preview PNG on save) and the native OS
 * thumbnail providers on Windows (`toolkit-thumbnailer.dll`), macOS (`QLThumbnailProvider`), and Linux
 * (`.thumbnailer` / `--thumbnail`).
 *
 * Cache key: `sha256("<canonicalPath>\n<sizeBytes>\n<mtimeSeconds>")` (lowercase hex) + `.png`.
 * On Windows, `<canonicalPath>` is lowercased with backslashes and without a `\\?\` prefix so Java and Win32
 * compute the exact same key.
 */
object ThumbnailCache {
    /** Per-user cache directory for generated file thumbnails on [os]. */
    fun directory(
        os: String = System.getProperty("os.name").orEmpty(),
        env: (String) -> String? = System::getenv,
        userHome: String = System.getProperty("user.home"),
    ): Path = when {
        // Where toolkit-thumbnailer.dll looks too ([WindowsThumbnailer]).
        os.startsWith("Windows") -> Path.of(userHome, ".ditto", "thumbnails")
        os.startsWith("Mac") -> Path.of(userHome, "Library", "Caches", "ditto", "thumbnails")
        else -> {
            val base = env("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }?.let(Path::of)
                ?: Path.of(userHome, ".cache")
            base.resolve("ditto").resolve("thumbnails")
        }
    }

    /** Canonical path string normalized the same way native thumbnailers normalize it on [os]. */
    fun canonicalKeyPath(file: Path, os: String = System.getProperty("os.name").orEmpty()): String {
        val real = runCatching { file.toRealPath() }.getOrElse { file.toAbsolutePath().normalize() }.toString()
        return if (os.startsWith("Windows")) {
            real.removePrefix("\\\\?\\").replace('/', '\\').lowercase()
        } else {
            real
        }
    }

    /** Deterministic 64-character lowercase SHA-256 cache key for a file's path, size and mtime (whole seconds). */
    fun key(canonicalPath: String, sizeBytes: Long, mtimeSeconds: Long): String {
        val payload = "$canonicalPath\n$sizeBytes\n$mtimeSeconds"
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Cache PNG path for an existing [file], or null if [file] does not exist. */
    fun entryFor(file: Path, cacheDir: Path = directory(), os: String = System.getProperty("os.name").orEmpty()): Path? {
        if (!Files.isRegularFile(file)) return null
        val size = Files.size(file)
        val mtime = Files.getLastModifiedTime(file).toInstant().epochSecond
        return cacheDir.resolve("${key(canonicalKeyPath(file, os), size, mtime)}.png")
    }

    /**
     * Stores [pngBytes] atomically in the cache for [file], whose oldest previews go once it holds more than [MOST_BYTES];
     * returns the written path, or null if [file] is absent.
     */
    fun put(file: Path, pngBytes: ByteArray, cacheDir: Path = directory(), os: String = System.getProperty("os.name").orEmpty()): Path? {
        val target = entryFor(file, cacheDir, os) ?: return null
        Files.createDirectories(cacheDir)
        val tmp = Files.createTempFile(cacheDir, "thumb-", ".tmp")
        try {
            Files.write(tmp, pngBytes)
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(tmp)
        }
        runCatching { prune(cacheDir) }
        return target
    }

    /**
     * Keeps the previews in [cacheDir] within [most] bytes: past it, the oldest go until a quarter of that is free again.
     * One left half written by a run that ended goes after a day. Nothing the host does not name so itself is touched.
     * toolkit-thumbnailer.dll does the same (thumbnailer_win.c, prune).
     */
    internal fun prune(cacheDir: Path, most: Long = MOST_BYTES, now: Long = System.currentTimeMillis()) {
        class Kept(val file: Path, val size: Long, val modified: Long)

        val kept = Files.newDirectoryStream(cacheDir).use { files ->
            files.filter { WindowsThumbnailer.PREVIEW.matches(it.fileName.toString()) }.mapNotNull { file ->
                runCatching { Kept(file, Files.size(file), Files.getLastModifiedTime(file).toMillis()) }.getOrNull()
            }
        }
        val (unfinished, previews) = kept.partition { ".tmp" in it.file.fileName.toString() }
        for (left in unfinished) if (now - left.modified > A_DAY) runCatching { Files.deleteIfExists(left.file) }
        var size = previews.sumOf { it.size }
        if (size <= most) return
        for (old in previews.sortedBy { it.modified }) {
            if (size <= most / 4 * 3) break
            if (runCatching { Files.deleteIfExists(old.file) }.isSuccess) size -= old.size
        }
    }

    private const val MOST_BYTES = 64L * 1024 * 1024
    private const val A_DAY = 24 * 60 * 60 * 1000L
}
