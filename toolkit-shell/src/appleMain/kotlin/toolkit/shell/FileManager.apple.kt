package toolkit.shell

import platform.AppKit.NSWorkspace
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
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

/** The person's Documents directory, as Finder names it. */
actual fun documentsDirectory(): FilePath {
    val documents = NSFileManager.defaultManager.URLsForDirectory(NSDocumentDirectory, NSUserDomainMask).firstOrNull() as? NSURL
    return FilePath.of(documents?.path ?: NSHomeDirectory())
}
