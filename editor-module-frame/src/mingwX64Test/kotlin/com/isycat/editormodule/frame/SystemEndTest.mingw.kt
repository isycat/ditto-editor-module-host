@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.awaitCancellation
import platform.windows.FindWindowExW
import platform.windows.GetModuleFileNameW
import platform.windows.GetWindowThreadProcessId
import platform.windows.HWND
import platform.windows.IsWindowVisible
import platform.windows.SMTO_NORMAL
import platform.windows.SendMessageTimeoutW
import platform.windows.WCHARVar
import platform.windows.WM_ENDSESSION
import platform.windows.WM_QUERYENDSESSION
import toolkit.files.FilePath
import toolkit.shell.ChildProcess

internal actual val ASKS = true
internal actual val ENDS_UNHEARD = true
internal actual val SIGNALS = false
internal actual val REPORTS = true

internal actual fun testProgram(): String = memScoped {
    val buffer = allocArray<WCHARVar>(32768)
    check(GetModuleFileNameW(null, buffer, 32768u) > 0u) { "no program file" }
    buffer.toKString()
}

/** As Windows does at a log-off: asks the window, then tells it, that the session ends or that it does not. */
internal actual fun endSession(child: ChildProcess, directory: FilePath) {
    val window = checkNotNull(windowOf(child.id.toUInt())) { "the program has no window" }
    val may = send(window, WM_QUERYENDSESSION, 0u)
    send(window, WM_ENDSESSION, if (may != 0uL) 1u else 0u)
}

internal fun windowOf(process: UInt): HWND? = memScoped {
    var window: HWND? = null
    val owner = alloc<UIntVar>()
    while (true) {
        window = FindWindowExW(null, window, null, null) ?: return null
        GetWindowThreadProcessId(window, owner.ptr)
        if (owner.value == process && IsWindowVisible(window) != 0) return window
    }
    @Suppress("UNREACHABLE_CODE")
    null
}

private fun send(window: HWND, message: Int, wParam: ULong): ULong = memScoped {
    val answer = alloc<ULongVar>()
    val sent = SendMessageTimeoutW(window, message.toUInt(), wParam, LOGOFF, SMTO_NORMAL.toUInt(), 10_000u, answer.ptr)
    check(sent != 0L) { "the window did not answer message $message" }
    answer.value
}

/** ENDSESSION_LOGOFF. */
private const val LOGOFF = -0x80000000L

internal actual fun terminate(child: ChildProcess): Unit = error("Windows has no signals")

internal actual suspend fun whileWaiting(directory: FilePath): Unit = awaitCancellation()
