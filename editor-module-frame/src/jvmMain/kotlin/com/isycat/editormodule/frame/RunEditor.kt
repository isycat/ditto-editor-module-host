package com.isycat.editormodule.frame

import toolkit.files.filePath
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.LogFile
import com.isycat.editormodule.app.appIcon
import com.isycat.editormodule.extension.EditorExtension
import toolkit.files.Preferences
import toolkit.files.Product
import java.nio.file.Path
import java.util.ServiceLoader
import kotlin.io.path.Path
import kotlin.system.exitProcess
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostRecovery
import com.isycat.editormodule.host.HostSettings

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
 * its `recovery`. `--off-screen` runs it where no one sees it and it takes no input, as a check does, keeping nothing:
 * on Windows a private desktop, where it starts again. `--quit-after` ends it after that many seconds. `--timed` says on
 * its output how long after the process started its window composed its first frame.
 */
fun runEditor(
    program: EditorProgram,
    args: Array<String>,
    modules: List<EditorExtension> = ServiceLoader.load(EditorExtension::class.java).toList(),
    /** Where it keeps the person's choices: its own directory in its product's ([Product.home]), which they can see. */
    home: Path = Product.home().resolve(program.id),
): Nothing {
    if ("--off-screen" in args) toolkit.ui.host.PrivateDesktop.startThere(args)?.let { exitProcess(it) }
    val run = EditorRun.of(args) ?: exitProcess(2)
    // First, before any window: the program's taskbar id, so its windows share its pinned icon's button (Windows alone).
    toolkit.shell.AppUserModel.claim()
    toolkit.shell.Outside.forPerson = !run.offScreen
    if (run.offScreen) toolkit.ui.OffScreen.start()
    // On macOS, a file opened from Finder comes as an event rather than on the command line: taken from now on.
    FinderFiles.install()
    toolkit.ui.InterfaceSetup.prepare()
    val extensions = HostExtensions.of(modules)
    val preferences = Preferences(home.resolve("preferences")).takeUnless { run.offScreen }
    val recovery = if (run.offScreen) null else HostRecovery(home.resolve("recovery"))
    // What it says goes to a log in its home, this run's beside the last runs'; nothing kept off the screen.
    val log = Log(file = if (run.offScreen) null else LogFile(home.resolve("logs"), program.id))
    javax.swing.SwingUtilities.invokeAndWait(toolkit.ui.SwingPainting::dark)
    if (!run.offScreen) javax.swing.SwingUtilities.invokeAndWait(toolkit.ui.SwingPainting::tiled)
    val status = try {
        toolkit.ui.host.runApplication {
            val scope = rememberCoroutineScope()
            val state = remember {
                val settings = HostSettings(preferences, Command.STANDARD, program.keyScopes, program.mainView)
                HostDocuments(program.name, extensions, log, SystemDialogs, scope, preferences, settings, onQuit = ::exitApplication, recovery = recovery)
                    .also { state ->
                        run.files.forEach { state.open(it.filePath) }
                        FinderFiles.openWith { state.open(it.filePath) }.forEach { state.open(it.filePath) }
                    }
            }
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
            if (recovery != null) LaunchedEffect(state) {
                while (true) {
                    kotlinx.coroutines.delay(KEEP_UNSAVED_MILLIS)
                    state.keepUnsaved()
                }
            }
            // Its own icon, which its windows' title bars show too; none where it names none.
            val icon = program.icon?.let { appIcon(it, program.accent) }
            androidx.compose.runtime.CompositionLocalProvider(toolkit.ui.LocalAppIcon provides icon) {
                HostWindows(state, program, rememberHostWindowState(preferences), icon)
            }
        }
        0
    } catch (failure: Throwable) {
        log.error("${program.name} failed", failure)
        System.err.println("${program.name}: it failed: $failure")
        1
    }
    exitProcess(status)
}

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

/** How often a program keeps its documents' unsaved work against a crash ([HostDocuments.keepUnsaved]). */
const val KEEP_UNSAVED_MILLIS = 60_000L
