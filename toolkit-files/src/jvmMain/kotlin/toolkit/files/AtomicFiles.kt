package toolkit.files

import org.lwjgl.system.JNI
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.windows.WindowsLibrary
import toolkit.lwjgl.LwjglSetup
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.DosFileAttributes
import java.nio.file.attribute.PosixFilePermission

/**
 * Files written whole: written beside, then moved over the old in one step, so a reader, or a crash, only ever sees the
 * old file or the new one, and replacing one never fails because someone is reading it.
 */
object AtomicFiles {
    /** The suffix of a file being written; it exists only until the write lands. */
    const val SAVING = ".saving"

    /**
     * Writes [bytes] to [target] by way of a [temporary] sibling (ending in [SAVING]; one of this write's own where null),
     * which then replaces it in one step. Returns once the disk has it, so a power cut after it loses nothing; where not
     * [flushed], as soon as the system does, for what can be made again.
     */
    fun write(target: Path, bytes: ByteArray, temporary: Path? = null, flushed: Boolean = true) {
        target.parent?.let(Files::createDirectories)
        Steps(bytes, target).writeWhole(target, flushed, temporary)
    }

    /** As [write] with its own flush, for callers built before there was a choice. */
    @Deprecated("Kept for programs already built", level = DeprecationLevel.HIDDEN)
    fun write(target: Path, bytes: ByteArray, temporary: Path = beside(target, SAVING)) = write(target, bytes, temporary, flushed = true)

    /** A new empty sibling of [target], ending in [SAVING], that no other writer has: what [replace] then moves over it. */
    internal fun ownBeside(target: Path): Path = Steps(ByteArray(0), target).ownBeside(target)

    private fun beside(target: Path, ending: String): Path = target.resolveSibling(target.fileName.toString() + ending)

    /** [bytes] written whole to [path] through java.nio. */
    private class Steps(private val bytes: ByteArray, private val path: Path) : WholeSteps<Path> {
        override fun beside(target: Path, ending: String) = AtomicFiles.beside(target, ending)

        override fun refuseReadOnly(target: Path) {
            if (isReadOnly(target)) throw AccessDeniedException("$target", null, READ_ONLY)
        }

        override fun make(file: Path) = try {
            Files.createFile(file)
            true
        } catch (_: FileAlreadyExistsException) {
            false
        }

        override fun modified(file: Path) = try {
            Files.getLastModifiedTime(file).toMillis()
        } catch (_: IOException) {
            null
        }

        override fun now() = System.currentTimeMillis()

        override fun write(file: Path, flushed: Boolean) =
            FileChannel.open(file, CREATE, WRITE, TRUNCATE_EXISTING).use { channel ->
                // Once open, before any of it is written, and flushed with it.
                keepPermissions(path, file)
                val left = ByteBuffer.wrap(bytes)
                while (left.hasRemaining()) channel.write(left)
                if (flushed) channel.force(true)
            }

        override fun rename(from: Path, to: Path) = replace(from, to)

        override fun flushDirectory(target: Path) = flushDirectoryOf(target)

        override fun drop(file: Path) {
            runCatching { Files.deleteIfExists(file) }
        }
    }

    /** Whether [target] is a file its person may not write: no one's write bit set, whoever asks, or not theirs to write; on Windows its attribute. */
    private fun isReadOnly(target: Path): Boolean = try {
        if (onWindows) Files.readAttributes(target, DosFileAttributes::class.java).isReadOnly
        else Files.getPosixFilePermissions(target).none { it in WRITES } || !Files.isWritable(target)
    } catch (_: IOException) {
        false
    } catch (_: UnsupportedOperationException) {
        false
    }

    /**
     * Puts the permission bits (rwx, setuid, setgid, sticky) of [from] on [to], so a file written over keeps those it had:
     * an executable stays one, a private file stays private. Nothing where [from] is not there yet or the system has none.
     */
    private fun keepPermissions(from: Path, to: Path) {
        if ("unix" !in from.fileSystem.supportedFileAttributeViews()) return
        val mode = try {
            Files.getAttribute(from, "unix:mode") as Int
        } catch (_: IOException) {
            return
        }
        try {
            Files.setAttribute(to, "unix:mode", mode and PERMISSIONS)
        } catch (_: IOException) {
            // A file system that keeps no modes: the file is written all the same, as the native save does.
        }
    }

