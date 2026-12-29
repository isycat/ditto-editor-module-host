@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.EditorSession
import com.isycat.editormodule.host.sessionHome
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.Command
import com.isycat.editormodule.host.InputRouter
import com.isycat.editormodule.host.hostTitle
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.bugs.BugFiling
import toolkit.bugs.BugSource
import toolkit.files.FilePath
import toolkit.files.Product
import toolkit.files.shown
import toolkit.text.loc
import toolkit.ui.EditorTheme
import toolkit.ui.LocalInterfaceSize
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.seconds

@Deprecated("Kept for programs built against 0.46.0", level = DeprecationLevel.HIDDEN)
fun runEditor(
    program: EditorProgram, args: Array<String>, modules: List<EditorExtension>, home: FilePath = Product.home().resolve(program.id), settings: HostSettings<Command>? = null,
    makeDocuments: (EditorSession) -> HostDocuments = { session -> session.standardDocuments() }, icon: Painter? = program.icon?.let { com.isycat.editormodule.app.appIconPainter(it, program.accent) },
    titleBarIcon: Painter? = icon, fileTypes: toolkit.appshell.FileTypesOffer? = null,
): Nothing = runEditor(program, args, modules, home, settings, makeDocuments, icon, titleBarIcon, fileTypes, toolkit.ui.FilesInWindow())

/**
 * Runs [program] made of [modules] on the host as a native desktop program, in its main window ([NativeDesktop.window]: Compose's
 * own on AppKit on macOS, X11 and OpenGL on Linux) and those beside it, and ends the process once it closes: 0 where it ran well, 2 where [args] were wrong.
 *
 * ```
 * <program> [--quit-after <seconds>] [--timed] [file ...]
 * ```
 *
 * It opens the files given (for a program with [EditorProgram.directories], a directory given is worked in, and a file opens in its project). What the person chose (their keys, the interface's size, the files opened lately) is kept in
 * [home]'s `preferences`. `--quit-after` ends it after that many seconds; `--timed` says on its output how long after
 * the process started its window composed its first frame. Its popups and quick search are layers of its
 * window, Preferences, the shortcuts and the save prompt windows of their own over it, as the JVM host's; so are its panels out of their docks and the tabs dragged off its bar. Its fonts are read from beside it ([readFonts]).
 */
