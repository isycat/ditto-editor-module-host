@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import platform.posix.fflush
import platform.posix.fputs
import platform.posix.localtime_r
import platform.posix.stderr
import platform.posix.time_tVar
import platform.posix.tm
import kotlinx.cinterop.value

/**
 * The one lock native code of the API holds while it changes what several threads read: reentrant, so code holding it may
 * take it again. Short work only, as on the JVM.
 */
@PublishedApi
internal val apiLock: SynchronizedObject = SynchronizedObject()

internal actual inline fun <T> locked(lock: Any, work: () -> T): T = synchronized(apiLock, work)

@OptIn(kotlin.time.ExperimentalTime::class)
internal actual fun nowMillis(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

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

