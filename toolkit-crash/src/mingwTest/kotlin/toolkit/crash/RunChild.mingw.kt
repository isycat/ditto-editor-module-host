@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.crash

import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.windows.CloseHandle
import platform.windows.CreateProcessW
import platform.windows.GetExitCodeProcess
import platform.windows.GetModuleFileNameW
import platform.windows.INFINITE
import platform.windows.PROCESS_INFORMATION
import platform.windows.STARTUPINFOW
import platform.windows.SetEnvironmentVariableW
import platform.windows.WCHARVar
import platform.windows.WaitForSingleObject

internal actual fun runChild(mode: String, directory: String): Pair<Long, Int> = memScoped {
    SetEnvironmentVariableW(CrashChild.CHILD, mode)
    SetEnvironmentVariableW(CrashChild.DIRECTORY, directory)
    try {
        val buffer = allocArray<WCHARVar>(32768)
        check(GetModuleFileNameW(null, buffer, 32768u) > 0u) { "no program file" }
        val program = buffer.toKString()
        val startup = alloc<STARTUPINFOW>().apply { cb = sizeOf().convert() }
        val process = alloc<PROCESS_INFORMATION>()
        val command = "\"$program\" --ktest_filter=toolkit.crash.CrashChild.*"
        check(CreateProcessW(program, command.wcstr.ptr, null, null, 0, 0u, null, null, startup.ptr, process.ptr) != 0) { "$program did not start" }
        WaitForSingleObject(process.hProcess, INFINITE)
        val code = alloc<UIntVar>()
        GetExitCodeProcess(process.hProcess, code.ptr)
        CloseHandle(process.hThread)
        CloseHandle(process.hProcess)
        process.dwProcessId.toLong() to code.value.toInt()
    } finally {
        SetEnvironmentVariableW(CrashChild.CHILD, null)
        SetEnvironmentVariableW(CrashChild.DIRECTORY, null)
    }
}

private fun STARTUPINFOW.sizeOf(): Long = kotlinx.cinterop.sizeOf<STARTUPINFOW>()
