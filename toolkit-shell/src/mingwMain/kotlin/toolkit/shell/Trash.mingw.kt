@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.UShortVar
import platform.windows.FOF_ALLOWUNDO
import platform.windows.FOF_NOCONFIRMATION
import platform.windows.FOF_NOERRORUI
import platform.windows.FOF_SILENT
import platform.windows.FO_DELETE
import platform.windows.SHFILEOPSTRUCTW
import platform.windows.SHFileOperationW
import platform.windows.WCHARVar

/**
 * The recycle bin through the shell's file operation, `FO_DELETE` with `FOF_ALLOWUNDO` (what Explorer's Delete does, so
 * Restore works), with no dialog of its own. Its path must end in two NULs, so it is written out in UTF-16 here; a path
 * the shell rejects, or a volume with no recycle bin (it would delete for good without FOF_ALLOWUNDO), is false.
 */
internal actual fun moveToSystemTrash(path: String): Boolean = memScoped {
    val windowsPath = path.replace('/', '\\')
    val from = allocArray<UShortVar>(windowsPath.length + 2)
    for (i in windowsPath.indices) from[i] = windowsPath[i].code.toUShort()
    from[windowsPath.length] = 0u
    from[windowsPath.length + 1] = 0u
    val operation = alloc<SHFILEOPSTRUCTW>()
    operation.hwnd = null
    operation.wFunc = FO_DELETE.convert()
    operation.pFrom = from.reinterpret<WCHARVar>()
    operation.pTo = null
    operation.fFlags = (FOF_ALLOWUNDO or FOF_NOCONFIRMATION or FOF_NOERRORUI or FOF_SILENT).convert()
    operation.fAnyOperationsAborted = 0
    SHFileOperationW(operation.ptr) == 0 && operation.fAnyOperationsAborted == 0
}
