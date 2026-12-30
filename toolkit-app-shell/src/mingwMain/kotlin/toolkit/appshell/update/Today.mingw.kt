@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.appshell.update

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import platform.windows.GetLocalTime
import platform.windows.SYSTEMTIME

internal actual fun dateToday(): String = memScoped {
    val now = alloc<SYSTEMTIME>()
    GetLocalTime(now.ptr)
    fun two(number: UShort) = number.toString().padStart(2, '0')
    "${now.wYear}-${two(now.wMonth)}-${two(now.wDay)}"
}