    /** 07777: what of a file's mode is its permissions, not its type. */
    private const val PERMISSIONS = 4095

    private val WRITES = setOf(PosixFilePermission.OWNER_WRITE, PosixFilePermission.GROUP_WRITE, PosixFilePermission.OTHERS_WRITE)

    /** Has the disk keep the names in [target]'s directory; nothing where the directory can't be opened for it. */
    private fun flushDirectoryOf(target: Path) {
        val directory = target.toAbsolutePath().parent ?: return
        if (onWindows) {
            val error = Kernel.flushDirectory(directory)
            if (error != 0) throw IOException(mayNotLast("$target", "Windows error $error"))
            return
        }
        val opened = try {
            FileChannel.open(directory, READ)
        } catch (_: IOException) {
            return
        }
        try {
            opened.use { it.force(true) }
        } catch (failure: IOException) {
            // A file system that does not flush directories (a network's, mostly) says so with one of these.
            if (UNFLUSHABLE.none { it in failure.message.orEmpty() }) throw IOException(mayNotLast("$target", failure.message ?: "the disk refused"), failure)
        }
    }

    /** EINVAL and ENOTSUP, as the C library words them on Linux and macOS: Java gives no number. */
    private val UNFLUSHABLE = listOf("Invalid argument", "not supported")

    /**
     * Moves the finished [temporary] over [target] in one step, as POSIX's rename does: what was there goes even while
     * someone reads it, and they read on what they opened. Windows' own replacing rename, which Java's atomic move
     * calls, is refused ("access is denied") while any handle to the old file is open, even one that lets it be
     * deleted, as Java's NIO readers do, the project's watcher hashing it or a cook reading it: there, the file is
     * renamed with POSIX semantics instead (Windows 10 1709 and later, on NTFS). A reader that does not let it be
     * deleted still stops it, as the file system then says. Deletes [temporary] where it fails.
     */
    fun replace(temporary: Path, target: Path) {
        try {
            if (Kernel.renameOver(temporary, target)) return
            try {
                Files.move(temporary, target, REPLACE_EXISTING, ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, target, REPLACE_EXISTING)
            }
        } catch (failure: IOException) {
            Files.deleteIfExists(temporary)
            throw failure
        }
    }
}

private val onWindows = System.getProperty("os.name").orEmpty().startsWith("Windows")

/**
 * What Java offers none of on Windows, through kernel32: a rename with POSIX semantics (SetFileInformationByHandle with
 * FileRenameInfoEx), which replaces a file others hold open, so long as they let it be deleted; and a directory's flush.
 */
private object Kernel {
    private const val DELETE = 0x00010000
    private const val SYNCHRONIZE = 0x00100000
    private const val SHARE_ALL = 0x7
    private const val OPEN_EXISTING = 3
    private const val INVALID_HANDLE = -1L
    private const val FILE_RENAME_INFO_EX = 22
    private const val REPLACE_IF_EXISTS = 0x1
    private const val POSIX_SEMANTICS = 0x2

    /** FILE_ADD_FILE: what flushing a directory asks of it, which whoever writes files there may do. */
    private const val ADD_FILE = 0x2

    /** FILE_FLAG_BACKUP_SEMANTICS: a directory opened as a file is. */
    private const val BACKUP_SEMANTICS = 0x02000000

    /** CREATEFILE2_EXTENDED_PARAMETERS: its size, attributes, flags and security flags, then two pointers. */
    private const val EXTENDED_SIZE = 32

    /** What a file system that flushes no directories answers: ERROR_INVALID_FUNCTION, _ACCESS_DENIED, _INVALID_HANDLE, _NOT_SUPPORTED, _INVALID_PARAMETER. */
    private val UNFLUSHABLE = setOf(1, 5, 6, 50, 87)

    /** FILE_RENAME_INFO's name, after its flags, its root directory's handle and the name's length, in bytes. */
    private const val NAME_AT = 20

    private class Kernel32 {
        init {
            // A save may be the program's first use of LWJGL, before the GPU's, which needs it configured first.
            LwjglSetup.ensure()
        }

