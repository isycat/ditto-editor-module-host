@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.files

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.alloc
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.EEXIST
import platform.posix.ENOENT
import platform.posix.closedir
import platform.posix.errno
import platform.posix.fclose
import platform.posix.ferror
import platform.posix.fflush
import platform.posix.fputs
import platform.posix.fopen
import platform.posix.fread
import platform.posix.free
import platform.posix.fwrite
import platform.posix.getenv
import platform.posix.mkdtemp
import platform.posix.opendir
import platform.posix.readdir
import platform.posix.realpath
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
                // Fewer than asked for is the file's end, or a read the system refused: never given as all there is.
                if (got < CHUNK && ferror(file) != 0) throw problem(path)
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

    actual fun read(path: String, from: Long, length: Int): ByteArray {
        val file = fopen(path, "rb") ?: throw problem(path)
        try {
            if (platform.posix.fseeko(file, from.convert(), platform.posix.SEEK_SET) != 0) throw problem(path)
            val bytes = ByteArray(length)
            var at = 0
            while (at < length) {
                val got = bytes.usePinned { fread(it.addressOf(at), 1u, (length - at).toULong().convert(), file) }.toInt()
                if (got < length - at && ferror(file) != 0) throw problem(path)
                if (got <= 0) break
                at += got
            }
            return if (at == length) bytes else bytes.copyOf(at)
        } finally {
            fclose(file)
        }
    }

    actual fun writeWhole(path: String, bytes: ByteArray, flushed: Boolean) = Steps(path, bytes).writeWhole(path, flushed)

    /** [bytes] written whole to [path], by POSIX's calls. */
    private class Steps(private val path: String, private val bytes: ByteArray) : WholeSteps<String> {
        override fun beside(target: String, ending: String) = target + ending

        override fun refuseReadOnly(target: String) {
            if (isReadOnly(target)) throw FileProblem("$target can't be written: $READ_ONLY")
        }

        override fun make(file: String) = makeNew(file, path)

        override fun modified(file: String) = NativeFiles.modified(file)

        override fun now() = platform.posix.time(null) * 1000L

        override fun write(file: String, flushed: Boolean) {
            val to = fopen(file, "wb") ?: throw problem(path)
            // A file written over keeps the permissions it had (an executable stays one, a private file stays private), as
            // the JVM's save does; set once open, before any of it is written, and flushed with it.
            keepPermissions(path, file)
            var failure: FileProblem? = null
            val wrote = if (bytes.isEmpty()) 0 else bytes.usePinned { fwrite(it.addressOf(0), 1u, bytes.size.toULong().convert(), to) }.toInt()
            if (wrote != bytes.size) failure = problem(path)
            else if (flushed && (fflush(to) != 0 || flushToDisk(platform.posix.fileno(to)) != 0)) failure = problem(path)
            // The last of it may only reach the disk, or be refused by it, as the file closes.
            if (fclose(to) != 0 && failure == null) failure = problem(path)
            failure?.let { throw it }
        }

        override fun rename(from: String, to: String) {
            if (platform.posix.rename(from, to) != 0) throw problem(to)
        }

        override fun flushDirectory(target: String) {
            val directory = target.substringBeforeLast('/', ".").ifEmpty { "/" }
            // One that may be written to but not read can't be opened to flush it, nor can one gone since.
            val opened = platform.posix.open(directory, platform.posix.O_RDONLY)
            if (opened < 0) return
            val flushed = flushToDisk(opened) == 0
            val code = errno
            platform.posix.close(opened)
            // A file system that does not flush directories says so with these: a network's, mostly.
            if (!flushed && code != platform.posix.EINVAL && code != platform.posix.ENOTSUP && code != platform.posix.EBADF && code != platform.posix.EROFS) {
                throw FileProblem(mayNotLast(target, strerror(code)?.toKString() ?: "error $code"))
            }
        }

        override fun drop(file: String) {
            remove(file)
        }
    }

    /** Whether [path] is a file its person may not write: no one's write bit set, whoever asks (the superuser may write any), or not theirs to write. */
    private fun isReadOnly(path: String): Boolean = memScoped {
        val info = alloc<platform.posix.stat>()
        if (platform.posix.stat(path, info.ptr) != 0) return@memScoped false
        permissionsOf(info) and ANY_WRITE == 0 || platform.posix.access(path, platform.posix.W_OK) != 0
    }

    /** Makes [path], empty, for a write of [saved], which a failure names; false where it is there. */
    private fun makeNew(path: String, saved: String): Boolean {
        val made = fopen(path, "wbx")
        if (made != null) {
            fclose(made)
            return true
        }
        if (errno == EEXIST) return false
        throw problem(saved)
    }

    actual fun copy(from: String, to: String) {
        val source = fopen(from, "rb") ?: throw problem(from)
        val temporary: String
        try {
            temporary = Steps(to, ByteArray(0)).ownBeside(to)
            val target = fopen(temporary, "wb") ?: throw problem(to)
            var failure: FileProblem? = null
            try {
                val chunk = ByteArray(CHUNK)
                chunk.usePinned { pinned ->
                    while (true) {
                        val got = fread(pinned.addressOf(0), 1u, CHUNK.toULong().convert(), source).toInt()
                        // Asked before anything is written, whose own calls would change errno.
                        if (got < CHUNK && ferror(source) != 0) {
                            failure = problem(from)
                            break
                        }
                        if (got > 0 && fwrite(pinned.addressOf(0), 1u, got.toULong().convert(), target).toInt() != got) {
                            failure = problem(to)
                            break
                        }
                        if (got < CHUNK) break
                    }
                }
            } finally {
                if (fclose(target) != 0 && failure == null) failure = problem(to)
            }
            failure?.let {
                remove(temporary)
                throw it
            }
        } finally {
            fclose(source)
        }
        if (rename(temporary, to) != 0) {
            val failure = problem(to)
            remove(temporary)
            throw failure
        }
    }

    // The permission bits (rwx, setuid, setgid, sticky) of [from], put on [to]; nothing where [from] is not there yet.
    private fun keepPermissions(from: String, to: String) = memScoped {
        val info = alloc<stat>()
        if (stat(from, info.ptr) == 0) setPermissions(to, permissionsOf(info))
    }

    actual fun kind(path: String): FileKind? = memScoped {
        val info = alloc<stat>()
        if (stat(path, info.ptr) != 0) return null
        if (isDirectory(info)) FileKind.DIRECTORY else FileKind.FILE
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
                        val isDirectory = isDirectory(info)
                        out += NativeEntry(
                            name, if (isDirectory) FileKind.DIRECTORY else FileKind.FILE,
                            if (isDirectory) 0L else sizeOf(info), modifiedMillis(info),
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
        if (makeDirectory(path) != 0 && errno != EEXIST) throw problem(path)
    }

    actual fun delete(path: String) {
        if (remove(path) != 0 && errno != ENOENT) throw problem(path)
    }

    actual fun move(from: String, to: String) {
        if (rename(from, to) != 0) throw problem(from)
    }

    actual fun size(path: String): Long? = memScoped {
        val info = alloc<stat>()
        if (stat(path, info.ptr) != 0 || isDirectory(info)) null else sizeOf(info)
    }

    actual fun modified(path: String): Long? = memScoped {
        val info = alloc<stat>()
        if (stat(path, info.ptr) != 0) null else modifiedMillis(info)
    }

    actual fun setModified(path: String, millis: Long) {
        if (setTimes(path, millis) != 0) throw problem(path)
    }

    actual fun realPath(path: String): String {
        val real = realpath(path, null) ?: throw problem(path)
        try {
            return real.toKString()
        } finally {
            free(real)
        }
    }

    actual fun temporaryDirectory(prefix: String): String = memScoped {
        val base = environment("TMPDIR")?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: "/tmp"
        val template = "$base/${prefix}XXXXXX".cstr.ptr
        (mkdtemp(template) ?: throw problem(base)).toKString()
    }

    actual fun appending(path: String): Appending {
        val opened = fopen(path, "ab") ?: throw problem(path)
        return object : Appending {
            private var file: kotlinx.cinterop.CPointer<platform.posix.FILE>? = opened

            override fun append(text: String) {
                val to = file ?: return
                // Through the C library's buffer to the system at once: a crash after it loses nothing.
                if (fputs(text, to) < 0 || fflush(to) != 0) close()
            }

            override fun close() {
                file?.let { fclose(it) }
                file = null
            }
        }
    }

    actual fun stat(path: String): NativeStat? = memScoped {
        val info = alloc<stat>()
        if (platform.posix.lstat(path, info.ptr) != 0) {
            if (errno == ENOENT || errno == platform.posix.ENOTDIR) return null
            throw problem(path)
        }
        statOf(info)
    }

    actual fun listed(directory: String): List<Pair<String, NativeStat>> {
        val listing = opendir(directory) ?: throw problem(directory)
        try {
            val out = ArrayList<Pair<String, NativeStat>>()
            while (true) {
                val entry = readdir(listing) ?: break
                val name = entry.pointed.d_name.toKString()
                if (name == "." || name == "..") continue
                memScoped {
                    val info = alloc<stat>()
                    if (platform.posix.lstat("$directory/$name", info.ptr) == 0) out += name to statOf(info)
                }
            }
            return out
        } finally {
            closedir(listing)
        }
    }

    actual fun browsed(directory: String): List<NativeBrowsed> {
        val listing = opendir(directory) ?: throw problem(directory)
        try {
            val out = ArrayList<NativeBrowsed>()
            while (true) {
                val entry = readdir(listing) ?: break
                val name = entry.pointed.d_name.toKString()
                if (name == "." || name == "..") continue
                memScoped {
                    val info = alloc<stat>()
                    // A link to nothing is shown as the link; what neither call says anything of, by its name.
                    val known = stat("$directory/$name", info.ptr) == 0 || platform.posix.lstat("$directory/$name", info.ptr) == 0
                    val isDirectory = known && isDirectory(info)
                    out += NativeBrowsed(name, isDirectory, if (known && !isDirectory) sizeOf(info) else -1L, if (known) modifiedMillis(info) else 0L, name.startsWith("."))
                }
            }
            return out
        } finally {
            closedir(listing)
        }
    }

    actual fun roots(): List<String> = listOf("/")

    actual fun workingDirectory(): String {
        val at = platform.posix.getcwd(null, 0u) ?: throw problem(".")
        try {
            return at.toKString()
        } finally {
            free(at)
        }
    }

    actual fun sameFile(a: String, b: String): Boolean = memScoped {
        val first = alloc<stat>()
        val second = alloc<stat>()
        if (stat(a, first.ptr) != 0) throw problem(a)
        if (stat(b, second.ptr) != 0) throw problem(b)
        first.st_dev == second.st_dev && first.st_ino == second.st_ino
    }

    private fun statOf(info: stat): NativeStat {
        val kind = when (typeOf(info)) {
            platform.posix.S_IFREG -> FileKind.FILE
            platform.posix.S_IFDIR -> FileKind.DIRECTORY
            else -> null
        }
        return NativeStat(kind, if (kind == FileKind.FILE) sizeOf(info) else 0L, modifiedNanos(info))
    }

    actual fun environment(name: String): String? = getenv(name)?.toKString()

    actual fun userHome(): String? = environment("HOME")

    /** Why the last call failed, in the system's words, said of [path]: the file asked for, never one written beside it. */
    private fun problem(path: String): FileProblem {
        val code = errno
        if (code == ENOENT) return FileProblem("There is no $path", null, FileProblem.Reason.MISSING, null)
        val why = strerror(code)?.toKString() ?: "error $code"
        return FileProblem("$path can't be read or written: $why", null, if (code == platform.posix.EACCES) FileProblem.Reason.DENIED else FileProblem.Reason.OTHER, why)
    }

    private const val CHUNK = 64 * 1024

    /** The write bits of owner, group and others (0222). */
    private const val ANY_WRITE = 146
}

