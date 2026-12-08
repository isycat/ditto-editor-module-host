package toolkit.shell

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Ole32
import java.nio.file.Files
import java.nio.file.Path

/**
 * Shows a file in the system's file manager, as "Show in Explorer" and "Reveal in Finder" do: a file selected in its
 * directory's window, a directory opened. Windows' shell selects it itself (SHOpenFolderAndSelectItems, in shell32), macOS's
 * Finder by `open -R`, and on Linux the file manager the desktop names on its session bus (org.freedesktop.FileManager1,
 * which Nautilus, Dolphin, Nemo, Caja and Thunar answer), else the directory opened as the desktop opens directories. Only
 * Windows loads JNA or calls into the system here (its shell, else Explorer started by ShellExecuteW with parameters
 * written as Explorer reads them); what the others start goes through [Outside].
 */
internal object FileManager {
    private val os = System.getProperty("os.name").orEmpty()
    private val windows = os.startsWith("Windows")
    private val mac = os.startsWith("Mac")

    /** The longest a program asked to show a file is waited for to say whether it did, seconds. */
    private const val WAIT_SECONDS = 10L

    /** Shows [path]: true once the system took it, false where nothing could show it. */
    fun show(path: Path): Boolean {
        val target = path.toAbsolutePath().normalize()
        if (Files.isDirectory(target)) return openDirectory(target)
        return when {
            windows -> select(target) || explorerSelect(target)
            mac -> Outside.waitFor(listOf("open", "-R", target.toString()), WAIT_SECONDS) == 0
            else -> Outside.waitFor(linuxShowItems(target), WAIT_SECONDS) == 0 || target.parent?.let(::openDirectory) == true
        }
    }

    /**
     * What Explorer is given to select [file] in its directory's window: `/select,` and the path in quotes, as one parameter.
     * It goes to Explorer as written (ShellExecuteW, in UTF-16), not through Java's quoting of a command's arguments,
     * which would quote the whole parameter (`"/select,C:\My Games\a.env"`) rather than the path, as `/select,` takes it.
     * A Windows path holds no `"`, so quoting it whole is enough for spaces, commas and any letters.
     */
    fun explorerSelectParameters(file: String): String = "/select,\"$file\""

    /** What asks a Linux desktop's file manager to show [file] selected, by its session bus. */
    fun linuxShowItems(file: Path): List<String> = listOf(
        "dbus-send", "--session", "--print-reply", "--dest=org.freedesktop.FileManager1", "--type=method_call",
        "/org/freedesktop/FileManager1", "org.freedesktop.FileManager1.ShowItems", "array:string:${file.toUri()}", "string:",
    )

    /** Opens [dir] in the file manager: as the system opens it, else by the file manager's own program. */
    private fun openDirectory(dir: Path): Boolean {
        if (Outside.desktopOpen(dir)) return true
        val command = when {
            windows -> listOf("explorer.exe", dir.toString())
            mac -> listOf("open", dir.toString())
            else -> listOf("xdg-open", dir.toString())
        }
        // Explorer says nothing useful by its exit code; that it started is all there is to know.
        val code = Outside.waitFor(command, WAIT_SECONDS) ?: return false
        return windows || code == 0
    }

    /** Selects [file] in its directory's Explorer window, on a thread of its own in a COM apartment as the shell asks. */
    private fun select(file: Path): Boolean {
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val thread = Thread({
            val initialised = Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_APARTMENTTHREADED).toInt() >= 0
            try {
                val shell = Native.load("shell32", Shell::class.java)
                val item = shell.ILCreateFromPathW(WString(file.toString())) ?: return@Thread
                try {
                    done.set(shell.SHOpenFolderAndSelectItems(item, 0, null, 0) >= 0)
                } finally {
                    shell.ILFree(item)
                }
            } catch (_: Throwable) {
                // No shell32 to call, or no item for the path: Explorer's own program is tried instead.
            } finally {
                if (initialised) Ole32.INSTANCE.CoUninitialize()
            }
        }, "show file")
        thread.isDaemon = true
        thread.start()
        thread.join(WAIT_SECONDS * 1000)
        return done.get()
    }

    /** Asks Explorer to select [file], by [explorerSelectParameters]: true once it was started. */
    private fun explorerSelect(file: Path): Boolean = try {
        val shell = Native.load("shell32", Shell::class.java)
        val started = shell.ShellExecuteW(null, WString("open"), WString("explorer.exe"), WString(explorerSelectParameters(file.toString())), null, SW_SHOWNORMAL)
        // ShellExecute answers a number above 32 once it started the program, an error code at or below it otherwise.
        (started?.let(Pointer::nativeValue) ?: 0L) > 32
    } catch (_: Throwable) {
        false
    }

    /** ShellExecute's show command for a window shown as it normally is. */
    private const val SW_SHOWNORMAL = 1

    /** What of shell32 [select] and [explorerSelect] use. */
    internal interface Shell : Library {
        fun ILCreateFromPathW(path: WString): Pointer?

        fun ILFree(item: Pointer)

        fun SHOpenFolderAndSelectItems(dir: Pointer, count: Int, items: Pointer?, flags: Int): Int

        fun ShellExecuteW(window: Pointer?, operation: WString, file: WString, parameters: WString, directory: WString?, show: Int): Pointer?
    }
}
