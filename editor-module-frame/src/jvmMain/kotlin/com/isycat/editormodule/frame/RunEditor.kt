package com.isycat.editormodule.frame

import toolkit.files.filePath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import toolkit.ui.host.AppWindowScope
import androidx.compose.runtime.rememberCoroutineScope
import com.isycat.editormodule.Command
import com.isycat.editormodule.app.appIcon
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.extension.EditorExtension
import toolkit.files.Product
import java.nio.file.Path
import java.util.ServiceLoader
import kotlin.io.path.Path
import kotlin.system.exitProcess
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.EditorSession
import com.isycat.editormodule.host.SessionHome
import com.isycat.editormodule.host.sessionHome

@Deprecated("Kept for programs built against 0.46.0", level = DeprecationLevel.HIDDEN)
fun runEditor(
    program: EditorProgram, args: Array<String>, modules: List<EditorExtension> = ServiceLoader.load(EditorExtension::class.java).toList(), home: Path = Product.home().resolve(program.id),
    fileTypes: toolkit.appshell.FileTypesOffer? = null, around: @Composable (content: @Composable () -> Unit) -> Unit = { it() }, main: @Composable AppWindowScope.() -> Unit = {}, failed: (Throwable) -> Unit = {},
    settings: HostSettings<Command>? = null, dialogs: com.isycat.editormodule.host.HostDialogs = WindowDialogs,
): Nothing = runEditor(program, args, modules, home, fileTypes, around, main, failed, settings, dialogs, toolkit.ui.FilesInWindow())

/**
 * Runs [program] made of [modules] on the host, as dittoCAD's `main` does, and ends the process once its last window
 * closes: 0 where it ran well, 1 where it failed, 2 where [args] were wrong.
 *
 * ```
 * <program> [--off-screen] [--quit-after <seconds>] [--timed] [file ...]
 * ```
 *
 * It opens the files given, as a file association passes them. What the person chose (their keys, the interface's size,
 * where the window was, the files opened lately) is kept in [home]'s `preferences`, and unsaved work against a crash in
 * its `recovery`: every so often, and as a failure of the interface ends it. Whatever ends it otherwise is kept in a crash
 * report, which its next start shows ([catchCrashes]).
 * `--off-screen` runs it where no one sees it and it takes no input, as a check does, keeping nothing:
 * on Windows a private desktop, where it starts again. `--quit-after` ends it after that many seconds. `--timed` says on
 * its output how long after the process started its window composed its first frame.
 */
