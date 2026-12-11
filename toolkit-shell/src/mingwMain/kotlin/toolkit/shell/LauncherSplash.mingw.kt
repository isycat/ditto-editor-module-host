@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.wcstr
import platform.posix._wgetenv
import platform.windows.CloseHandle
import platform.windows.CreateFileW
import platform.windows.DWORDVar
import platform.windows.GENERIC_WRITE
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.OPEN_EXISTING
import platform.windows.WriteFile

/** The launcher's pipe [named] (single.c), opened to write; null where it is taken or gone. */
internal actual fun connectClaim(named: String): Long? {
    val handle = CreateFileW(named, GENERIC_WRITE.convert(), 0u, null, OPEN_EXISTING.convert(), 0u, null)
    return if (handle == null || handle == INVALID_HANDLE_VALUE) null else handle.toLong()
}

internal actual fun writeClaim(claim: Long, what: String) {
    val handle = claim.toCPointer<platform.windows.HANDLEVar>()?.let { it } ?: return
    val bytes = what.encodeToByteArray()
    memScoped {
        val written = alloc<DWORDVar>()
        bytes.usePinned { WriteFile(handle, it.addressOf(0), bytes.size.convert(), written.ptr, null) }
    }
    CloseHandle(handle)
}

internal actual fun environmentVariable(name: String): String? = memScoped { _wgetenv(name.wcstr.ptr)?.toKString() }
