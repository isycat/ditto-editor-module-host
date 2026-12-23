@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.toKString
import platform.posix._wgetenv
import platform.windows.GetFileAttributesW
import platform.windows.FILE_ATTRIBUTE_DIRECTORY
import platform.windows.INVALID_FILE_ATTRIBUTES
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.wcstr
import toolkit.files.FilePath

/**
 * Explorer shows a file selected in its directory's window (`/select,` and the path in quotes, as one parameter, which is
 * how Explorer reads it), and opens a directory: started apart from the program's processes ([startApart]), as the
 * person's own, which outlives the program.
 */
internal actual fun showInFileManager(path: String): Boolean {
    val windowsPath = path.replace('/', '\\')
    val parameters = if (isDirectory(windowsPath)) "\"$windowsPath\"" else "/select,\"$windowsPath\""
    return startApart("explorer.exe $parameters")
}

/**
 * A link or a file opened as Explorer opens it: ShellExecute's `open` (shell32's ShellExec_RunDLL), the program the
 * system has for the link's or file's kind, run apart from the program's processes ([startApart]): what it opens is the
 * person's and outlives the program. Links are passed unquoted with spaces and quotes percent-encoded, as Windows'
 * `ShellExec_RunDLL` / `ShellExecuteW` rejects quoted URLs.
 */
internal actual fun openForPerson(target: String, isLink: Boolean): Boolean =
    startApart(openCommand(target, isLink))

internal actual val WINDOWS = true

internal actual fun isProgram(path: String): Boolean = toolkit.files.Disk.kind(toolkit.files.FilePath.of(path)) == toolkit.files.FileKind.FILE

/** [command] as one command line ([windowsProgramLine]), started apart from the program's job in [directory]. */
internal actual fun startForPerson(command: List<String>, directory: String?): Boolean {
    val line = try {
        windowsProgramLine(command.first(), command.drop(1), environmentVariable("ComSpec") ?: "cmd.exe")
    } catch (_: IllegalArgumentException) {
        return false
    }
    return startApart(line, directory?.replace('/', '\\'))
}

internal fun openCommand(target: String, isLink: Boolean): String {
    if (isLink) {
        val encoded = target.replace(" ", "%20").replace("\"", "%22")
        return "rundll32.exe shell32.dll,ShellExec_RunDLL $encoded"
    }
    val path = target.replace('/', '\\')
    return if (path.any { it == ' ' || it == '\t' }) "rundll32.exe shell32.dll,ShellExec_RunDLL \"$path\""
    else "rundll32.exe shell32.dll,ShellExec_RunDLL $path"
}

private fun isDirectory(path: String): Boolean {
    val attributes = GetFileAttributesW(path)
    return attributes != INVALID_FILE_ATTRIBUTES && attributes and FILE_ATTRIBUTE_DIRECTORY.convert() != 0u
}

/** `Documents` in the person's profile where they have one, else their profile. */
actual fun documentsDirectory(): FilePath {
    val profile = memScoped { _wgetenv("USERPROFILE".wcstr.ptr)?.toKString() } ?: "C:\\"
    val documents = profile.trimEnd('\\') + "\\Documents"
    return FilePath.of(if (isDirectory(documents)) documents else profile)
}