        private val library = WindowsLibrary("kernel32")
        val createFile2 = library.getFunctionAddress("CreateFile2")
        val setFileInformation = library.getFunctionAddress("SetFileInformationByHandle")
        val closeHandle = library.getFunctionAddress("CloseHandle")
        val flushFileBuffers = library.getFunctionAddress("FlushFileBuffers")
        val getLastError = library.getFunctionAddress("GetLastError")
    }

    /** Windows' own calls, where this is Windows and LWJGL reaches them; null elsewhere. */
    private val kernel32: Kernel32? by lazy {
        if (!onWindows) null
        else runCatching { Kernel32().takeIf { it.createFile2 != 0L && it.setFileInformation != 0L && it.closeHandle != 0L && it.flushFileBuffers != 0L } }.getOrNull()
    }

    /**
     * Renames [from] over [to] with POSIX semantics; false where it could not, as off Windows, on a file system without
     * them, or for any reason Java's own move then says.
     */
    fun renameOver(from: Path, to: Path): Boolean {
        val calls = kernel32 ?: return false
        // On the heap, not LWJGL's per-thread stack, which is the GPU's.
        val source = MemoryUtil.memUTF16(win32(from))
        val target = MemoryUtil.memUTF16(win32(to), false)
        val size = NAME_AT + target.remaining() + 2
        val info = MemoryUtil.memCalloc(size)
        try {
            val handle = JNI.invokePPP(MemoryUtil.memAddress(source), DELETE or SYNCHRONIZE, SHARE_ALL, OPEN_EXISTING, MemoryUtil.NULL, calls.createFile2)
            if (handle == INVALID_HANDLE || handle == 0L) return false
            try {
                val at = MemoryUtil.memAddress(info)
                MemoryUtil.memPutInt(at, REPLACE_IF_EXISTS or POSIX_SEMANTICS)
                MemoryUtil.memPutInt(at + 16, target.remaining())
                MemoryUtil.memCopy(MemoryUtil.memAddress(target), at + NAME_AT, target.remaining().toLong())
                return JNI.invokePPI(handle, FILE_RENAME_INFO_EX, at, size, calls.setFileInformation) != 0
            } finally {
                JNI.invokePI(handle, calls.closeHandle)
            }
        } finally {
            MemoryUtil.memFree(source)
            MemoryUtil.memFree(target)
            MemoryUtil.memFree(info)
        }
    }

    /**
     * Has the disk keep the names in [directory], where NTFS keeps a rename: 0 where it did or the file system flushes
     * no directories (a network's), else Windows' error.
     */
    fun flushDirectory(directory: Path): Int {
        val calls = kernel32 ?: return 0
        val name = MemoryUtil.memUTF16(win32(directory))
        val extended = MemoryUtil.memCalloc(EXTENDED_SIZE)
        try {
            val at = MemoryUtil.memAddress(extended)
            MemoryUtil.memPutInt(at, EXTENDED_SIZE)
            MemoryUtil.memPutInt(at + 8, BACKUP_SEMANTICS)
            val handle = JNI.invokePPP(MemoryUtil.memAddress(name), ADD_FILE, SHARE_ALL, OPEN_EXISTING, at, calls.createFile2)
            if (handle == INVALID_HANDLE || handle == 0L) return 0
            try {
                if (JNI.invokePI(handle, calls.flushFileBuffers) != 0) return 0
                val error = JNI.invokeI(calls.getLastError)
                return if (error in UNFLUSHABLE) 0 else error
            } finally {
                JNI.invokePI(handle, calls.closeHandle)
            }
        } finally {
            MemoryUtil.memFree(name)
            MemoryUtil.memFree(extended)
        }
    }

    /** [path] whole, as Windows' calls take it: past its usual 260 characters, marked as long. */
    private fun win32(path: Path): String {
        val absolute = path.toAbsolutePath().normalize().toString()
        return when {
            absolute.length < 248 || absolute.startsWith("\\\\?\\") -> absolute
            absolute.startsWith("\\\\") -> "\\\\?\\UNC\\" + absolute.substring(2)
            else -> "\\\\?\\$absolute"
        }
    }
}