fun runEditor(
    program: EditorProgram,
    args: Array<String>,
    modules: List<EditorExtension>,
    /** Where it keeps the person's choices: its own directory in its product's ([Product.home]), which they can see. */
    home: FilePath = Product.home().resolve(program.id),
    /**
     * The person's choices it runs with, where the program made them first (as in the preferences its product's programs
     * share), as on the JVM: so it reads and changes the same keys the host does. Made in [home]'s `preferences` where null.
     */
    settings: HostSettings<Command>? = null,
    /** The documents, as the program has them: the host's own unless it makes its own kind (as an IDE working in project roots does). */
    makeDocuments: (EditorSession) -> HostDocuments = { session -> session.standardDocuments() },
    /** What the system shows for its window: the program's [EditorProgram.icon] in its accent, or a painter of its own (a mark that is no vector); none where both are none. */
    icon: Painter? = program.icon?.let { com.isycat.editormodule.app.appIconPainter(it, program.accent) },
    /** Optional borderless mark drawn in the top-left title bar (`LocalAppIcon`); defaults to [icon] when omitted. */
    titleBarIcon: Painter? = icon,
    /** The offer to open the program's files when they are double-clicked (or under Open with), shown in a bar across the top of the window; none where it is never made. */
    fileTypes: toolkit.appshell.FileTypesOffer? = null,
    /** The program's places, project directories and file icons in the file picker its windows draw. */
    files: toolkit.ui.FilesInWindow = toolkit.ui.FilesInWindow(),
): Nothing {
    // Started only to see whether it starts, as the version before it asks before it lets it in (docs/updates.md).
    if (program.updates != null) toolkit.appshell.update.UpdateStart.answerTrial(program.id, program.version)
    // This run claimed from its launcher at once, so a program it starts in turn never takes its splash.
    toolkit.shell.LauncherSplash.launched
    // Every process it starts ends with it, however it ends (toolkit.shell.OwnProcesses).
    toolkit.shell.OwnProcesses.contain()
    val run = NativeRun.of(args) ?: exitProcess(2)
    // Links, files and directories open on the person's desktop, as on the JVM; a run that ends by itself is a check's.
    toolkit.shell.Outside.forPerson = run.quitAfter == null
    readFonts()
    // The log's oldest runs go on the IO threads, for as long as the program runs.
    val kept = sessionHome(home, program.id, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO))
    val said = com.isycat.editormodule.Log(file = kept.log)
    val updates = if (run.quitAfter != null) null else updatesOf(program, kept) { said.info(it) }
    if (updates != null && toolkit.appshell.update.UpdateStart.goesBack(updates, run.files)) toolkit.shell.ProgramEnd.now()
    RunCrashes.report(program.id, kept.log)
    // The system's close goes through the session's Quit, which asks about unsaved work first, as on the JVM.
    var closeAsked: () -> Unit = {}
    // As the system ends the program there is no time to ask: unsaved work is kept, and offered back at the next start.
    var running: EditorSession? = null
    val systemEnd = SystemEnd(work = { running?.let { session -> { session.endedBySystem() } } }, holding = { running?.holdsSystemEnd() })
    val windows = NativeWindows(icon)
    NativeDialogs.begin()
    InterfaceFailure.during({ running?.let { session -> { session.endedByFailure() } } }) { NativeDesktop.window(hostTitle(program), SIZE, icon, onCloseRequest = { RunEnd.asked(RunEnd.WINDOW); closeAsked() }, systemEnd = systemEnd) { quit ->
        remember { toolkit.ui.InterfaceLook.opens(SIZE.width) }
        WatchAnswers()
        val scope = rememberCoroutineScope()
        val session = remember {
            EditorSession(program, modules, scope, NativeDesktop.dialogs, kept, onQuit = { RunEnd.asked(RunEnd.PROGRAM); quit() }, shared = settings, makeDocuments = makeDocuments).also {
                it.documents.updates = updates
                it.open(run.files)
            }
        }
        androidx.compose.runtime.SideEffect {
            closeAsked = session::quit
            running = session
        }
        val state = session.documents
        var searching by remember { mutableStateOf(false) }
        val search = rememberHostSearch(state, program) { searching = true }
        if (run.timed) LaunchedEffect(Unit) {
            withFrameNanos {}
            println("${program.name}: first frame composed ${NativeDesktop.millisSinceStart()} ms after the process started")
        }
        run.quitAfter?.let { seconds ->
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay((seconds * 1000).toLong())
                RunEnd.asked("the program ends by --quit-after")
                quit()
            }
        }
        fileTypes?.let { offer -> LaunchedEffect(offer) { offer.look() } }
        // Its own icon beside its name in its bar, as the JVM frame's (none where it names none), and its own colours.
        CompositionLocalProvider(LocalInterfaceSize provides state.settings.interfaceSize.toFloat(), toolkit.ui.LocalAppIcon provides titleBarIcon, toolkit.ui.LocalPopupPlaces provides remember { toolkit.ui.PopupPlaces() }, LocalHostFocus provides { NativeDesktop.focusWindow() }, toolkit.ui.LocalFilesInWindow provides files, *programColors(program)) {
            WithDialogWindows(windows) { EditorTheme {
                val text = checkNotNull(toolkit.ui.LocalTextFocus.current)
                val keys = remember(state, text) { InputRouter(state, text, search) }
                // Where its caption came off ([NativeDesktop.controls]) the tab bar is its title bar, as the JVM host's on
                // Windows; on Linux the system keeps its own, the tab bar under it. Its keys come through Compose alone,
                // as a page's, in the order the JVM window's take; what opens over it, as layers of its one window.
                val colors = toolkit.ui.Theme.colors
                androidx.compose.runtime.SideEffect { NativeDesktop.colourFrame(colors.header, colors.text, colors.border) }
                // The system's own title, the window's title bar on Linux: what the program says there, as its
                // tab bar says it on Windows, or what it works on and its name.
                val title = systemTitle(program, state)
                androidx.compose.runtime.SideEffect { NativeDesktop.entitle(title) }
                remember(program, state) {
                    if (BugFiling.source == null) {
                        BugFiling.source = BugSource(
                            app = program.id,
                            version = "native",
                            name = program.name,
                            reportsTo = program.reportsTo,
                            document = state::feedbackDocument,
                            project = { state.front?.file?.shown },
                        )
                    }
                }
                // A run that ends by itself is a check's, and shows no crash.
                val reports = rememberWindowReports(crashes = run.quitAfter == null)
                // Its file dialogs are the window's, F12's card included, which attaches files through them.
                toolkit.ui.WindowFileDialogs(null, remember { toolkit.ui.FileWindow(raise = NativeDesktop::raiseWindow) }) {
                    CompositionLocalProvider(toolkit.ui.LocalBugReporter provides reports.reporter) {
                        EditorWindow(
                            state, program, windows, keys, composeKeys = true, search, searching,
                            onSearched = { searching = false },
                            controls = NativeDesktop.controls,
                            onPreviewKey = { reports.holds(it) || !keys.binds(it) && reports.key(it) },
                            fileTypes = fileTypes,
                        )
                    }
                    reports.Show()
                }
            } }
        }
    } }
    if (run.timed) NativeDesktop.frames?.let { (frames, drawn) -> println("${program.name}: $frames frames ran, $drawn drew") }
    // Its window closed as the person (or --quit-after) closed it: the run ended well, and leaves no report.
    RunCrashes.ended()
    updates?.started()
    running?.documents?.startsAnewWith?.let { files -> updates?.startsAnew(files) }
    // Not by exitProcess: a plugin's Java editor may still draw (toolkit.shell.ProgramEnd).
    toolkit.shell.ProgramEnd.now()
}

