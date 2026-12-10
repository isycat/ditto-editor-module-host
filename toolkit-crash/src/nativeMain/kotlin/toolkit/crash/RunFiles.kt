@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.crash

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer

// What a native run's session needs of the system, each system's own (posixMain, mingwMain): the run's lock, its
// breadcrumbs' file mapped into memory, the process, and the local time reports are named by.

/** This process's id. */
internal expect fun processId(): Long

/** Whether a process [pid] is running now. */
internal expect fun processAlive(pid: Long): Boolean

/** An exclusive lock on the file [path], made where it is not there, held until [releaseLock] or the process ends; null where it is held already. */
internal expect fun holdLock(path: String): Long?

internal expect fun releaseLock(lock: Long)

/** Whether no process holds the lock on [path] ([holdLock]), which a run holds for its life. */
internal expect fun lockFree(path: String): Boolean

/** The file [path], made [size] bytes long where it is shorter, mapped into memory and shared with the file; null where it cannot be. */
internal expect fun mapFile(path: String, size: Int): CPointer<ByteVar>?

internal expect fun unmapFile(memory: CPointer<ByteVar>, size: Int)

/**
 * The local time [epochMillis] (ms since 1970; now where null), as reports' directories are named (`20261210-224932`)
 * and as reports say it (`2026-12-10 22:49:32`).
 */
internal expect fun localTime(epochMillis: Long? = null): Pair<String, String>

/** The system, as a report names it: `Linux 6.8.0 x86_64`, `Windows 10.0.26100`. */
internal expect fun systemName(): String

/** The environment variable [name], or null. */
internal expect fun environment(name: String): String?