fun runEditor(
    program: EditorProgram,
    args: Array<String>,
    modules: List<EditorExtension> = ServiceLoader.load(EditorExtension::class.java).toList(),
    /** Where it keeps the person's choices: its own directory in its product's ([Product.home]), which they can see. */
    home: Path = Product.home().resolve(program.id),
    /** Offered while its file types open in another program, as [HostWindows] offers it; none where null. */
    fileTypes: toolkit.appshell.FileTypesOffer? = null,
    /** What wraps every window's content, as [HostWindows] wraps it: the program's own locals and layers. */
    around: @Composable (content: @Composable () -> Unit) -> Unit = { it() },
    /** What runs in the main window's composition, as [HostWindows] runs it: what waits for its first frame, its own checks. */
    main: @Composable AppWindowScope.() -> Unit = {},
    /** Told what failed where the program fails as it runs, before the process ends with 1: to keep or report it. */
    failed: (Throwable) -> Unit = {},
    /**
     * The person's choices it runs with, where the program made them first, as from [home]'s `preferences`: so it reads
     * and changes the same keys the host does. Made here where null.
     */
    settings: HostSettings<Command>? = null,
    /** Where it asks which file to open and where to save: the file picker drawn in the window in use, or the program's own way. */
    dialogs: com.isycat.editormodule.host.HostDialogs = WindowDialogs,
    /** The program's places, project directories and file icons in the file picker its windows draw. */
    files: toolkit.ui.FilesInWindow = toolkit.ui.FilesInWindow(),
): Nothing {
    // Started only to see whether it starts, as the version before it asks before it lets it in (docs/updates.md).
    if (program.updates != null) toolkit.appshell.update.UpdateStart.answerTrial(program.id, program.version)
    // Every process it starts ends with it, however it ends (toolkit.shell.OwnProcesses).
    toolkit.shell.OwnProcesses.contain()
    if ("--off-screen" in args) toolkit.ui.host.PrivateDesktop.startThere(args)?.let { exitProcess(it) }
    val run = EditorRun.of(args) ?: exitProcess(2)
    // First, before any window: the program's taskbar id, so its windows share its pinned icon's button (Windows alone).
    toolkit.shell.AppUserModel.claim()
    toolkit.shell.Outside.forPerson = !run.offScreen
    if (run.offScreen) toolkit.ui.OffScreen.start()
    // On macOS, a file opened from Finder comes as an event rather than on the command line: taken from now on.
    FinderFiles.install()
    toolkit.ui.InterfaceSetup.prepare()
    // What lasts goes to its home: its preferences, its unsaved work and this run's log; nothing kept off the screen.
    // The log's oldest runs go on the IO threads, for as long as the program runs.
    val kept = if (run.offScreen) SessionHome.NOTHING else sessionHome(home.filePath, program.id, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO))
    val log = com.isycat.editormodule.Log(file = kept.log)
    val updates = if (run.offScreen || run.quitAfter != null) null else updatesOf(program, kept) { log.info(it) }
    if (updates != null && toolkit.appshell.update.UpdateStart.goesBack(updates, run.files.map { it.filePath })) exitProcess(0)
    // A run off the screen is a check's: its end is never shown to the person as a crash of theirs.
    if (!run.offScreen) catchCrashes(program, log)
    javax.swing.SwingUtilities.invokeAndWait(toolkit.ui.SwingPainting::dark)
    if (!run.offScreen) javax.swing.SwingUtilities.invokeAndWait(toolkit.ui.SwingPainting::tiled)
    var running: EditorSession? = null
    var reported = false
    // Its report first, which nothing that follows may lose.
    fun report(failure: Throwable) {
        if (reported) return
        reported = true
        if (!run.offScreen) toolkit.crash.Crashes.exception(Thread.currentThread(), failure)
        log.error("${program.name} failed", failure)
        System.err.println("${program.name}: it failed: $failure")
    }
    val status = try {
        toolkit.ui.host.runApplication(
            onFailure = { failure ->
                report(failure)
                running?.keepAfterFailure()
            },
        ) {
            val scope = rememberCoroutineScope()
            val session = remember {
                EditorSession(program, modules, scope, dialogs, kept, onQuit = ::exitApplication, log = log, shared = settings).also { session ->
                    running = session
                    session.documents.updates = updates
                    session.open(run.files.map { it.filePath })
                    FinderFiles.openWith { session.documents.open(it.filePath) }.forEach { session.documents.open(it.filePath) }
                    if (!run.offScreen) SystemQuit.asks(session::quit)
                }
            }
            val state = session.documents
            if (run.timed) LaunchedEffect(Unit) {
                androidx.compose.runtime.withFrameNanos {}
                val started = ProcessHandle.current().info().startInstant().orElse(null)
                if (started != null) println("${program.name}: first frame composed ${java.time.Duration.between(started, java.time.Instant.now()).toMillis()} ms after the process started")
            }
            run.quitAfter?.let { seconds ->
                LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay((seconds * 1000).toLong())
                    exitApplication()
                }
            }
            // Its own icon, which its windows' title bars show too; none where it names none.
            val icon = program.icon?.let { appIcon(it, program.accent) }
            androidx.compose.runtime.CompositionLocalProvider(toolkit.ui.LocalAppIcon provides icon, toolkit.ui.LocalFilesInWindow provides files) {
                HostWindows(state, program, rememberHostWindowState(kept.preferences), icon, fileTypes, around, main = main)
            }
        }
        0
    } catch (failure: Throwable) {
        report(failure)
        failed(failure)
        1
    }
    // Its windows closed as the person closed them: the run ended well, and leaves no report.
    if (status == 0) {
        log.info("the program ended well")
        toolkit.crash.Crashes.ended()
        updates?.started()
        running?.documents?.startsAnewWith?.let { files -> updates?.startsAnew(files) }
    }
    exitProcess(status)
}

/** Keeps what the documents have unsaved as a failure ends the program ([com.isycat.editormodule.host.HostDocuments.keepAfterFailure]), for [KEPT_WITHIN_MILLIS] at most. On AWT's event thread, which waits. */
private fun EditorSession.keepAfterFailure() {
    val kept = kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(KEPT_WITHIN_MILLIS) { documents.keepAfterFailure() } }
    if (kept == null) log.warning("the unsaved work was not kept within $KEPT_WITHIN_MILLIS ms")
}

private const val KEPT_WITHIN_MILLIS = 5_000L

/** What [runEditor] was asked to do: the files to open, whether off the screen, when to end by itself, and whether to time its start. */
class EditorRun(val files: List<Path>, val offScreen: Boolean, val quitAfter: Double?, val timed: Boolean = false) {
    companion object {
        /** [args] read, or null with what was wrong said on the error stream. */
        fun of(args: Array<String>, said: (String) -> Unit = System.err::println): EditorRun? {
            val files = ArrayList<Path>()
            var offScreen = false
            var quitAfter: Double? = null
            var timed = false
            var i = 0
            while (i < args.size) {
                when (val argument = args[i]) {
                    "--off-screen" -> offScreen = true
                    "--timed" -> timed = true
                    "--quit-after" -> quitAfter = args.getOrNull(++i)?.toDoubleOrNull()?.takeIf { it > 0 } ?: return null.also { said("--quit-after needs seconds") }
                    else -> if (argument.startsWith("--")) return null.also { said("unknown option $argument") } else files.add(Path(argument).toAbsolutePath().normalize())
                }
                i++
            }
            return EditorRun(files, offScreen, quitAfter, timed)
        }
    }
}
