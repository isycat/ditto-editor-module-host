@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.posix.localtime_r
import platform.posix.time_tVar
import platform.posix.tm
import kotlin.experimental.ExperimentalNativeApi

// A native window hears of a change to its state from any thread (OwnWindow.visible is set so too).
internal actual suspend fun <T> onInterfaceThread(work: suspend () -> T): T = work()

@OptIn(ExperimentalNativeApi::class)
internal actual val systemName: String = when (Platform.osFamily) {
    OsFamily.WINDOWS -> "Windows"
    OsFamily.MACOSX -> "Mac OS X"
    else -> "Linux"
}

internal actual fun minuteOf(millis: Long): String = memScoped {
    val seconds = alloc<time_tVar>()
    seconds.value = millis.floorDiv(1000L)
    val local = alloc<tm>()
    localtime_r(seconds.ptr, local.ptr)
    fun two(value: Int) = value.toString().padStart(2, '0')
    "${(local.tm_year + 1900).toString().padStart(4, '0')}-${two(local.tm_mon + 1)}-${two(local.tm_mday)} ${two(local.tm_hour)}:${two(local.tm_min)}"
}
