@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.crash

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.windows.CREATE_ALWAYS
import platform.windows.CloseHandle
import platform.windows.CreateFileMappingW
import platform.windows.CreateFileW
import platform.windows.FILETIME
import platform.windows.FILE_ATTRIBUTE_NORMAL
import platform.windows.FILE_MAP_WRITE
import platform.windows.FILE_SHARE_DELETE
import platform.windows.FILE_SHARE_READ
import platform.windows.FILE_SHARE_WRITE
import platform.windows.FileTimeToLocalFileTime
import platform.windows.FileTimeToSystemTime
import platform.windows.GENERIC_READ
import platform.windows.GENERIC_WRITE
import platform.windows.GetCurrentProcessId
import platform.windows.GetExitCodeProcess
import platform.windows.GetLocalTime
import platform.windows.HANDLE
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.LOCKFILE_EXCLUSIVE_LOCK
import platform.windows.LOCKFILE_FAIL_IMMEDIATELY
import platform.windows.LockFileEx
import platform.windows.MapViewOfFile
import platform.windows.OPEN_ALWAYS
import platform.windows.OPEN_EXISTING
import platform.windows.OVERLAPPED
import platform.windows.OpenProcess
import platform.windows.PAGE_READWRITE
import platform.windows.PROCESS_QUERY_LIMITED_INFORMATION
import platform.windows.STILL_ACTIVE
import platform.windows.SYSTEMTIME
import platform.windows.DWORDVar
import platform.windows.UnmapViewOfFile
import platform.windows.UnlockFileEx

// Windows: LockFileEx (as the JVM's FileChannel.lock takes it there), a file mapping, and the system's local time.

internal actual fun processId(): Long = GetCurrentProcessId().toLong()

internal actual fun processAlive(pid: Long): Boolean = memScoped {
    val process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION.convert(), 0, pid.convert()) ?: return false
    try {
        val code = alloc<DWORDVar>()
        GetExitCodeProcess(process, code.ptr) != 0 && code.value == STILL_ACTIVE.convert<UInt>()
    } finally {
        CloseHandle(process)
    }
}

private fun openFile(path: String, disposition: Int): HANDLE? {
    val file = CreateFileW(
        path.replace('/', '\\'), GENERIC_READ.convert<UInt>() or GENERIC_WRITE.convert<UInt>(), FILE_SHARE_READ.convert<UInt>() or FILE_SHARE_WRITE.convert<UInt>() or FILE_SHARE_DELETE.convert<UInt>(),
        null, disposition.convert(), FILE_ATTRIBUTE_NORMAL.convert(), null,
    )
    return file.takeIf { it != INVALID_HANDLE_VALUE }
}

/** The whole file locked for this process alone: a lock another holds fails at once. */
private fun lockWhole(file: HANDLE): Boolean = memScoped {
    val at = alloc<OVERLAPPED>()
    LockFileEx(file, LOCKFILE_EXCLUSIVE_LOCK.convert<UInt>() or LOCKFILE_FAIL_IMMEDIATELY.convert<UInt>(), 0u, UInt.MAX_VALUE, UInt.MAX_VALUE, at.ptr) != 0
}

internal actual fun holdLock(path: String): Long? {
    val file = openFile(path, OPEN_ALWAYS) ?: return null
    if (!lockWhole(file)) {
        CloseHandle(file)
        return null
    }
    return file.toLong()
}

internal actual fun releaseLock(lock: Long) {
    val file: HANDLE = lock.toCPointer()!!
    memScoped { UnlockFileEx(file, 0u, UInt.MAX_VALUE, UInt.MAX_VALUE, alloc<OVERLAPPED>().ptr) }
    CloseHandle(file)
}

internal actual fun lockFree(path: String): Boolean {
    val file = openFile(path, OPEN_EXISTING) ?: return false
    try {
        if (!lockWhole(file)) return false
        memScoped { UnlockFileEx(file, 0u, UInt.MAX_VALUE, UInt.MAX_VALUE, alloc<OVERLAPPED>().ptr) }
        return true
    } finally {
        CloseHandle(file)
    }
}

internal actual fun mapFile(path: String, size: Int): CPointer<ByteVar>? {
    val file = openFile(path, OPEN_ALWAYS) ?: return null
    try {
        // A mapping as long as the file must be grows it to that length.
        val mapping = CreateFileMappingW(file, null, PAGE_READWRITE.convert(), 0u, size.convert(), null) ?: return null
        try {
            return MapViewOfFile(mapping, FILE_MAP_WRITE.convert(), 0u, 0u, size.convert())?.reinterpret()
        } finally {
            // The view keeps the mapping and the file.
            CloseHandle(mapping)
        }
    } finally {
        CloseHandle(file)
    }
}

internal actual fun unmapFile(memory: CPointer<ByteVar>, size: Int) {
    UnmapViewOfFile(memory)
}

internal actual fun localTime(epochMillis: Long?): Pair<String, String> = memScoped {
    val t = alloc<SYSTEMTIME>()
    if (epochMillis == null) {
        GetLocalTime(t.ptr)
    } else {
        // FILETIME counts 100 ns since 1601.
        val ticks = (epochMillis + 11644473600000L) * 10000L
        val utc = alloc<FILETIME>().apply { dwLowDateTime = ticks.toUInt(); dwHighDateTime = (ticks ushr 32).toUInt() }
        val local = alloc<FILETIME>()
        FileTimeToLocalFileTime(utc.ptr, local.ptr)
        FileTimeToSystemTime(local.ptr, t.ptr)
    }
    fun two(n: UShort) = n.toString().padStart(2, '0')
    val year = t.wYear.toString().padStart(4, '0')
    "$year${two(t.wMonth)}${two(t.wDay)}-${two(t.wHour)}${two(t.wMinute)}${two(t.wSecond)}" to
        "$year-${two(t.wMonth)}-${two(t.wDay)} ${two(t.wHour)}:${two(t.wMinute)}:${two(t.wSecond)}"
}

internal actual fun systemName(): String = "Windows"

internal actual fun environment(name: String): String? = memScoped { platform.posix._wgetenv(name.wcstr.ptr)?.toKString() }