/** Watches that the window this is in answers, from its first frame until it closes ([AnswerWatch]), and keeps a report where it does not. */
@Composable
internal fun WatchAnswers() = LaunchedEffect(Unit) {
    withFrameNanos {}
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        AnswerWatch(NativeDesktop::answers, RunCrashes::alive, RunCrashes::stalled).run()
    }
}

/** Keeps what the session's documents have unsaved, and where its panels stand, as the system ends the program. On the main thread, which waits. */
internal fun EditorSession.endedBySystem() {
    val kept = runBlocking { withTimeoutOrNull(KEPT_WITHIN) { documents.keepForSystemEnd() } }
    if (kept == null) log.warning("the unsaved work was not kept within $KEPT_WITHIN")
}

/** Keeps what the session's documents have unsaved as an error in the interface ends the program ([InterfaceFailure]). On the main thread, which waits. */
internal fun EditorSession.endedByFailure() {
    val kept = runBlocking { withTimeoutOrNull(KEPT_AFTER_FAILURE_WITHIN) { documents.keepAfterFailure() } }
    if (kept == null) log.warning("the unsaved work was not kept within $KEPT_AFTER_FAILURE_WITHIN")
}

/** The unsaved work the system's end would lose, said for the person; null where there is none. */
internal fun EditorSession.holdsSystemEnd(): String? {
    val lost = runBlocking { withTimeoutOrNull(TOLD_WITHIN) { documents.lostAtSystemEnd() } }.orEmpty()
    return if (lost.isEmpty()) null else "{file} has unsaved changes".loc("file" to lost.joinToString { it.title })
}

/** How long keeping unsaved work may take: Windows gives a program 5 seconds before it calls it hung. */
private val KEPT_WITHIN = 4.seconds
private val TOLD_WITHIN = 1.seconds
private val KEPT_AFTER_FAILURE_WITHIN = 5.seconds

