@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.files

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.EEXIST
import platform.posix.ENOENT
import platform.posix.S_IFDIR
import platform.posix.S_IFMT
import platform.posix.closedir
import platform.posix.errno
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite
import platform.posix.getenv
import platform.posix.mkdir
import platform.posix.opendir
import platform.posix.readdir
import platform.posix.remove
import platform.posix.rename
import platform.posix.stat
import platform.posix.strerror

/** POSIX's file calls, on macOS and Linux: paths are UTF-8, and rename replaces what is there in one step. */
internal actual object NativeFiles {
    actual val separator: String = "/"

    actual fun shown(path: String): String = path

    actual fun read(path: String): ByteArray {
        val file = fopen(path, "rb") ?: throw problem(path)
        try {
            val out = ArrayList<ByteArray>()
            var total = 0
            while (true) {
                val chunk = ByteArray(CHUNK)
                val got = chunk.usePinned { fread(it.addressOf(0), 1u, CHUNK.toULong().convert(), file) }.toInt()
                if (got > 0) {
                    out += if (got == CHUNK) chunk else chunk.copyOf(got)
                    total += got
                }
                if (got < CHUNK) break
            }
            val bytes = ByteArray(total)
            var at = 0
            for (part in out) {
                part.copyInto(bytes, at)
                at += part.size
            }
            return bytes
        } finally {
            fclose(file)
        }
    }

    actual fun writeWhole(path: String, bytes: ByteArray) {
        val temporary = path + SAVING
        val file = fopen(temporary, "wb") ?: throw problem(temporary)
        val wrote = try {
            if (bytes.isEmpty()) 0 else bytes.usePinned { fwrite(it.addressOf(0), 1u, bytes.size.toULong().convert(), file) }.toInt()
        } finally {
            fclose(file)
        }
        if (wrote != bytes.size) {
            remove(temporary)
            throw FileProblem("$path can't be written: the disk took $wrote of ${bytes.size} bytes")
        }
        if (rename(temporary, path) != 0) {
            val failure = problem(path)
            remove(temporary)
            throw failure
        }
    }

    actual fun kind(path: String): FileKind? = memScoped {
        val info = alloc<stat>()
        if (stat(path, info.ptr) != 0) return null
        if (info.st_mode.toInt() and S_IFMT.toInt() == S_IFDIR.toInt()) FileKind.DIRECTORY else FileKind.FILE
    }

    actual fun entries(directory: String): List<NativeEntry> {
        val listing = opendir(directory) ?: throw problem(directory)
        try {
            val out = ArrayList<NativeEntry>()
            while (true) {
                val entry = readdir(listing) ?: break
                val name = entry.pointed.d_name.toKString()
                if (name == "." || name == "..") continue
                memScoped {
                    val info = alloc<stat>()
                    // Gone while listed: left out, as the JVM's store leaves it out.
                    if (stat("$directory/$name", info.ptr) == 0) {
                        val isDirectory = info.st_mode.toInt() and S_IFMT.toInt() == S_IFDIR.toInt()
                        out += NativeEntry(
                            name, if (isDirectory) FileKind.DIRECTORY else FileKind.FILE,
                            if (isDirectory) 0L else info.st_size.toLong(), modifiedMillis(info),
                        )
                    }
                }
            }
            return out
        } finally {
            closedir(listing)
        }
    }

    actual fun makeDirectories(path: String) {
        if (kind(path) == FileKind.DIRECTORY) return
        FilePath.of(path).parent?.let { makeDirectories(it.text) }
        if (mkdir(path, DIRECTORY_MODE.convert()) != 0 && errno != EEXIST) throw problem(path)
    }

    actual fun delete(path: String) {
        if (remove(path) != 0 && errno != ENOENT) throw problem(path)
    }

    actual fun environment(name: String): String? = getenv(name)?.toKString()

    private fun problem(path: String): FileProblem {
        val code = errno
        return if (code == ENOENT) FileProblem("There is no $path")
        else FileProblem("$path can't be read or written: ${strerror(code)?.toKString() ?: "error $code"}")
    }

    private const val CHUNK = 64 * 1024

    /** rwxr-xr-x, less what the person's umask takes. */
    private const val DIRECTORY_MODE = 0b111_101_101
}

/** When the file [info] describes last changed, in ms since 1970: each POSIX system names the field its own way. */
internal expect fun modifiedMillis(info: stat): Long
