@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.files

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readValue
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.posix._wgetenv
import platform.windows.CloseHandle
import platform.windows.CopyFileW
import platform.windows.CREATE_ALWAYS
import platform.windows.CreateDirectoryW
import platform.windows.CreateFileW
import platform.windows.DWORDVar
import platform.windows.DeleteFileW
import platform.windows.ERROR_ALREADY_EXISTS
import platform.windows.ERROR_FILE_NOT_FOUND
import platform.windows.ERROR_PATH_NOT_FOUND
import platform.windows.BY_HANDLE_FILE_INFORMATION
import platform.windows.FILE_ATTRIBUTE_DIRECTORY
import platform.windows.FILE_ATTRIBUTE_REPARSE_POINT
import platform.windows.GetFileInformationByHandle
import platform.windows.FILE_ATTRIBUTE_NORMAL
import platform.windows.FILE_SHARE_DELETE
import platform.windows.FILE_SHARE_READ
import platform.windows.FILE_SHARE_WRITE
import platform.windows.FORMAT_MESSAGE_FROM_SYSTEM
import platform.windows.FORMAT_MESSAGE_IGNORE_INSERTS
import platform.windows.FindClose
import platform.windows.FindFirstFileW
import platform.windows.FindNextFileW
import platform.windows.FormatMessageW
import platform.windows.GENERIC_READ
import platform.windows.GENERIC_WRITE
import platform.windows.GetFileAttributesW
import platform.windows.GetFileSizeEx
import platform.windows.GetFinalPathNameByHandleW
import platform.windows.GetTempPathW
import platform.windows.WCHARVar
import platform.windows.GetLastError
import platform.windows.INVALID_FILE_ATTRIBUTES
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.LARGE_INTEGER
import platform.windows.MOVEFILE_REPLACE_EXISTING
import platform.windows.MOVEFILE_WRITE_THROUGH
import platform.windows.MoveFileExW
import platform.windows.OPEN_ALWAYS
import platform.windows.OPEN_EXISTING
import platform.windows.ReadFile
import platform.windows.RemoveDirectoryW
import platform.windows.GetModuleHandleW
import platform.windows.GetProcAddress
import platform.windows.HANDLE
import platform.windows.WIN32_FIND_DATAW
import platform.windows.WriteFile

/**
 * Windows' own file calls, with wide-character paths, so any name reads as written. A file is replaced with POSIX
 * semantics where the system has them (Windows 10 1709 and later, on NTFS), as the JVM's AtomicFiles does: what was
 * there goes even while someone reads it.
 */