/** The permission bits of the file [info] describes (07777: rwx for owner, group and others, setuid, setgid, sticky), without its type. */
internal expect fun permissionsOf(info: stat): Int

/** Sets the permission bits of [path] to [bits] ([permissionsOf]): `mode_t` is 16 bits on macOS and 32 on Linux. */
internal expect fun setPermissions(path: String, bits: Int)

/** When the file [info] describes last changed, in ms since 1970: each POSIX system names the field its own way. */
internal expect fun modifiedMillis(info: stat): Long

/** When the file [info] describes last changed, in ns since 1970. */
internal expect fun modifiedNanos(info: stat): Long

/** [info]'s file type bits (`st_mode & S_IFMT`), as S_IFREG, S_IFDIR or S_IFLNK. */
internal expect fun typeOf(info: stat): Int

/** Whether [info] is a directory's: `st_mode`, 16 bits on macOS and 32 on Linux. */
internal expect fun isDirectory(info: stat): Boolean

/** [info]'s file size in bytes. */
internal expect fun sizeOf(info: stat): Long

/** `mkdir` of [path], readable by all and writable by its owner (0755): 0 where made. `mode_t` is each system's width. */
internal expect fun makeDirectory(path: String): Int

/** Sets when [path] last changed and was last read to [millis], ms since 1970 (utimes); 0 where it did, as utimes returns. */
internal expect fun setTimes(path: String, millis: Long): Int

/**
 * Has the disk itself keep what was written to the open [descriptor], past the system's memory and the disk's own; 0
 * where it did, as fsync returns.
 */
internal expect fun flushToDisk(descriptor: Int): Int
