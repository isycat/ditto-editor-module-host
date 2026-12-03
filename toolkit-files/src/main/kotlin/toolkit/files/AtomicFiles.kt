package toolkit.files

import org.lwjgl.system.JNI
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.windows.WindowsLibrary
import toolkit.lwjgl.LwjglSetup
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * Files written whole: written beside, then moved over the old in one step, so a reader, or a crash, only ever sees the
 * old file or the new one, and replacing one never fails because someone is reading it.
 */
object AtomicFiles {
    /** The suffix of a file being written; it exists only until the write lands. */
    const val SAVING = ".saving"

    /** Writes [bytes] to [target] by way of a [temporary] sibling (ending in [SAVING]), which then replaces it in one step. */
    fun write(target: Path, bytes: ByteArray, temporary: Path = target.resolveSibling(target.fileName.toString() + SAVING)) {
        target.parent?.let(Files::createDirectories)
        Files.write(temporary, bytes)
        replace(temporary, target)
    }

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
            if (PosixRename.over(temporary, target)) return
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

/**
 * Windows' rename with POSIX semantics, through kernel32 (SetFileInformationByHandle with FileRenameInfoEx), as Java
 * offers none: it replaces a file others hold open, so long as they let it be deleted.
 */
private object PosixRename {
    private const val DELETE = 0x00010000
    private const val SYNCHRONIZE = 0x00100000
    private const val SHARE_ALL = 0x7
    private const val OPEN_EXISTING = 3
    private const val INVALID_HANDLE = -1L
    private const val FILE_RENAME_INFO_EX = 22
    private const val REPLACE_IF_EXISTS = 0x1
    private const val POSIX_SEMANTICS = 0x2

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
    }

    /** Windows' own calls, where this is Windows and LWJGL reaches them; null elsewhere. */
    private val kernel32: Kernel32? by lazy {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) null
        else runCatching { Kernel32().takeIf { it.createFile2 != 0L && it.setFileInformation != 0L && it.closeHandle != 0L } }.getOrNull()
    }

    /**
     * Renames [from] over [to] with POSIX semantics; false where it could not, as off Windows, on a file system without
     * them, or for any reason Java's own move then says.
     */
    fun over(from: Path, to: Path): Boolean {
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
