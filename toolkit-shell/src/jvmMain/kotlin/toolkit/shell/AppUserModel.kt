package toolkit.shell

import com.sun.jna.WString
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.Shell32
import com.sun.jna.ptr.PointerByReference
import toolkit.files.Product

/**
 * The app's id on Windows' taskbar (its AppUserModelID), "company.app": the product's maker ([toolkit.files.Product.company])
 * and the app's launcher, as `isycat.moonshine`, `isycat.moonshine-plants`, `isycat.moonshine-ide`. Windows puts a window on the button of the pinned icon or shortcut that started it only where
 * both carry the same id; without one, it tells them apart by program. A single-file app's Java runs in its single
 * file's own process (toolkit-single-native, java.h), so its windows are that file's, as is a pin made by dragging the
 * file to the taskbar, which carries no id: such an app claims none ([id] is null) and Windows matches them by program.
 * An app run from its directory's launcher claims its id for the whole process ([claim]) as the first thing its main()
 * does, before any window exists, and its windows' own entries (toolkit.ui.host.TaskbarEntry) name the same one. A game a product exports is its maker's, not the
 * product's: its id comes from its project's settings ([forGame]), which its launcher passes in [PROPERTY].
 *
 * On Linux the same id is each window's X11 class (WM_CLASS, set by toolkit.ui.host.TaskbarEntry), which desktops group
 * windows by and match to the app's desktop entry (StartupWMClass); there is nothing to claim for the process. Only
 * Windows loads JNA or calls into the system here.
 */
object AppUserModel {
    /** The system property an exported game's launcher names its id in ([forGame]), which the game claims as it starts. */
    const val PROPERTY = "toolkit.appUserModelId"

    /**
     * The id of the product's windows of one kind, [kind], grouped apart from its apps' own: `isycat.moonshine-code-editor`
     * for the editor's windows showing code alone.
     */
    fun group(kind: String): String = "${Product.company}.${Product.id}-$kind"

    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")
    private val linux = System.getProperty("os.name").orEmpty().startsWith("Linux")

    /**
     * This app's id: the product's company and the name of the launcher it was packaged with (jpackage's `moonshine-plants.exe` gives
     * `isycat.moonshine-plants`, Linux's `bin/moonshine-plants` the same), which stays the same from version to version and
     * wherever the app's file is kept; null where no launcher started it (a run from Gradle, which Windows groups as Java's).
     */
    val id: String? get() = if (!windows && !linux || windows && inSingleFile) null else System.getProperty("jpackage.app-path")?.let(::forLauncher)

    /** Whether this process is the app's single file itself ([Launcher.singleFile]), which its Java runs in on Windows. */
    private val inSingleFile: Boolean by lazy {
        val single = Launcher.singleFile ?: return@lazy false
        ProcessHandle.current().info().command().map { isProgram(it, single) }.orElse(false)
    }

    /** Whether the process's program [command] is the single file [single]: one path, as Windows compares them. */
    internal fun isProgram(command: String, single: String): Boolean = command.removePrefix(LONG_PATH).equals(single.removePrefix(LONG_PATH), ignoreCase = true)

    /** The prefix of a Windows path given whole, past MAX_PATH. */
    private const val LONG_PATH = """\\?\"""

    /** The id of [company]'s app packaged with the launcher [path], a Windows or Linux path. */
    fun forLauncher(path: String, company: String = Product.company): String =
        "$company." + path.substringAfterLast('\\').substringAfterLast('/').let { if (it.endsWith(".exe", ignoreCase = true)) it.dropLast(4) else it }.lowercase()

    /**
     * An exported game's id: its maker's [company] and the game, [product] (its launcher's name, from its project's name),
     * as `snowfallstudio.Snowfall`; the game's alone where its project names no company. Letters, digits and hyphens
     * only, at most 128 characters, as Windows takes them.
     */
    fun forGame(company: String, product: String): String {
        fun word(text: String) = text.filter { it.isLetterOrDigit() && it.code < 128 || it == '-' }
        return listOf(word(company), word(product)).filter { it.isNotEmpty() }.joinToString(".").take(128)
    }

    /** Makes [id] this process's id, where there is one; called first in main(), before any window is made. */
    fun claim() {
        claim(id ?: return)
    }

    /** Makes [id] this process's id on Windows; nothing elsewhere. Reports, but does not stop the app, where Windows refuses it. */
    fun claim(id: String) {
        if (!windows) return
        val failure = runCatching { Calls.set(id) }.fold({ result -> if (result == 0) null else "error 0x%08x".format(result) }, { it.toString() })
        if (failure != null) System.err.println("Windows did not take the app id $id for the taskbar ($failure)")
    }

    /** The id this process has claimed, as Windows reads it back; null where it has claimed none, or away from Windows. */
    internal fun current(): String? = if (windows) Calls.get() else null

    /** The id this process has claimed, as the system says it ([current]); null where it has claimed none, or where a system has no such id. */
    fun claimed(): String? = runCatching { current() }.getOrNull()

    /** The calls into Windows' shell, through JNA, made only on Windows: this class and JNA load on first use. */
    private object Calls {
        fun set(id: String): Int = Shell32.INSTANCE.SetCurrentProcessExplicitAppUserModelID(WString(id)).toInt()

        fun get(): String? {
            val out = PointerByReference()
            if (Shell32.INSTANCE.GetCurrentProcessExplicitAppUserModelID(out).toInt() != 0) return null
            val text = out.value ?: return null
            return try {
                text.getWideString(0)
            } finally {
                Ole32.INSTANCE.CoTaskMemFree(text)
            }
        }
    }
}
