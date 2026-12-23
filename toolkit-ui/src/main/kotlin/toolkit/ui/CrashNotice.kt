package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import toolkit.text.loc

/**
 * Says, as a program opens, that its last run crashed, what happened and where the report is: [summary] in a line,
 * [directory] with the report, every thread's stack and the minidump, and how many [others] crashes were reported before
 * it. The directory opens in the file manager, its path goes to the clipboard to pass on, or the crash is submitted
 * online ([sending], no button where null).
 */
@Composable
fun CrashNotice(program: String, time: LocalDateTime, summary: String, directory: Path, others: Int, sending: CrashSending? = null, onClose: () -> Unit) {
    toolkit.ui.host.AppDialog(
        onCloseRequest = onClose,
        title = "{program} crashed".loc("program" to program.loc),
        resizable = false,
        // It says what happened and blocks nothing: the window it opens over still works, and closes the program as asked
        // (a modal notice left a close request, the window's own or the system's, unanswered: 12-16).
        modal = false,
        state = androidx.compose.ui.window.rememberDialogState(position = OffScreen.dialogPosition, size = scaled(DpSize(600.dp, 320.dp))),
        onPreviewKeyEvent = { event ->
            when {
                event.type != KeyEventType.KeyDown -> false
                event.key == Key.Escape || event.key == Key.Enter || event.key == Key.NumPadEnter -> true.also { onClose() }
                else -> false
            }
        },
    ) {
        TitleBar(Theme.colors.panel)
        CrashNoticeContent(program, time, summary, directory, others, sending, onClose)
    }
}

/** What [CrashNotice] says, below its title bar: drawn apart from the dialog too, as its guide's picture is. */
@Composable
fun CrashNoticeContent(program: String, time: LocalDateTime, summary: String, directory: Path, others: Int, sending: CrashSending? = null, onClose: () -> Unit) {
    EditorTheme {
        CrashCard(
            program, CrashShown(time.format(WHEN), summary, directory.toString(), others), sending,
            copy = { SystemClipboard.put(it) }, reveal = { toolkit.shell.Outside.reveal(Path.of(it)) }, onClose = onClose,
        )
    }
}

private val WHEN = DateTimeFormatter.ofPattern("'at' HH:mm, d MMMM")

/** A crash's time as its report sent online says it. */
private val SENT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * Shows [program]'s crashes since it last ran ([toolkit.crash.Crashes.unseen]) once a process, the newest with how
 * many others there are, and marks them seen as it closes. Nothing shows off the screen or in a capture, which a check
 * runs, and such a run leaves the reports to be shown to the person. The newest is submitted online as F12's reports are,
 * where the person says so and the program files any
 * ([toolkit.bugs.BugFiling.source]): opened in their browser, to look over first.
 */
@Composable
fun LastCrashNotice(program: String) {
    var reports by remember { mutableStateOf(LastCrash.take()) }
    val newest = reports?.firstOrNull() ?: return
    val close = {
        reports?.forEach { it.markSeen() }
        reports = null
    }
    // Asked for once more as the window's effects have run: a program may say where its reports come from in one.
    var source by remember { mutableStateOf(toolkit.bugs.BugFiling.source) }
    LaunchedEffect(Unit) { source = toolkit.bugs.BugFiling.source }
    val scope = rememberCoroutineScope()
    val sending = remember(source) {
        source?.let { from ->
            CrashSending(scope, onSent = close) {
                val files = listOf(toolkit.crash.CrashReport.REPORT, toolkit.crash.CrashReport.JAVA_THREADS).associateWith(newest::text).filterValues { it.isNotEmpty() }
                toolkit.bugs.defaultCrashSubmitter().submit(toolkit.bugs.CrashFiling(newest.summary, newest.time.format(SENT), files), from)
            }
        }
    }
    CrashNotice(program, newest.time, newest.summary, newest.dir, reports!!.size - 1, sending, close)
}

/** The crashes shown as a program opens: taken once a process, by the first window that asks. */
private object LastCrash {
    private var taken = false

    @Synchronized
    fun take(): List<toolkit.crash.CrashReport>? {
        if (taken || OffScreen.running) return null
        taken = true
        return toolkit.crash.Crashes.unseen().takeIf { it.isNotEmpty() }
    }
}
