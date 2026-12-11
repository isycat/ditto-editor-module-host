package toolkit.shell

/**
 * The desktop's trash through `gio trash`, which GIO answers with the freedesktop.org Trash specification: the home
 * trash, or the volume's own for a file on another volume, with its `.trashinfo`, as Nautilus, Dolphin and the JVM's
 * `Desktop.moveToTrash` all do. Exit 0 is moved; anything else leaves the file where it was.
 */
internal actual fun moveToSystemTrash(path: String): Boolean = waitFor(listOf("gio", "trash", "--", path)) == 0
