@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlin.concurrent.AtomicInt
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import platform.posix.size_tVar
import platform.windows.CREATE_NO_WINDOW
import platform.windows.CREATE_UNICODE_ENVIRONMENT
import platform.windows.CloseHandle
import platform.windows.CreatePipe
import platform.windows.CreateProcessW
import platform.windows.DWORDVar
import platform.windows.DeleteProcThreadAttributeList
import platform.windows.EXTENDED_STARTUPINFO_PRESENT
import platform.windows.FreeEnvironmentStringsW
import platform.windows.GetEnvironmentStringsW
import platform.windows.GetExitCodeProcess
import platform.windows.HANDLE
import platform.windows.HANDLEVar
import platform.windows.HANDLE_FLAG_INHERIT
import platform.windows.INFINITE
import platform.windows.InitializeProcThreadAttributeList
import platform.windows.LPPROC_THREAD_ATTRIBUTE_LIST
import platform.windows.PROCESS_INFORMATION
import platform.windows.PROC_THREAD_ATTRIBUTE_HANDLE_LIST
import platform.windows.ReadFile
import platform.windows.SECURITY_ATTRIBUTES
import platform.windows.STARTF_USESTDHANDLES
import platform.windows.STARTUPINFOEXW
import platform.windows.STILL_ACTIVE
import platform.windows.SetHandleInformation
import platform.windows.TerminateProcess
import platform.windows.UpdateProcThreadAttribute
import platform.windows.WAIT_OBJECT_0
import platform.windows.WCHARVar
import platform.windows.WaitForSingleObject
import platform.windows.WriteFile
import toolkit.files.FilePath

/**
 * Windows: CreateProcessW with three pipes, the child given only its own ends (a handle list, so a child started at the
 * same time on another thread inherits none of them), without a console window. It is in the program's job
 * ([OwnProcesses]), so it ends with the program.
 */
