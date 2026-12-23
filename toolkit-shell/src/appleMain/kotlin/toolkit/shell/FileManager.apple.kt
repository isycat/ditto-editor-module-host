package toolkit.shell

import platform.AppKit.NSWorkspace
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSTask
import platform.Foundation.waitUntilExit
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import toolkit.files.FilePath

/** Finder shows a file selected in its directory's window, and opens a directory, as `open -R` and `open` do. */
internal actual fun showInFileManager(path: String): Boolean {
    val url = NSURL.fileURLWithPath(path)
    if (isDirectory(path)) return NSWorkspace.sharedWorkspace.openURL(url)
    NSWorkspace.sharedWorkspace.activateFileViewerSelectingURLs(listOf(url))
    return true
}

/** A link or a file opened as Finder opens it: NSWorkspace's `openURL`, the application the system has for its kind. */
internal actual fun openForPerson(target: String, isLink: Boolean): Boolean {
    val url = (if (isLink) NSURL.URLWithString(target.replace(" ", "%20")) else NSURL.fileURLWithPath(target)) ?: return false
    return NSWorkspace.sharedWorkspace.openURL(url)
}

/**
 * [command] started by OwnProcesses' keeper where it runs; else by Foundation's NSTask running a shell that leaves it
 * behind (`"$@" &`, in [directory] first where one is named), so it is no child of the program's.
 */
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
internal actual fun startForPerson(command: List<String>, directory: String?): Boolean {
    if (command.isEmpty()) return false
    if (OwnProcesses.startForPerson(command, directory)) return true
    val script = if (directory == null) "\"\$@\" </dev/null >/dev/null 2>&1 &" else "cd -- \"\$0\" || exit 127; \"\$@\" </dev/null >/dev/null 2>&1 &"
    val task = NSTask()
    task.executableURL = NSURL.fileURLWithPath("/bin/sh")
    task.arguments = listOf("-c", script, directory ?: "sh") + command
    if (!task.launchAndReturnError(null)) return false
    task.waitUntilExit()
    return task.terminationStatus == 0
}

/** The person's Documents directory, as Finder names it. */
actual fun documentsDirectory(): FilePath {
    val documents = NSFileManager.defaultManager.URLsForDirectory(NSDocumentDirectory, NSUserDomainMask).firstOrNull() as? NSURL
    return FilePath.of(documents?.path ?: NSHomeDirectory())
}