/** A native run's crashes ([catchCrashes]): reported in its product's directory and said in the run's log. */
internal expect object RunCrashes {
    /**
     * The run's crashes reported for [app] in its product's directory (toolkit.crash.Crashes), as the JVM's programs do,
     * and each said in one line in its [log] too, so a run's log that stops short says why; the reports earlier runs left
     * are said there as this run starts.
     */
    fun report(app: String, log: com.isycat.editormodule.LogWriter?)

    /** The newest crash this start found, not shown before; null where there is none. */
    fun unseen(): NativeCrash?

    /** [failure] ends the program, though a coroutine failed with it: its report is the run's. Said before the runtime is told of it. */
    fun ends(failure: Throwable)

    /** What the program did as the system ended it failed with [failure]: reported as what ended it. */
    fun failed(failure: Throwable)

    /** The run ended well, as its window closed or the system ended it: it leaves no report. */
    fun ended()

    /** The program is alive now: a run killed later is said to have lived this long at least. */
    fun alive()

    /** The program stopped answering, for [reason]: every thread's stack is kept in a report, which the next start shows, and the log says so. */
    fun stalled(reason: String)
}

/** What [runEditor] was asked to do: the files to open, when to end by itself, and whether to time its start. */
internal class NativeRun(val files: List<FilePath>, val quitAfter: Double?, val timed: Boolean) {
    companion object {
        /** [args] read, or null with what was wrong said on the error stream. */
        fun of(args: Array<String>, said: (String) -> Unit = { platform.posix.fprintf(platform.posix.stderr, "%s\n", it) }): NativeRun? {
            val files = ArrayList<FilePath>()
            var quitAfter: Double? = null
            var timed = false
            var i = 0
            while (i < args.size) {
                when (val argument = args[i]) {
                    "--timed" -> timed = true
                    "--quit-after" -> quitAfter = args.getOrNull(++i)?.toDoubleOrNull()?.takeIf { it > 0 } ?: return null.also { said("--quit-after needs seconds") }
                    else -> if (argument.startsWith("--")) return null.also { said("unknown option $argument") } else files += absolute(argument)
                }
                i++
            }
            return NativeRun(files, quitAfter, timed)
        }

        private fun absolute(argument: String): FilePath {
            val path = FilePath.of(argument)
            if (path.isAbsolute) return path
            return (NativeDesktop.workingDirectory() ?: return path).resolve(path)
        }
    }
}