actual class ChildProcess private constructor(
    private val process: HANDLE,
    private val processId: UInt,
    private var input: HANDLE?,
    private var output: HANDLE?,
    private var errors: HANDLE?,
) {
    private val closed = AtomicInt(0)

    actual val id: Long get() = processId.toLong()

    actual fun write(bytes: ByteArray, length: Int): Boolean = memScoped {
        val handle = input ?: return false
        val wrote = alloc<DWORDVar>()
        var done = 0
        while (done < length) {
            val ok = bytes.usePinned { WriteFile(handle, it.addressOf(done), (length - done).convert(), wrote.ptr, null) }
            if (ok == 0) return false
            done += wrote.value.toInt()
        }
        true
    }

    actual fun closeInput() {
        input?.let { CloseHandle(it) }
        input = null
    }

    actual fun read(buffer: ByteArray): Int = readFrom(output, buffer)

    actual fun readErrors(buffer: ByteArray): Int = readFrom(errors, buffer)

    private fun readFrom(handle: HANDLE?, buffer: ByteArray): Int = memScoped {
        if (handle == null || buffer.isEmpty()) return -1
        val read = alloc<DWORDVar>()
        // A pipe whose writer has closed answers ERROR_BROKEN_PIPE: its end.
        val ok = buffer.usePinned { ReadFile(handle, it.addressOf(0), buffer.size.convert(), read.ptr, null) }
        if (ok == 0 || read.value == 0u) -1 else read.value.toInt()
    }

    actual fun waitFor(): Int {
        WaitForSingleObject(process, INFINITE)
        return exitCode ?: -1
    }

    actual val exitCode: Int?
        get() = memScoped {
            if (WaitForSingleObject(process, 0u) != WAIT_OBJECT_0.convert<UInt>()) return null
            val code = alloc<DWORDVar>()
            if (GetExitCodeProcess(process, code.ptr) == 0 || code.value == STILL_ACTIVE.convert<UInt>()) null else code.value.toInt()
        }

    actual fun end() {
        if (exitCode == null) TerminateProcess(process, 1u)
    }

    actual fun close() {
        closeInput()
        output?.let { CloseHandle(it) }
        errors?.let { CloseHandle(it) }
        output = null
        errors = null
        if (closed.compareAndSet(0, 1)) CloseHandle(process)
    }

    actual companion object {
        actual fun start(command: List<String>, directory: FilePath?, environment: Map<String, String>): ChildProcess? {
            if (command.isEmpty()) return null
            val commandLine = windowsCommandLine(command)
            val block = environmentBlock(environment)
            return memScoped {
                val inheritable = alloc<SECURITY_ATTRIBUTES>().apply {
                    nLength = sizeOf<SECURITY_ATTRIBUTES>().convert()
                    bInheritHandle = 1
                }
                val ends = List(6) { alloc<HANDLEVar>() }
                for (i in 0 until 3) {
                    if (CreatePipe(ends[i * 2].ptr, ends[i * 2 + 1].ptr, inheritable.ptr, 0u) == 0) {
                        for (j in 0 until i * 2) CloseHandle(ends[j].value)
                        return null
                    }
                }
                // Each pipe is (read end, write end): the child reads the first and writes the fourth and sixth.
                val childInput = ends[0].value!!; val ownInput = ends[1].value!!
                val ownOutput = ends[2].value!!; val childOutput = ends[3].value!!
                val ownErrors = ends[4].value!!; val childErrors = ends[5].value!!
                for (own in listOf(ownInput, ownOutput, ownErrors)) SetHandleInformation(own, HANDLE_FLAG_INHERIT.convert(), 0u)
                val closeChildEnds = { CloseHandle(childInput); CloseHandle(childOutput); CloseHandle(childErrors) }
                val closeOwnEnds = { CloseHandle(ownInput); CloseHandle(ownOutput); CloseHandle(ownErrors) }

                val handles = allocArray<HANDLEVar>(3)
                handles[0] = childInput; handles[1] = childOutput; handles[2] = childErrors
                val size = alloc<size_tVar>()
                InitializeProcThreadAttributeList(null, 1u, 0u, size.ptr)
                val attributes: LPPROC_THREAD_ATTRIBUTE_LIST = allocArray<kotlinx.cinterop.ByteVar>(size.value.toInt()).reinterpret()
                if (InitializeProcThreadAttributeList(attributes, 1u, 0u, size.ptr) == 0) {
                    closeChildEnds(); closeOwnEnds(); return null
                }
                try {
                    if (UpdateProcThreadAttribute(attributes, 0u, PROC_THREAD_ATTRIBUTE_HANDLE_LIST.convert(), handles, (3 * sizeOf<HANDLEVar>()).convert(), null, null) == 0) {
                        closeChildEnds(); closeOwnEnds(); return null
                    }
                    val startup = alloc<STARTUPINFOEXW>()
                    startup.StartupInfo.cb = sizeOf<STARTUPINFOEXW>().convert()
                    startup.StartupInfo.dwFlags = STARTF_USESTDHANDLES.convert()
                    startup.StartupInfo.hStdInput = childInput
                    startup.StartupInfo.hStdOutput = childOutput
                    startup.StartupInfo.hStdError = childErrors
                    startup.lpAttributeList = attributes
                    val writable = allocArray<WCHARVar>(commandLine.length + 1)
                    commandLine.forEachIndexed { i, c -> writable[i] = c.code.convert() }
                    writable[commandLine.length] = 0u
                    val environmentChars = allocArray<UShortVar>(block.length)
                    block.forEachIndexed { i, c -> environmentChars[i] = c.code.convert() }
                    val started = alloc<PROCESS_INFORMATION>()
                    val flags = (CREATE_NO_WINDOW or CREATE_UNICODE_ENVIRONMENT or EXTENDED_STARTUPINFO_PRESENT).convert<UInt>()
                    val ok = CreateProcessW(
                        null, writable, null, null, 1, flags, environmentChars, directory?.text?.replace('/', '\\'),
                        startup.StartupInfo.ptr, started.ptr,
                    ) != 0
                    closeChildEnds()
                    if (!ok) {
                        closeOwnEnds(); return null
                    }
                    CloseHandle(started.hThread)
                    ChildProcess(started.hProcess!!, started.dwProcessId, ownInput, ownOutput, ownErrors)
                } finally {
                    DeleteProcThreadAttributeList(attributes)
                }
            }
        }

        /** This program's environment with [over] set over it, as CreateProcessW takes it: `NAME=value\0` each, sorted, and a closing `\0`. */
        private fun environmentBlock(over: Map<String, String>): String {
            val own = ownEnvironment()
            val names = over.keys.map { it.uppercase() }.toSet()
            val lines = own.filter { line -> line.substring(0, line.indexOf('=', 1).coerceAtLeast(0)).uppercase() !in names } +
                over.map { (name, value) -> "$name=$value" }
            return lines.sortedBy { it.substringBefore('=').uppercase() }.joinToString("") { "$it\u0000" } + "\u0000"
        }

        /** This program's environment, `NAME=value` each (the drive entries `=C:=...` among them). */
        private fun ownEnvironment(): List<String> {
            val block: CPointer<UShortVar> = GetEnvironmentStringsW()?.reinterpret() ?: return emptyList()
            try {
                val lines = mutableListOf<String>()
                var at = 0
                while (block[at] != 0.toUShort()) {
                    val line = StringBuilder()
                    while (block[at] != 0.toUShort()) line.append(block[at++].toInt().toChar())
                    lines += line.toString()
                    at++
                }
                return lines
            } finally {
                FreeEnvironmentStringsW(block.reinterpret())
            }
        }
    }
}
