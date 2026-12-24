@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.files

import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import platform.linux.RLIMIT_FSIZE
import platform.linux.getrlimit
import platform.linux.rlimit
import platform.linux.setrlimit

internal actual fun limitFileSize(bytes: ULong): ULong = memScoped {
    val limit = alloc<rlimit>()
    check(getrlimit(RLIMIT_FSIZE.convert(), limit.ptr) == 0)
    val before = limit.rlim_cur
    limit.rlim_cur = bytes
    check(setrlimit(RLIMIT_FSIZE.convert(), limit.ptr) == 0)
    before
}
