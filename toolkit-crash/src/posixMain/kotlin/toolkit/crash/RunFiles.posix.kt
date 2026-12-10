@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.crash

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.posix.F_SETLK
import platform.posix.F_WRLCK
import platform.posix.MAP_FAILED
import platform.posix.MAP_SHARED
import platform.posix.O_CLOEXEC
import platform.posix.O_CREAT
import platform.posix.O_RDWR
import platform.posix.PROT_READ
import platform.posix.PROT_WRITE
import platform.posix.SEEK_SET
import platform.posix.close
import platform.posix.errno
import platform.posix.EPERM
import platform.posix.fcntl
import platform.posix.flock
import platform.posix.fstat
import platform.posix.ftruncate
import platform.posix.getpid
import platform.posix.kill
import platform.posix.localtime_r
import platform.posix.mmap
import platform.posix.munmap
import platform.posix.open
import platform.posix.stat
import platform.posix.strftime
import platform.posix.time
import platform.posix.time_tVar
import platform.posix.tm
import platform.posix.uname
import platform.posix.utsname

// Linux and macOS: POSIX's record locks (as the JVM's FileChannel.lock takes them), mmap, and the C library's local time.

internal actual fun processId(): Long = getpid().toLong()

internal actual fun processAlive(pid: Long): Boolean = pid > 0 && (kill(pid.toInt(), 0) == 0 || errno == EPERM)

/** The whole file locked for writing: a lock another process holds fails at once. */
private fun lockWhole(descriptor: Int): Boolean = memScoped {
    val whole = alloc<flock>()
    whole.l_type = F_WRLCK.convert()
    whole.l_whence = SEEK_SET.convert()
    whole.l_start = 0
    whole.l_len = 0
    fcntl(descriptor, F_SETLK, whole.ptr) == 0
}

internal actual fun holdLock(path: String): Long? {
    val descriptor = open(path, O_RDWR or O_CREAT or O_CLOEXEC, 420)
    if (descriptor < 0) return null
    if (!lockWhole(descriptor)) {
        close(descriptor)
        return null
    }
    return descriptor.toLong()
}

internal actual fun releaseLock(lock: Long) {
    close(lock.toInt())
}

// A lock taken here is let go as its descriptor closes; a record lock is the process's, so this asks only of others' runs.
internal actual fun lockFree(path: String): Boolean {
    val descriptor = open(path, O_RDWR or O_CLOEXEC)
    if (descriptor < 0) return false
    try {
        return lockWhole(descriptor)
    } finally {
        close(descriptor)
    }
}

internal actual fun mapFile(path: String, size: Int): CPointer<ByteVar>? = memScoped {
    val descriptor = open(path, O_RDWR or O_CREAT or O_CLOEXEC, 420)
    if (descriptor < 0) return null
    try {
        val status = alloc<stat>()
        if (fstat(descriptor, status.ptr) != 0) return null
        if (status.st_size < size && ftruncate(descriptor, size.convert()) != 0) return null
        val memory = mmap(null, size.convert(), PROT_READ or PROT_WRITE, MAP_SHARED, descriptor, 0)
        if (memory == MAP_FAILED || memory == null) null else memory.reinterpret()
    } finally {
        // The mapping keeps the file.
        close(descriptor)
    }
}

internal actual fun unmapFile(memory: CPointer<ByteVar>, size: Int) {
    munmap(memory, size.convert())
}

internal actual fun localTime(epochMillis: Long?): Pair<String, String> = memScoped {
    val seconds = alloc<time_tVar>()
    seconds.value = if (epochMillis != null) (epochMillis / 1000).convert() else time(null)
    val local = alloc<tm>()
    localtime_r(seconds.ptr, local.ptr)
    val text = allocArray<ByteVar>(64)
    strftime(text, 64.convert(), "%Y%m%d-%H%M%S", local.ptr)
    val stamp = text.toKString()
    strftime(text, 64.convert(), "%Y-%m-%d %H:%M:%S", local.ptr)
    stamp to text.toKString()
}

internal actual fun systemName(): String = memScoped {
    val name = alloc<utsname>()
    if (uname(name.ptr) != 0) return "?"
    "${name.sysname.toKString()} ${name.release.toKString()} ${name.machine.toKString()}"
}

internal actual fun environment(name: String): String? = platform.posix.getenv(name)?.toKString()
