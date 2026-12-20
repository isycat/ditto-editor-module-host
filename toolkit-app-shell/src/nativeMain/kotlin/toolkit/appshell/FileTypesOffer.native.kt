package toolkit.appshell

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import toolkit.files.FilePath
import toolkit.shell.ChildProcess
import kotlin.coroutines.CoroutineContext

internal actual val offerContext: CoroutineContext get() = Dispatchers.IO

/** This system's native file-type registrar (Windows registry, Linux XDG MIME/desktop, macOS LaunchServices), or null where unsupported. */
fun nativeFileTypesSystem(): FileTypesSystem? = platformFileTypesSystem()

/** The native launcher executable to register as file opener (`TOOLKIT_SINGLE_FILE`, else the installed executable; null from build trees). */
fun nativeLauncherFile(): FilePath? = platformLauncherFile()

internal expect fun platformFileTypesSystem(): FileTypesSystem?

internal expect fun platformLauncherFile(): FilePath?

/** Runs [command] with no stdin and returns `(exitCode, combinedOutput)`, or null if the executable could not start. */
internal fun runCommandOutput(command: List<String>): Pair<Int, String>? {
    val process = ChildProcess.start(command) ?: return null
    try {
        process.closeInput()
        val out = StringBuilder()
        val buf = ByteArray(4096)
        while (true) {
            val n = process.read(buf)
            if (n <= 0) break
            out.append(buf.decodeToString(0, n))
        }
        while (true) {
            val n = process.readErrors(buf)
            if (n <= 0) break
            out.append(buf.decodeToString(0, n))
        }
        val exit = process.waitFor()
        return exit to out.toString()
    } finally {
        process.close()
    }
}
