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

/** The person's Documents directory, as Finder names it. */
actual fun documentsDirectory(): FilePath {
    val documents = NSFileManager.defaultManager.URLsForDirectory(NSDocumentDirectory, NSUserDomainMask).firstOrNull() as? NSURL
    return FilePath.of(documents?.path ?: NSHomeDirectory())
}
