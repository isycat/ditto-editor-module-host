@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import platform.Foundation.NSFileManager
import platform.Foundation.NSURL

/** Finder's Trash: `NSFileManager.trashItemAtURL`, which puts the item back where it was from Finder's "Put Back". */
internal actual fun moveToSystemTrash(path: String): Boolean =
    NSFileManager.defaultManager.trashItemAtURL(NSURL.fileURLWithPath(path), resultingItemURL = null, error = null)
