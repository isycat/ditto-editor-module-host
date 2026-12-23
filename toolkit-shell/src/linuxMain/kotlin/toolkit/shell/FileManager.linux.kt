package toolkit.shell

/**
 * A Linux desktop's file manager, by the one its session bus names (org.freedesktop.FileManager1, which Nautilus, Dolphin,
 * Nemo, Caja and Thunar answer), else the directory opened as the desktop opens directories (`xdg-open`), as the JVM's.
 */
internal actual fun showInFileManager(path: String): Boolean {
    if (isDirectory(path)) return open(path)
    val showItems = listOf(
        "dbus-send", "--session", "--print-reply", "--dest=org.freedesktop.FileManager1", "--type=method_call",
        "/org/freedesktop/FileManager1", "org.freedesktop.FileManager1.ShowItems", "array:string:${fileUri(path)}", "string:",
    )
    if (waitFor(showItems) == 0) return true
    val directory = path.substringBeforeLast('/', "").ifEmpty { "/" }
    return open(directory)
}

/**
 * A link or a file opened as the desktop opens it: `xdg-open`, which asks xdg-desktop-portal in a sandbox and the
 * desktop's own opener (GIO's, KDE's) outside one, as the JVM's Desktop does through GIO.
 */
internal actual fun openForPerson(target: String, isLink: Boolean): Boolean = open(target)

/**
 * [target] opened by `xdg-open`, as the person's: started by OwnProcesses' keeper, apart from the program's processes,
 * where it runs (what xdg-open says is then not waited for); else run here, its exit code its answer.
 */
private fun open(target: String): Boolean =
    OwnProcesses.startForPerson(listOf("xdg-open", target)) || waitFor(listOf("xdg-open", target)) == 0

/**
 * [command] started by OwnProcesses' keeper where it runs; else by a shell that leaves it behind (`"$@" &`, in
 * [directory] first where one is named), so it is no child of the program's, as the JVM's Outside starts it.
 */
internal actual fun startForPerson(command: List<String>, directory: String?): Boolean {
    if (command.isEmpty()) return false
    if (OwnProcesses.startForPerson(command, directory)) return true
    return waitFor(leftBehind(command, directory)) == 0
}

/** The shell command that starts [command] in [directory] and leaves it running, its input and output nowhere. */
internal fun leftBehind(command: List<String>, directory: String?): List<String> =
    if (directory == null) listOf("/bin/sh", "-c", "\"\$@\" </dev/null >/dev/null 2>&1 &", "sh") + command
    else listOf("/bin/sh", "-c", "cd -- \"\$0\" || exit 127; \"\$@\" </dev/null >/dev/null 2>&1 &", directory) + command

/** [path] as a `file:` URI, each byte outside the unreserved ones written as %XX, as Java's Path.toUri writes it. */
internal fun fileUri(path: String): String = buildString {
    append("file://")
    for (byte in path.encodeToByteArray()) {
        val c = byte.toInt() and 0xff
        val ch = c.toChar()
        if (ch.isLetterOrDigit() && c < 0x80 || ch in "/-._~!$&'()*+,;=:@") append(ch)
        else append('%').append(c.toString(16).uppercase().padStart(2, '0'))
    }
}
