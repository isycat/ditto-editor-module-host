package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.KeyEvent
import com.isycat.editormodule.LogWriter
import org.jetbrains.skia.Bitmap
import toolkit.bugs.BugFiling
import toolkit.bugs.BugSource
import toolkit.bugs.CrashFiling
import toolkit.bugs.defaultBugFiler
import toolkit.bugs.defaultBugSubmitter
import toolkit.bugs.defaultCrashSubmitter
import toolkit.files.FilePath
import toolkit.shell.Outside
import toolkit.ui.BugReportLayer
import toolkit.ui.BugReporter
import toolkit.ui.CrashLayer
import toolkit.ui.CrashSending
import toolkit.ui.CrashShown
import toolkit.ui.SystemClipboard

/**
 * Reports what goes wrong in the program [app] from now on: whatever ends it is kept in a report in its product's
 * directory, which its next start shows ([rememberWindowReports]) and says in its [log]. [runEditor] does so itself; a
 * program with a window of its own ([runWindow]) calls it first thing in its `main`, and [crashesEnded] once it has
 * closed. Nothing is reported on macOS yet.
 */
fun catchCrashes(app: String, log: LogWriter? = null) = RunCrashes.report(app, log)

/** The program ended well, its window closed and its own teardown done: this run leaves no crash report ([catchCrashes]). */
fun crashesEnded() = RunCrashes.ended()

/**
 * F12's feedback card and the notice of a crash an earlier run left, for a window of the program's own ([runWindow]),
 * as [runEditor]'s has them: [Show] goes over the window's content, within its theme, and [key] is asked for each key
 * the program has no use of its own for.
 *
 * ```
 * val reports = rememberWindowReports()
 * Box(Modifier.fillMaxSize().onPreviewKeyEvent { reports.key(it) }) {
 *     CompositionLocalProvider(LocalLayerKeys provides reports::key) { Content() }
 *     reports.Show()
 * }
 * ```
 *
 * [toolkit.ui.LocalLayerKeys] is for the content's menus and dialogs, which have the keyboard to themselves while open.
 */
class WindowReports internal constructor(
    /** F12's reports, for a program that opens the card from a menu too ([BugReporter.start]). */
    val reporter: BugReporter,
    private val source: () -> BugSource?,
    private val crashes: Boolean,
) {
    /** Takes F12, held with no other key, where the program files reports; true where it did. Asked in its dialogs too. */
    fun key(event: KeyEvent): Boolean = reporter.key(event)

    /**
     * Takes what is typed between F12 and its card, which has it as it shows ([BugReporter.holds]); true where it did.
     * [key] does so too: a program that leaves some keys out of [key], having its own use for them, asks this first of all.
     *
     * ```
     * onPreviewKey = { reports.holds(it) || !keys.binds(it) && reports.key(it) }
     * ```
     */
    fun holds(event: KeyEvent): Boolean = reporter.holds(event)

    /** The card, once F12 opened it, and the notice of the last crash until it is put away. */
    @Composable
    fun Show() {
        BugReportLayer(reporter)
        if (crashes) LastCrash(source)
    }
}

/**
 * The [WindowReports] of the window this is composed in. Reports come from [source], as [BugFiling.source] unless given;
 * where it names none, F12 is not taken and no crash is shown. [crashes] is whether a crash an earlier run left is
 * shown ([catchCrashes]): not in a run no one watches, as a check's.
 */
@Composable
fun rememberWindowReports(crashes: Boolean = true, source: () -> BugSource? = { BugFiling.source }): WindowReports =
    rememberWindowReports(crashes, source) { NativeDesktop.captureWindow() }

@Composable
internal fun rememberWindowReports(crashes: Boolean, source: () -> BugSource?, capture: suspend () -> Bitmap): WindowReports {
    val scope = rememberCoroutineScope()
    val from by rememberUpdatedState(source)
    return remember(scope, crashes) {
        val reporter = BugReporter(
            scope = scope,
            capture = capture,
            filer = { BugFiling.filer ?: defaultBugFiler() ?: error("local bug reports are not supported on this platform") },
            source = { from() },
            reveal = { directory -> Outside.reveal(FilePath.of(directory)) },
            submitter = { defaultBugSubmitter() },
        )
        WindowReports(reporter, { from() }, crashes)
    }
}

/** A crash an earlier run left: what the notice of it says, its report's files as text by name, and marking it and those before it shown. */
internal class NativeCrash(val shown: CrashShown, val files: () -> Map<String, String>, val seen: () -> Unit)

/** The crash this start found, one for the whole program: put away in one window's content, it is gone from the next's ([OwnWindow.become]). */
internal object FoundCrash {
    private var looked = false
    private var found: NativeCrash? by mutableStateOf(null)

    var crash: NativeCrash?
        get() {
            if (!looked) crash = RunCrashes.unseen()
            return found
        }
        set(value) {
            looked = true
            found = value
        }
}

/** The notice that the program's last run crashed, over its window, where it did: the crash is submitted as F12's reports are. */
@Composable
private fun LastCrash(source: () -> BugSource?) {
    remember { FoundCrash.crash }
    val newest = FoundCrash.crash ?: return
    val program = source() ?: return
    val scope = rememberCoroutineScope()
    val close = {
        newest.seen()
        FoundCrash.crash = null
    }
    val sending = remember(newest) {
        CrashSending(scope, onSent = close) {
            defaultCrashSubmitter().submit(CrashFiling(newest.shown.summary, newest.shown.time, newest.files()), source() ?: program)
        }
    }
    CrashLayer(
        program.name, newest.shown, sending,
        copy = { SystemClipboard.put(it) }, reveal = { Outside.reveal(FilePath.of(it)) }, onClose = close,
    )
}
