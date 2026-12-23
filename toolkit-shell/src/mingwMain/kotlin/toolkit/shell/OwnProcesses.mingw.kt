@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import platform.windows.AssignProcessToJobObject
import platform.windows.CREATE_BREAKAWAY_FROM_JOB
import platform.windows.CREATE_NO_WINDOW
import platform.windows.CloseHandle
import platform.windows.CreateJobObjectW
import platform.windows.CreateProcessW
import platform.windows.ERROR_ACCESS_DENIED
import platform.windows.GetCurrentProcess
import platform.windows.GetLastError
import platform.windows.JOBOBJECT_EXTENDED_LIMIT_INFORMATION
import platform.windows.JOB_OBJECT_LIMIT_BREAKAWAY_OK
import platform.windows.JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
import platform.windows.JobObjectExtendedLimitInformation
import platform.windows.PROCESS_INFORMATION
import platform.windows.STARTUPINFOW
import platform.windows.SetInformationJobObject
import platform.windows.WCHARVar

/**
 * A job of the program's own that it puts itself in: every process it starts is in it too, and the system ends them all
 * once the program's process ends, which closes its one handle to the job. What [Outside] starts for the person breaks
 * away from it ([startApart]).
 */
actual object OwnProcesses {
    private var contained = false

    actual fun contain() {
        if (contained) return
        contained = true
        memScoped {
            val job = CreateJobObjectW(null, null) ?: return
            val limits = alloc<JOBOBJECT_EXTENDED_LIMIT_INFORMATION>()
            limits.BasicLimitInformation.LimitFlags = (JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE or JOB_OBJECT_LIMIT_BREAKAWAY_OK).convert()
            if (SetInformationJobObject(job, JobObjectExtendedLimitInformation, limits.ptr, sizeOf<JOBOBJECT_EXTENDED_LIMIT_INFORMATION>().convert()) == 0) return
            // The handle stays open as long as the process runs: its closing, as the process ends, ends the job's processes.
            AssignProcessToJobObject(job, GetCurrentProcess())
        }
    }
}

/**
 * Starts [commandLine] apart from the program's job ([OwnProcesses]), so it outlives the program, in [directory] (the
 * program's own where null): without a console window, as the person's own program. True once it started.
 */
internal fun startApart(commandLine: String, directory: String? = null): Boolean = memScoped {
    val writable = allocArray<WCHARVar>(commandLine.length + 1)
    commandLine.forEachIndexed { i, c -> writable[i] = c.code.convert() }
    writable[commandLine.length] = 0u
    val startup = alloc<STARTUPINFOW>()
    startup.cb = sizeOf<STARTUPINFOW>().convert()
    val started = alloc<PROCESS_INFORMATION>()
    val flags = CREATE_NO_WINDOW.convert<UInt>()
    // Out of the job where it lets one go; where a job the program was started in does not, as part of it.
    val ok = CreateProcessW(null, writable, null, null, 0, flags or CREATE_BREAKAWAY_FROM_JOB.convert(), null, directory, startup.ptr, started.ptr) != 0 ||
        (GetLastError() == ERROR_ACCESS_DENIED.convert<UInt>() && CreateProcessW(null, writable, null, null, 0, flags, null, directory, startup.ptr, started.ptr) != 0)
    if (ok) {
        CloseHandle(started.hProcess)
        CloseHandle(started.hThread)
    }
    ok
}
