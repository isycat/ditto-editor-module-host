@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import platform.posix.PTHREAD_MUTEX_RECURSIVE
import platform.posix.fflush
import platform.posix.fputs
import platform.posix.gettimeofday
import platform.posix.localtime_r
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock
import platform.posix.pthread_mutexattr_init
import platform.posix.pthread_mutexattr_settype
import platform.posix.pthread_mutexattr_t
import platform.posix.stderr
import platform.posix.time_tVar
import platform.posix.timeval
import platform.posix.tm
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.value

/**
 * The one lock native code of the API holds while it changes what several threads read (the log's entries): a
 * recursive POSIX mutex, so code holding it may take it again. Short work only, as on the JVM.
 */
@PublishedApi
internal val apiLock: pthread_mutex_t = nativeHeap.alloc<pthread_mutex_t>().also { lock ->
    memScoped {
        val attributes = alloc<pthread_mutexattr_t>()
        pthread_mutexattr_init(attributes.ptr)
        pthread_mutexattr_settype(attributes.ptr, PTHREAD_MUTEX_RECURSIVE)
        pthread_mutex_init(lock.ptr, attributes.ptr)
    }
}

internal actual inline fun <T> locked(lock: Any, work: () -> T): T {
    pthread_mutex_lock(apiLock.ptr)
    try {
        return work()
    } finally {
        pthread_mutex_unlock(apiLock.ptr)
    }
}

internal actual fun nowMillis(): Long = memScoped {
    val now = alloc<timeval>()
    gettimeofday(now.ptr, null)
    now.tv_sec * 1000L + now.tv_usec / 1000
}

internal actual fun clockText(millis: Long): String = memScoped {
    val seconds = alloc<time_tVar>()
    seconds.value = millis / 1000
    val local = alloc<tm>()
    localtime_r(seconds.ptr, local.ptr)
    fun two(n: Int) = n.toString().padStart(2, '0')
    "${two(local.tm_hour)}:${two(local.tm_min)}:${two(local.tm_sec)}.${(millis % 1000).toString().padStart(3, '0')}"
}

internal actual fun printError(line: String) {
    fputs(line + "\n", stderr)
    fflush(stderr)
}

/** A native program's SHA-256, the API's own, as a page's. */
actual fun contentHash(bytes: ByteArray): String = sha256Hex(bytes)

