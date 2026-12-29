@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.crash

import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.windows.CloseHandle
import platform.windows.DWORDVar
import platform.windows.CreateProcessW
import platform.windows.GetExitCodeProcess
import platform.windows.GetModuleFileNameW
import platform.windows.INFINITE
import platform.windows.PROCESS_INFORMATION
import platform.windows.STARTUPINFOW
import platform.windows.SetEnvironmentVariableW
import platform.windows.TerminateProcess
import platform.windows.WAIT_OBJECT_0
import platform.windows.WCHARVar
import platform.windows.WaitForSingleObject

internal actual fun runChild(mode: String, directory: String): Pair<Long, Int> = memScoped {
    val buffer = allocArray<WCHARVar>(32768)
    check(GetModuleFileNameW(null, buffer, 32768u) > 0u) { "no program file" }
    runProgram(buffer.toKString(), "--ktest_filter=toolkit.crash.CrashChild.*", mapOf(CrashChild.CHILD to mode, CrashChild.DIRECTORY to directory))
}

/** Runs [program] with [arguments] and [environment] added to this process's; its process id and exit status. One that runs on for two minutes is ended. */
internal fun runProgram(program: String, arguments: String, environment: Map<String, String>): Pair<Long, Int> = memScoped {
    environment.forEach { (name, value) -> SetEnvironmentVariableW(name, value) }
    try {
        val startup = alloc<STARTUPINFOW>().apply { cb = kotlinx.cinterop.sizeOf<STARTUPINFOW>().convert() }
        val process = alloc<PROCESS_INFORMATION>()
        check(CreateProcessW(program, "\"$program\" $arguments".wcstr.ptr, null, null, 0, 0u, null, null, startup.ptr, process.ptr) != 0) { "$program did not start" }
        val ended = WaitForSingleObject(process.hProcess, 120_000u) == WAIT_OBJECT_0
        if (!ended) {
            TerminateProcess(process.hProcess, 1u)
            WaitForSingleObject(process.hProcess, INFINITE)
        }
        val code = alloc<DWORDVar>()
        GetExitCodeProcess(process.hProcess, code.ptr)
        CloseHandle(process.hThread)
        CloseHandle(process.hProcess)
        check(ended) { "$program did not end" }
        process.dwProcessId.toLong() to code.value.toInt()
    } finally {
        environment.keys.forEach { SetEnvironmentVariableW(it, null) }
    }
}
