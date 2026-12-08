@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.posix.localtime_r
import platform.posix.time_tVar
import platform.posix.tm
import toolkit.files.FilePath

/** The time of day as the console writes it, HH:mm:ss in the computer's own time zone, as the JVM's. */
internal actual fun timeOfDay(millis: Long): String = memScoped {
    val seconds = alloc<time_tVar>()
    seconds.value = millis.floorDiv(1000L)
    val local = alloc<tm>()
    localtime_r(seconds.ptr, local.ptr)
    fun two(value: Int) = value.toString().padStart(2, '0')
    "${two(local.tm_hour)}:${two(local.tm_min)}:${two(local.tm_sec)}"
}

// A native program's interface is one window, its popups layers of it (toolkit.ui's InWindow): a panel let go out of
// it has no window of its own to float in.
internal actual fun pointerOnScreen(): DpOffset? = null

// A native window takes no drops from the system's file manager yet (docs/editor-module-native.md).
internal actual fun Modifier.filesDropped(onDrop: (List<FilePath>) -> Boolean): Modifier = this
