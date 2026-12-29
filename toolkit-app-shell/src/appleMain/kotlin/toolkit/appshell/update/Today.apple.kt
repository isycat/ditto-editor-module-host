@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.appshell.update

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import platform.posix.localtime_r
import platform.posix.time
import platform.posix.time_tVar
import platform.posix.tm

internal actual fun dateToday(): String = memScoped {
    val now = alloc<time_tVar>()
    time(now.ptr)
    val day = alloc<tm>()
    localtime_r(now.ptr, day.ptr)
    fun two(number: Int) = number.toString().padStart(2, '0')
    "${day.tm_year + 1900}-${two(day.tm_mon + 1)}-${two(day.tm_mday)}"
}
