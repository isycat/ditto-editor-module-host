package toolkit.ui

import kotlin.experimental.ExperimentalNativeApi

internal actual fun ran(command: String): Int = platform.posix.system(command)

@OptIn(ExperimentalNativeApi::class)
internal actual val system: String = when (Platform.osFamily) {
    OsFamily.WINDOWS -> "windows"
    OsFamily.MACOSX -> "macos"
    else -> "linux"
}
