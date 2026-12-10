@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class)

package toolkit.libraries

import kotlin.coroutines.EmptyCoroutineContext
import kotlin.native.CpuArchitecture
import kotlin.native.OsFamily
import kotlin.native.Platform
import kotlinx.coroutines.runBlocking
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.NativeFileStore
import toolkit.files.programDirectory

actual object NativeLibraries {
    actual fun platform(): String = "$system-" + when (Platform.cpuArchitecture) {
        CpuArchitecture.X64 -> "x86_64"
        CpuArchitecture.ARM64 -> "aarch64"
        else -> Platform.cpuArchitecture.name.lowercase()
    }

    actual fun fileName(name: String): String = libraryFileName(system, name)

    /**
     * The file of the library called [name] (as [fileName] names it) in the program's own directory, where packaging puts a
     * native program's libraries, as a packaged JVM app's launcher names its directory; null where it is not there.
     */
    fun file(name: String): FilePath? {
        val file = programDirectory()?.resolve(fileName(name)) ?: return null
        return file.takeIf { isFile(it.text) }
    }

    private val system: String
        get() = when (Platform.osFamily) {
            OsFamily.WINDOWS -> "windows"
            OsFamily.MACOSX -> "macos"
            else -> "linux"
        }
}

/** Whether [path] is a file: the loader is given only files that are there, so its failure means the file itself. */
internal fun isFile(path: String): Boolean = runBlocking { files.kind(FilePath.of(path)) } == FileKind.FILE

/** The files, read on the calling thread: a load is the caller's own blocking call. */
private val files = NativeFileStore(EmptyCoroutineContext)