/** What a native desktop program's runner takes from its system: each has its own (RunEditor.<system>.kt). */
internal expect object NativeDesktop {
    /** How long ago the process started, by the system's own record of it, in milliseconds. */
    fun millisSinceStart(): Long

    /** The process's working directory, which relative paths it is given are in; null where the system does not say. */
    fun workingDirectory(): FilePath?

    /** Where the program asks which file to open and where to save ([WindowDialogs]). */
    val dialogs: HostDialogs

    /**
     * Opens the program's one window titled [title] at [size], wearing [icon] where the system shows windows' icons, drawing [content], and runs the system's event loop on
     * the main thread until the window closes, as [content] calls the quit it is given. The person's asking the system to
     * close it, or to quit the program, calls [onCloseRequest], which closes it through that quit once it may. Where
     * [ownCaption], the window draws its own title bar where the system lets it ([controls]); otherwise the system's stays.
     * [centred] opens it in the middle of the main screen where the system lets a program place its window (Windows; macOS
     * centres every new window, X11's window manager places it). Given a [place] it opens there instead, where a screen
     * still shows that, maximised where it was, [size] then not used.
     * [made] runs once the system's window is made, before [content] is composed and before the window is seen.
     * [systemEnd] is told when the system ends the program, and the window then closes.
     */
    fun window(title: String, size: DpSize, icon: Painter?, onCloseRequest: () -> Unit, ownCaption: Boolean = true, centred: Boolean = false, place: WindowPlace? = null, made: () -> Unit = {}, systemEnd: SystemEnd = SystemEnd(), openGlAfter: Job? = null, content: @Composable (quit: () -> Unit) -> Unit)

    /**
     * The frames the window ran and how many of them drew, where the host's scheduler paces them; null where the
     * system's own loop does (Compose's on macOS, at the display's refreshes).
     */
    val frames: Pair<Long, Long>?

    /**
     * The window's controls where its caption came off, its tab bar then standing in the title bar's place, as the JVM
     * host's on Windows; null where the system keeps its own title bar.
     */
    val controls: toolkit.ui.WindowControls?

    /** Titles the open window [title], as the system shows it: in its own title bar, on the taskbar, among the windows. */
    fun entitle(title: String)

    /**
     * Whether the open window answers the system within a second, called from any thread but the main one; true where none is
     * open. A dialog of the system's, or the person moving the window, holds the main thread's queue up and is no freeze.
     */
    suspend fun answers(): Boolean

    /** The main thread's queue: what runs between the window's frames, never within one. */
    val mainThread: kotlinx.coroutines.CoroutineDispatcher

    /** [controls] as they are once the open window's caption comes off ([change]); null where the system keeps its own. */
    fun captionControls(): toolkit.ui.WindowControls?

    /** Where the open window stands ([OwnWindow.place]). */
    fun place(): WindowPlace?

    /** Where the open window will stand after [change]. */
    fun placeAfter(change: WindowChange): WindowPlace?

    /** The size in device pixels the open window's content will have after [change], as nearly as the system tells before. */
    fun contentSize(change: WindowChange): androidx.compose.ui.unit.IntSize

    /**
     * Makes the open window what [change] says, its caption, place and size in one step where the system can, and returns
     * once it is so: at once, but on X11, whose window manager is asked and waited for a while. On the main thread, outside
     * a frame. [step] is told what is done meanwhile ([WindowStep]).
     */
    suspend fun change(change: WindowChange, step: (String) -> Unit)

    /**
     * Takes the open window off the screen and the taskbar without closing it, or puts it back where it stood, in front
     * and with the keyboard ([OwnWindow.visible]); nothing where it is so already. On the main thread, outside a frame.
     */
    suspend fun show(visible: Boolean)

    /** Colours the system's frame of the window: [caption] under its edges, with [text] and [border], where it takes colours. */
    fun colourFrame(caption: androidx.compose.ui.graphics.Color, text: androidx.compose.ui.graphics.Color, border: androidx.compose.ui.graphics.Color)

    /** Returns keyboard focus to the host window (for example after an embedded child surface hides or closes). */
    fun focusWindow()

    /**
     * Opens a dialog's window over [over]'s, or over the main window, in the middle of that and whole on its screen, as [look]
     * says, with the caption's buttons a dialog has, and shows it with its first frame of [content] on it. The person's
     * asking the system to close it calls [onCloseRequest] alone. On the main thread, outside a frame, as all of [OtherWindow].
     */
    fun dialog(look: DialogLook, over: OtherWindow?, onCloseRequest: () -> Unit, content: @Composable () -> Unit): OtherWindow

    /**
     * Opens a window beside the main one, as large and as free as that, as [look] says, and shows it with its first frame
     * of [content] on it, which is given the window's controls where its caption came off ([controls]). As [dialog] else.
     */
    fun beside(look: BesideLook, onCloseRequest: () -> Unit, content: @Composable (toolkit.ui.WindowControls?) -> Unit): OtherWindow

    /** The main window as an embedded view's goes in it ([LocalEditorParent]); 0 where none is open. */
    fun mainParent(): Long

    /** Brings the main window before the program's others, with the keyboard. */
    fun raiseWindow()

    /** Whether the main window takes input, where the system keeps it from one that does not ([OtherWindow.takesInput]). */
    fun takesInput(takes: Boolean)

    /** Captures the entire window's current rendered pixels (including dialogs, settings, and child viewports) as a Skia Bitmap. */
    fun captureWindow(): org.jetbrains.skia.Bitmap
}

/** The size the window opens at, as the JVM host's the first time. */
private val SIZE = DpSize(1500.dp, 920.dp)
