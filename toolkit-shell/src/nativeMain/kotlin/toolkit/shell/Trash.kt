package toolkit.shell

import toolkit.files.FilePath

/**
 * Moves [path] to the system's recycle bin, as a file manager's Delete does and the JVM's `Desktop.moveToTrash`: whether
 * it went. False where the system has none for it (a Linux desktop without GIO's trash, a volume with no recycle bin), and
 * the file is then untouched: deleting it for good is the caller's choice, never this.
 */
fun moveToTrash(path: FilePath): Boolean = moveToSystemTrash(path.text)

/** Each system's own way ([moveToTrash]): Windows' shell, Finder's, and on Linux the desktop's (GIO, which every file manager uses). */
internal expect fun moveToSystemTrash(path: String): Boolean
