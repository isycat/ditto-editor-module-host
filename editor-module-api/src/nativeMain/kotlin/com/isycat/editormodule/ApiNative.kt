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

internal actual fun localFields(millis: Long): IntArray = memScoped {
    val seconds = alloc<time_tVar>()
    seconds.value = millis / 1000
    val local = alloc<tm>()
    localtime_r(seconds.ptr, local.ptr)
    intArrayOf(local.tm_year + 1900, local.tm_mon + 1, local.tm_mday, local.tm_hour, local.tm_min, local.tm_sec)
}

internal actual fun printError(line: String) {
    fputs(line + "\n", stderr)
    fflush(stderr)
}

/** A native program's SHA-256, the API's own, as a page's. */
actual fun contentHash(bytes: ByteArray): String = sha256Hex(bytes)

