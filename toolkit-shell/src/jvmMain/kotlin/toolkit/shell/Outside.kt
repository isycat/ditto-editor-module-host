package toolkit.shell

import java.awt.Desktop
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import toolkit.files.FilePath
import toolkit.files.path

/**
 * What a program hands to the machine for the person at it: another program started to show them
 * something (their code editor at a line, a game just built), a file or a directory opened as the system opens it, a
 * link opened in their browser. Each puts a window of another program's on their screen, in front of what they are
 * doing.
 *
 * So each is done only where a person is at the program: a program's own `main` says so ([forPerson]), and a run
 * off the screen, which checks and captures are, is never one. Anything else, a test above all, is [refused]: it
 * starts nothing, and what it would have started is kept for a test to read. Every such start goes through here,
 * which `./gradlew outsidePrograms` checks.
 */
object Outside {
    /**
     * Whether a person is at this program, set by the program's `main` as it starts. False in everything that is
     * not a program a person started: a test, a tool, a build.
     */
    @Volatile
    var forPerson: Boolean = false

    /** Whether what is asked for is done: a person is at the program, and it is on their screen. */
    val allowed: Boolean get() = forPerson && System.getProperty(OFF_SCREEN) != "true"

    private val kept = CopyOnWriteArrayList<String>()

    /** What was asked for and not done, oldest first: a command as its words, `open` and a path, `browse` and a link. */
    val refused: List<String> get() = kept.toList()

    /** Forgets what was [refused], as a test does before it looks at what it asked for itself. */
    fun forget() = kept.clear()

    /**
     * Starts [command], a program and what it is given, in [directory] where one is named; it goes on running on its
     * own, what it prints unread. The program is a path, or a name found as a terminal finds it ([findProgram]). Each
     * word reaches it as it is, whatever is in it. False where it is refused. Fails where there is no such program or directory.
     */
    @Throws(IOException::class)
    fun start(command: List<String>, directory: Path? = null): Boolean {
        if (!allowed) return refuse(command.joinToString(" "))
        startApart(command, directory)
        return true
    }

    /**
     * Starts [command], this very program in its new version, as [start] does (toolkit.updates.Updater). Not asked whether a
     * person is here: only a program updated for the person at it does this.
     */
    @Throws(IOException::class)
    fun startAnew(command: List<String>) = startApart(command, null)

    /**
     * Starts [command] as the person's own, apart from the program's processes ([OwnProcesses]), so it outlives the
     * program: on Windows out of its job; elsewhere left by the shell that starts it (`"$@" &`), so it is no child of
     * the program's.
     */
    @Throws(IOException::class)
    internal fun startApart(command: List<String>, directory: Path?) {
        val name = command.firstOrNull() ?: throw IOException("There is no program to start")
        if (directory != null && !Files.isDirectory(directory)) throw IOException("Cannot run $name: there is no directory $directory")
        val environment = PersonsEnvironment.of()
        // Windows' own is named Path, in whatever case.
        val path = environment.entries.firstOrNull { it.key.equals("PATH", ignoreCase = windows) }?.value.orEmpty()
        val program = findProgram(name, directory?.toString(), path, windows) { file ->
            runCatching { Path.of(file) }.getOrNull()?.let { Files.isRegularFile(it) && Files.isExecutable(it) } == true
        } ?: throw IOException("Cannot run $name: there is no such program")
        if (windows) {
            val line = try {
                windowsProgramLine(program, command.drop(1), System.getenv("ComSpec") ?: "cmd.exe")
            } catch (unfit: IllegalArgumentException) {
                throw IOException("Cannot run $name: ${unfit.message}", unfit)
            }
            WindowsJob.startApart(line, directory, environment)
            return
        }
        startFound(listOf(program) + command.drop(1), directory)
    }