internal actual object NativeFiles {
    actual val separator: String = "\\"

    actual fun shown(path: String): String = path.replace('/', '\\')

    actual fun read(path: String): ByteArray = memScoped {
        val file = CreateFileW(path, GENERIC_READ.convert(), SHARE_ALL, null, OPEN_EXISTING.convert(), FILE_ATTRIBUTE_NORMAL.convert(), null)
        if (file == INVALID_HANDLE_VALUE) throw problem(path)
        try {
            val size = alloc<LARGE_INTEGER>()
            if (GetFileSizeEx(file, size.ptr) == 0) throw problem(path)
            val bytes = ByteArray(size.QuadPart.toInt())
            var at = 0
            val got = alloc<DWORDVar>()
            while (at < bytes.size) {
                val ok = bytes.usePinned { ReadFile(file, it.addressOf(at), (bytes.size - at).convert(), got.ptr, null) }
                if (ok == 0) throw problem(path)
                if (got.value == 0u) break
                at += got.value.toInt()
            }
            if (at == bytes.size) bytes else bytes.copyOf(at)
        } finally {
            CloseHandle(file)
        }
    }

    actual fun read(path: String, from: Long, length: Int): ByteArray = memScoped {
        val file = CreateFileW(path, GENERIC_READ.convert(), SHARE_ALL, null, OPEN_EXISTING.convert(), FILE_ATTRIBUTE_NORMAL.convert(), null)
        if (file == INVALID_HANDLE_VALUE) throw problem(path)
        try {
            val start = alloc<LARGE_INTEGER>().apply { QuadPart = from }
            if (platform.windows.SetFilePointerEx(file, start.readValue(), null, platform.windows.FILE_BEGIN.convert()) == 0) throw problem(path)
            val bytes = ByteArray(length)
            var at = 0
            val got = alloc<DWORDVar>()
            while (at < length) {
                val ok = bytes.usePinned { ReadFile(file, it.addressOf(at), (length - at).convert(), got.ptr, null) }
                if (ok == 0) throw problem(path)
                if (got.value == 0u) break
                at += got.value.toInt()
            }
            if (at == length) bytes else bytes.copyOf(at)
        } finally {
            CloseHandle(file)
        }
    }

    actual fun writeWhole(path: String, bytes: ByteArray, flushed: Boolean) = Steps(path, bytes).writeWhole(path, flushed)

    /** [bytes] written whole to [path], by Windows' calls. */
    private class Steps(private val path: String, private val bytes: ByteArray) : WholeSteps<String> {
        override fun beside(target: String, ending: String) = target + ending

        override fun refuseReadOnly(target: String) {
            val attributes = platform.windows.GetFileAttributesW(target)
            if (attributes == platform.windows.INVALID_FILE_ATTRIBUTES || attributes and platform.windows.FILE_ATTRIBUTE_READONLY.convert<UInt>() == 0u) return
            throw FileProblem("$target can't be written: $READ_ONLY")
        }

        override fun make(file: String): Boolean {
            val made = CreateFileW(file, GENERIC_WRITE.convert(), SHARE_ALL, null, platform.windows.CREATE_NEW.convert(), FILE_ATTRIBUTE_NORMAL.convert(), null)
            if (made != INVALID_HANDLE_VALUE) {
                CloseHandle(made)
                return true
            }
            if (GetLastError() == platform.windows.ERROR_FILE_EXISTS.convert<UInt>()) return false
            throw problem(path)
        }

        override fun modified(file: String) = NativeFiles.modified(file)

        override fun now() = memScoped {
            val time = alloc<platform.windows.FILETIME>()
            platform.windows.GetSystemTimeAsFileTime(time.ptr)
            ((time.dwHighDateTime.toLong() shl 32) or time.dwLowDateTime.toLong()) / 10_000 - EPOCH_MILLIS
        }

        override fun write(file: String, flushed: Boolean) = memScoped {
            val to = CreateFileW(file, GENERIC_WRITE.convert(), SHARE_ALL, null, CREATE_ALWAYS.convert(), FILE_ATTRIBUTE_NORMAL.convert(), null)
            if (to == INVALID_HANDLE_VALUE) throw problem(path)
            try {
                var at = 0
                val wrote = alloc<DWORDVar>()
                while (at < bytes.size) {
                    val ok = bytes.usePinned { WriteFile(to, it.addressOf(at), (bytes.size - at).convert(), wrote.ptr, null) }
                    if (ok == 0) throw problem(path)
                    at += wrote.value.toInt()
                }
                if (flushed && platform.windows.FlushFileBuffers(to) == 0) throw problem(path)
            } finally {
                CloseHandle(to)
            }
        }

        override fun rename(from: String, to: String) {
            val file = CreateFileW(from, DELETE_ACCESS, SHARE_ALL, null, OPEN_EXISTING.convert(), FILE_ATTRIBUTE_NORMAL.convert(), null)
            if (file != INVALID_HANDLE_VALUE) {
                val renamed = renameOver(file, to)
                CloseHandle(file)
                if (renamed) return
            }
            if (MoveFileExW(from, to, (MOVEFILE_REPLACE_EXISTING or MOVEFILE_WRITE_THROUGH).convert()) == 0) throw problem(to)
        }

        /** NTFS keeps a rename in its directory, which only a flush of that directory puts on the disk. */
        override fun flushDirectory(target: String) {
            val directory = target.replace('\\', '/').substringBeforeLast('/', ".") + "/"
            val opened = CreateFileW(directory, ADD_FILE, SHARE_ALL, null, OPEN_EXISTING.convert(), BACKUP_SEMANTICS, null)
            // One the person may not open so, or a file system without such directories (a network's), can't be flushed.
            if (opened == INVALID_HANDLE_VALUE) return
            val flushed = platform.windows.FlushFileBuffers(opened) != 0
            val code = GetLastError()
            CloseHandle(opened)
            if (!flushed && code !in UNFLUSHABLE) throw FileProblem(mayNotLast(target, windowsWords(code)))
        }

        override fun drop(file: String) {
            DeleteFileW(file)
        }
    }

    /**
     * Renames the open [file] to [target] with POSIX semantics (FileRenameInfoEx): replacing a file others hold open, so
     * long as they let it be deleted. False where the system or its file system has no such rename.
     */
    private fun renameOver(file: HANDLE?, target: String): Boolean = memScoped {
        val name = target.replace('/', '\\')
        val nameBytes = name.length * 2
        // FILE_RENAME_INFO: its flags, its root directory's handle, the name's length in bytes, then the name.
        val size = NAME_AT + nameBytes + 2
        val info = allocArray<ByteVar>(size)
        for (i in 0 until size) info[i] = 0
        val flags = REPLACE_IF_EXISTS or POSIX_SEMANTICS
        for (i in 0 until 4) info[i] = (flags shr (8 * i)).toByte()
        for (i in 0 until 4) info[16 + i] = (nameBytes shr (8 * i)).toByte()
        name.forEachIndexed { i, c ->
            info[NAME_AT + 2 * i] = c.code.toByte()
            info[NAME_AT + 2 * i + 1] = (c.code shr 8).toByte()
        }
        setFileInformation(file, FILE_RENAME_INFO_EX, info.reinterpret(), size.convert()) != 0
    }

    /**
     * SetFileInformationByHandle taking its class as a number: mingw's headers end its classes before FileRenameInfoEx
     * (22), so Kotlin/Native's enum of them has no such entry and its byValue fails.
     */
    private val setFileInformation by lazy {
        GetProcAddress(GetModuleHandleW("kernel32.dll"), "SetFileInformationByHandle")!!
            .reinterpret<CFunction<(HANDLE?, Int, COpaquePointer?, UInt) -> Int>>()
    }

    actual fun kind(path: String): FileKind? {
        val attributes = GetFileAttributesW(path)
        if (attributes == INVALID_FILE_ATTRIBUTES) return null
        return if (attributes and FILE_ATTRIBUTE_DIRECTORY.convert() != 0u) FileKind.DIRECTORY else FileKind.FILE
    }

    actual fun entries(directory: String): List<NativeEntry> = memScoped {
        val found = alloc<WIN32_FIND_DATAW>()
        val search = FindFirstFileW("$directory/*", found.ptr)
        if (search == INVALID_HANDLE_VALUE) throw problem(directory)
        val out = ArrayList<NativeEntry>()
        try {
            do {
                val name = found.cFileName.toKString()
                if (name == "." || name == "..") continue
                val isDirectory = found.dwFileAttributes and FILE_ATTRIBUTE_DIRECTORY.convert() != 0u
                val size = (found.nFileSizeHigh.toLong() shl 32) or found.nFileSizeLow.toLong()
                val ticks = (found.ftLastWriteTime.dwHighDateTime.toLong() shl 32) or found.ftLastWriteTime.dwLowDateTime.toLong()
                out += NativeEntry(name, if (isDirectory) FileKind.DIRECTORY else FileKind.FILE, if (isDirectory) 0L else size, ticks / 10_000 - EPOCH_MILLIS)
            } while (FindNextFileW(search, found.ptr) != 0)
        } finally {
            FindClose(search)
        }
        out
    }

    actual fun makeDirectories(path: String) {
        if (kind(path) == FileKind.DIRECTORY) return
        FilePath.of(path).parent?.takeIf { it.names.isNotEmpty() }?.let { makeDirectories(it.text) }
        if (CreateDirectoryW(path, null) == 0 && GetLastError() != ERROR_ALREADY_EXISTS.convert<UInt>()) throw problem(path)
    }

    actual fun delete(path: String) {
        val ok = when (kind(path)) {
            null -> return
            FileKind.DIRECTORY -> RemoveDirectoryW(path)
            FileKind.FILE -> DeleteFileW(path)
        }
        if (ok == 0) throw problem(path)
    }

    actual fun copy(from: String, to: String) {
        val temporary = Steps(to, ByteArray(0)).ownBeside(to)
        if (CopyFileW(from, temporary, 0) == 0) {
            // One call reads and writes: a full disk is the copy's, anything else most likely the file's it reads.
            val code = GetLastError()
            val failure = problem(if (code in FULL) to else from, code)
            DeleteFileW(temporary)
            throw failure
        }
        if (MoveFileExW(temporary, to, (MOVEFILE_REPLACE_EXISTING or MOVEFILE_WRITE_THROUGH).convert()) == 0) {
            val failure = problem(to)
            DeleteFileW(temporary)
            throw failure
        }
    }

    actual fun move(from: String, to: String) {
        if (MoveFileExW(from, to, (MOVEFILE_REPLACE_EXISTING or MOVEFILE_WRITE_THROUGH).convert()) == 0) throw problem(from)
    }

    actual fun setModified(path: String, millis: Long) = memScoped {
        val file = CreateFileW(path, platform.windows.FILE_WRITE_ATTRIBUTES.convert(), SHARE_ALL, null, OPEN_EXISTING.convert(), platform.windows.FILE_FLAG_BACKUP_SEMANTICS.convert(), null)
        if (file == INVALID_HANDLE_VALUE) throw problem(path)
        try {
            val ticks = (millis + EPOCH_MILLIS) * 10_000
            val time = alloc<platform.windows.FILETIME>()
            time.dwLowDateTime = (ticks and 0xFFFFFFFFL).convert()
            time.dwHighDateTime = (ticks ushr 32).convert()
            if (platform.windows.SetFileTime(file, null, time.ptr, time.ptr) == 0) throw problem(path)
        } finally {
            CloseHandle(file)
        }
    }

    actual fun size(path: String): Long? = memScoped {
        val found = alloc<WIN32_FIND_DATAW>()
        val search = FindFirstFileW(path, found.ptr)
        if (search == INVALID_HANDLE_VALUE) return null
        FindClose(search)
        if (found.dwFileAttributes and FILE_ATTRIBUTE_DIRECTORY.convert() != 0u) null
        else (found.nFileSizeHigh.toLong() shl 32) or found.nFileSizeLow.toLong()
    }

    actual fun modified(path: String): Long? = memScoped {
        val found = alloc<WIN32_FIND_DATAW>()
        val search = FindFirstFileW(path, found.ptr)
        if (search == INVALID_HANDLE_VALUE) return null
        FindClose(search)
        val ticks = (found.ftLastWriteTime.dwHighDateTime.toLong() shl 32) or found.ftLastWriteTime.dwLowDateTime.toLong()
        ticks / 10_000 - EPOCH_MILLIS
    }

    actual fun realPath(path: String): String = memScoped {
        // Opened for nothing but its name (directories too, by backup semantics): the name the system ends at.
        val opened = CreateFileW(path, 0u, SHARE_ALL, null, OPEN_EXISTING.convert(), BACKUP_SEMANTICS, null)
        if (opened == INVALID_HANDLE_VALUE) throw problem(path)
        try {
            val name = allocArray<WCHARVar>(LONG_PATH)
            val length = GetFinalPathNameByHandleW(opened, name, LONG_PATH.convert(), 0u)
            if (length == 0u || length >= LONG_PATH.toUInt()) throw problem(path)
            val full = name.toKString()
            // \\?\C:\... for a drive, \\?\UNC\server\share\... for a share.
            val plain = if (full.startsWith("\\\\?\\UNC\\")) "\\\\" + full.removePrefix("\\\\?\\UNC\\") else full.removePrefix("\\\\?\\")
            plain.replace('\\', '/')
        } finally {
            CloseHandle(opened)
        }
    }

    actual fun temporaryDirectory(prefix: String): String {
        // The program's own: the system's is one of application data, for a run that has named no product, as a test.
        val base = if (Product.isNamed) TemporaryFiles.within(Product.home()).text else memScoped {
            val buffer = allocArray<WCHARVar>(LONG_PATH)
            val length = GetTempPathW(LONG_PATH.convert(), buffer)
            if (length == 0u || length >= LONG_PATH.toUInt()) throw FileProblem("The system names no directory for temporary files: ${windowsWords(GetLastError())}")
            buffer.toKString().replace('\\', '/').trimEnd('/')
        }
        while (true) {
            val made = "$base/$prefix${kotlin.random.Random.nextLong().toULong().toString(36)}"
            if (CreateDirectoryW(made, null) != 0) return made
            if (GetLastError() != ERROR_ALREADY_EXISTS.convert<UInt>()) throw problem(made)
        }
    }

    actual fun appending(path: String): Appending {
        // Opened for appending alone: each write lands at the end, as the system has it then.
        val opened = CreateFileW(path, APPEND_DATA, SHARE_ALL, null, OPEN_ALWAYS.convert(), FILE_ATTRIBUTE_NORMAL.convert(), null)
        if (opened == INVALID_HANDLE_VALUE) throw problem(path)
        return object : Appending {
            private var file: HANDLE? = opened

            override fun append(text: String) {
                val to = file ?: return
                val bytes = text.encodeToByteArray()
                memScoped {
                    val wrote = alloc<DWORDVar>()
                    var at = 0
                    // Straight to the system, no buffer of the program's own: a crash after it loses nothing.
                    while (at < bytes.size) {
                        val ok = bytes.usePinned { WriteFile(to, it.addressOf(at), (bytes.size - at).convert(), wrote.ptr, null) }
                        if (ok == 0) return close()
                        at += wrote.value.toInt()
                    }
                }
            }

            override fun close() {
                file?.let { CloseHandle(it) }
                file = null
            }
        }
    }

    actual fun stat(path: String): NativeStat? = memScoped {
        val found = alloc<WIN32_FIND_DATAW>()
        val search = FindFirstFileW(path, found.ptr)
        if (search == INVALID_HANDLE_VALUE) {
            val code = GetLastError()
            if (code == ERROR_FILE_NOT_FOUND.convert<UInt>() || code == ERROR_PATH_NOT_FOUND.convert<UInt>()) return null
            throw problem(path)
        }
        FindClose(search)
        statOf(found)
    }

    actual fun listed(directory: String): List<Pair<String, NativeStat>> = memScoped {
        val found = alloc<WIN32_FIND_DATAW>()
        val search = FindFirstFileW("$directory/*", found.ptr)
        if (search == INVALID_HANDLE_VALUE) throw problem(directory)
        val out = ArrayList<Pair<String, NativeStat>>()
        try {
            do {
                val name = found.cFileName.toKString()
                if (name == "." || name == "..") continue
                out += name to statOf(found)
            } while (FindNextFileW(search, found.ptr) != 0)
        } finally {
            FindClose(search)
        }
        out
    }

    /** A link (a reparse point: symbolic link or junction) is neither a file nor a directory here, as the JVM's NOFOLLOW_LINKS reads it. */
    private fun statOf(found: WIN32_FIND_DATAW): NativeStat {
        val attributes = found.dwFileAttributes
        val kind = when {
            attributes and FILE_ATTRIBUTE_REPARSE_POINT.convert() != 0u -> null
            attributes and FILE_ATTRIBUTE_DIRECTORY.convert() != 0u -> FileKind.DIRECTORY
            else -> FileKind.FILE
        }
        val size = if (kind == FileKind.FILE) (found.nFileSizeHigh.toLong() shl 32) or found.nFileSizeLow.toLong() else 0L
        val ticks = (found.ftLastWriteTime.dwHighDateTime.toLong() shl 32) or found.ftLastWriteTime.dwLowDateTime.toLong()
        return NativeStat(kind, size, (ticks - EPOCH_MILLIS * 10_000) * 100)
    }

    actual fun browsed(directory: String): List<NativeBrowsed> = memScoped {
        val found = alloc<WIN32_FIND_DATAW>()
        val search = FindFirstFileW("${directory.trimEnd('/')}/*", found.ptr)
        if (search == INVALID_HANDLE_VALUE) {
            // An empty drive, whose root lists not even itself.
            if (GetLastError() == ERROR_FILE_NOT_FOUND.convert<UInt>() && kind(directory) == FileKind.DIRECTORY) return emptyList()
            throw problem(directory)
        }
        val out = ArrayList<NativeBrowsed>()
        try {
            do {
                val name = found.cFileName.toKString()
                if (name == "." || name == "..") continue
                val attributes = found.dwFileAttributes
                val isDirectory = attributes and FILE_ATTRIBUTE_DIRECTORY.convert() != 0u
                // A link's listing tells of the link itself: the file it leads to is asked.
                val isLink = attributes and FILE_ATTRIBUTE_REPARSE_POINT.convert() != 0u && found.dwReserved0 == SYMBOLIC_LINK
                val linked = if (isLink && !isDirectory) linkedTo("${directory.trimEnd('/')}/$name") else null
                val size = linked?.first ?: ((found.nFileSizeHigh.toLong() shl 32) or found.nFileSizeLow.toLong())
                val ticks = linked?.second ?: ((found.ftLastWriteTime.dwHighDateTime.toLong() shl 32) or found.ftLastWriteTime.dwLowDateTime.toLong())
                val hidden = name.startsWith(".") || attributes and platform.windows.FILE_ATTRIBUTE_HIDDEN.convert() != 0u
                out += NativeBrowsed(name, isDirectory, if (isDirectory) -1L else size, ticks / 10_000 - EPOCH_MILLIS, hidden)
            } while (FindNextFileW(search, found.ptr) != 0)
        } finally {
            FindClose(search)
        }
        out
    }

    /** The size and last change, in Windows' ticks, of the file the link at [path] leads to; null where it leads to nothing. */
    private fun linkedTo(path: String): Pair<Long, Long>? = memScoped {
        val opened = CreateFileW(path, 0u, SHARE_ALL, null, OPEN_EXISTING.convert(), BACKUP_SEMANTICS, null)
        if (opened == INVALID_HANDLE_VALUE) return null
        try {
            val info = alloc<BY_HANDLE_FILE_INFORMATION>()
            if (GetFileInformationByHandle(opened, info.ptr) == 0) return null
            Pair(
                (info.nFileSizeHigh.toLong() shl 32) or info.nFileSizeLow.toLong(),
                (info.ftLastWriteTime.dwHighDateTime.toLong() shl 32) or info.ftLastWriteTime.dwLowDateTime.toLong(),
            )
        } finally {
            CloseHandle(opened)
        }
    }

    actual fun roots(): List<String> {
        val drives = platform.windows.GetLogicalDrives()
        return (0 until 26).filter { drives shr it and 1u != 0u }.map { "${'A' + it}:/" }
    }

    actual fun workingDirectory(): String = memScoped {
        val buffer = allocArray<WCHARVar>(LONG_PATH)
        val length = platform.windows.GetCurrentDirectoryW(LONG_PATH.convert(), buffer)
        if (length == 0u || length >= LONG_PATH.toUInt()) throw problem(".")
        buffer.toKString().replace('\\', '/')
    }

    actual fun sameFile(a: String, b: String): Boolean = identity(a) == identity(b)

    /** The volume and file index naming [path]'s file, links followed: two names of one file have the same. */
    private fun identity(path: String): Triple<UInt, UInt, UInt> = memScoped {
        val opened = CreateFileW(path, 0u, SHARE_ALL, null, OPEN_EXISTING.convert(), BACKUP_SEMANTICS, null)
        if (opened == INVALID_HANDLE_VALUE) throw problem(path)
        try {
            val info = alloc<BY_HANDLE_FILE_INFORMATION>()
            if (GetFileInformationByHandle(opened, info.ptr) == 0) throw problem(path)
            Triple(info.dwVolumeSerialNumber, info.nFileIndexHigh, info.nFileIndexLow)
        } finally {
            CloseHandle(opened)
        }
    }

    actual fun environment(name: String): String? = memScoped { _wgetenv(name.wcstr.ptr)?.toKString() }

    // As the JVM's user.home on Windows: the profile's directory. HOME, where a Unix shell for Windows sets it, is its
    // own path (`/c/Users/...`), which Windows' calls do not read.
    actual fun userHome(): String? = environment("USERPROFILE")

    /** Why the last call failed ([code]), in Windows' words, said of [path]: the file asked for, never one written beside it. */
    private fun problem(path: String, code: UInt = GetLastError()): FileProblem {
        if (code == ERROR_FILE_NOT_FOUND.convert<UInt>() || code == ERROR_PATH_NOT_FOUND.convert<UInt>()) return FileProblem("There is no $path", null, FileProblem.Reason.MISSING, null)
        val reason = if (code == platform.windows.ERROR_ACCESS_DENIED.convert<UInt>()) FileProblem.Reason.DENIED else FileProblem.Reason.OTHER
        val why = windowsWords(code)
        return FileProblem("$path can't be read or written: $why", null, reason, why)
    }

    /** What Windows says of its error [code], in the person's language, without its full stop, as the JVM gives it; the number where it says nothing. */
    internal fun windowsWords(code: UInt): String = memScoped {
        val text = allocArray<WCHARVar>(WORDS)
        val length = FormatMessageW((FORMAT_MESSAGE_FROM_SYSTEM or FORMAT_MESSAGE_IGNORE_INSERTS).convert(), null, code, 0u, text, WORDS.convert(), null)
        val words = if (length > 0u) text.toKString().trim().removeSuffix(".") else ""
        words.ifEmpty { "Windows error $code" }
    }

    private val SHARE_ALL = (FILE_SHARE_READ or FILE_SHARE_WRITE or FILE_SHARE_DELETE).convert<UInt>()
    private const val DELETE_ACCESS = 0x00010000u
    /** FILE_APPEND_DATA: writes go to the file's end. */
    private const val APPEND_DATA = 0x0004u
    /** FILE_ADD_FILE: what flushing a directory asks of it, which whoever writes files there may do. */
    private const val ADD_FILE = 0x0002u
    /** What a file system that flushes no directories answers: ERROR_INVALID_FUNCTION, _ACCESS_DENIED, _INVALID_HANDLE, _NOT_SUPPORTED, _INVALID_PARAMETER. */
    private val UNFLUSHABLE = setOf(1u, 5u, 6u, 50u, 87u)
    /** ERROR_HANDLE_DISK_FULL and ERROR_DISK_FULL. */
    private val FULL = setOf(39u, 112u)
    /** The longest words for an error that are asked for, in UTF-16 units. */
    private const val WORDS = 512
    /** FILE_FLAG_BACKUP_SEMANTICS: a directory opened as a file is. */
    private const val BACKUP_SEMANTICS = 0x02000000u
    /** IO_REPARSE_TAG_SYMLINK: a symbolic link among the entries that stand for something else. */
    private const val SYMBOLIC_LINK = 0xA000000Cu
    /** The longest path Windows names, in UTF-16 units, with its end. */
    private const val LONG_PATH = 32_768
    private const val FILE_RENAME_INFO_EX = 22
    private const val REPLACE_IF_EXISTS = 0x1
    private const val POSIX_SEMANTICS = 0x2

    /** FILE_RENAME_INFO's name, after its flags, its root directory's handle and the name's length, in bytes. */
    private const val NAME_AT = 20

    /** 1601-01-01 to 1970-01-01, which Windows' file times start from, in ms. */
    private const val EPOCH_MILLIS = 11_644_473_600_000L
}