    @Throws(IOException::class)
    private fun startFound(command: List<String>, directory: Path?) {
        // The keeper starts it, in a session of its own, where the program's processes are contained.
        if (OwnProcesses.startForPerson(command, directory, PersonsEnvironment.of())) return
        val apart = listOf("/bin/sh", "-c", "\"\$@\" </dev/null >/dev/null 2>&1 &", "sh") + command
        val builder = PersonsEnvironment.applyTo(ProcessBuilder(apart).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD))
        if (directory != null) builder.directory(directory.toFile())
        builder.start().waitFor()
    }

    /**
     * Opens [target], a file's path or a link, as the system opens it, as the person's own: on Windows ShellExecute's
     * `open` (shell32's ShellExec_RunDLL), on Linux `xdg-open`, each started apart ([startApart]); on macOS by Launch
     * Services, which starts what it opens itself. False where the system cannot.
     */
    private fun openApart(target: String): Boolean = when {
        windows -> {
            val isLink = target.contains("://") || target.startsWith("mailto:")
            val arg = if (isLink) target.replace(" ", "%20").replace("\"", "%22") else target
            runCatching { startApart(listOf("rundll32.exe", "shell32.dll,ShellExec_RunDLL", arg), null) }.isSuccess
        }
        linux -> runCatching { startApart(listOf("xdg-open", target), null) }.isSuccess
        else -> Desktop.isDesktopSupported() && runCatching {
            if (target.contains("://") || target.startsWith("mailto:")) Desktop.getDesktop().browse(URI(target)) else Desktop.getDesktop().open(java.io.File(target))
        }.isSuccess
    }

    /** Opens [file], or shows a directory, as the system does; false where it is refused or the system cannot. */
    fun open(file: Path): Boolean {
        if (!allowed) return refuse("open $file")
        return openApart(file.toString())
    }

    /**
     * Shows [path] in the person's file manager, as "Show in Explorer" and "Reveal in Finder" do: a file selected in its
     * directory's window, a directory opened ([FileManager]). Done on a thread of its own, the system being slow to answer at
     * times; [failed] hears why where nothing could show it, there. False where it is refused, else true.
     */
    fun reveal(path: Path, failed: (String) -> Unit = {}): Boolean {
        if (!allowed) return refuse("reveal $path")
        Thread({
            val shown = runCatching { FileManager.show(path) }
            if (shown.getOrNull() != true) failed("Could not show $path in the file manager${shown.exceptionOrNull()?.message?.let { ": $it" } ?: ""}")
        }, "reveal").apply { isDaemon = true }.start()
        return true
    }

    /** Opens [dir] as the system opens it, for [FileManager]; false where the system cannot. */
    internal fun desktopOpen(dir: Path): Boolean {
        if (!allowed) return false
        return openApart(dir.toString())
    }

    /** Starts Explorer with [parameters] as written, apart from the program's processes, for [FileManager] (Windows). */
    internal fun explorer(parameters: String): Boolean =
        allowed && runCatching { WindowsJob.startApart("explorer.exe $parameters", null, PersonsEnvironment.of()) }.isSuccess

    /**
     * Runs [command], what it prints unread, for [FileManager], and waits up to [seconds] for it to end: its exit code,
     * or null where it is refused, could not start, or is still running (it is then left to run).
     */
    internal fun waitFor(command: List<String>, seconds: Long): Int? {
        if (!allowed) return null
        val process = runCatching {
            PersonsEnvironment.applyTo(ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)).start()
        }.getOrNull() ?: return null
        return if (process.waitFor(seconds, java.util.concurrent.TimeUnit.SECONDS)) process.exitValue() else null
    }

    /** Opens [link] in the person's browser, or their mail for a `mailto:`; false where it is refused or the system cannot. */
    fun browse(link: URI): Boolean {
        if (!allowed) return refuse("browse $link")
        return openApart(link.toString())
    }

    /** [browse] for a link as text, as a native program's Outside takes it; false where it is no link, refused, or the system cannot. */
    fun browse(link: String): Boolean {
        val uri = runCatching { URI(link) }.getOrNull() ?: return false
        return browse(uri)
    }

    /** [open] for a [FilePath], as a native program's Outside takes it. */
    fun open(file: FilePath): Boolean = open(file.path)

    private fun refuse(what: String): Boolean {
        // Bounded: a program run off the screen for days keeps the latest.
        if (kept.size >= KEPT) kept.removeAt(0)
        kept += what
        return false
    }

    private val os = System.getProperty("os.name").orEmpty()
    private val windows = os.startsWith("Windows")
    private val linux = os.startsWith("Linux")

    /** The property a run off the screen sets, as `toolkit.ui.OffScreen` reads it. */
    private const val OFF_SCREEN = "toolkit.offScreen"
    private const val KEPT = 64
}
