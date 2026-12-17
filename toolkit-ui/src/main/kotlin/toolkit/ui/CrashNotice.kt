package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
 * it. The directory opens in the file manager, or its path goes to the clipboard to pass on.
 */
@Composable
fun CrashNotice(program: String, time: LocalDateTime, summary: String, directory: Path, others: Int, onClose: () -> Unit) {
    toolkit.ui.host.AppDialog(
        onCloseRequest = onClose,
        title = "{program} crashed".loc("program" to program),
        resizable = false,
        // It says what happened and blocks nothing: the window it opens over still works, and closes the program as asked
        // (a modal notice left a close request, the window's own or the system's, unanswered: 12-16).
        modal = false,
        state = androidx.compose.ui.window.rememberDialogState(position = OffScreen.dialogPosition, size = scaled(DpSize(560.dp, 270.dp))),
        onPreviewKeyEvent = { event ->
            when {
                event.type != KeyEventType.KeyDown -> false
                event.key == Key.Escape || event.key == Key.Enter || event.key == Key.NumPadEnter -> true.also { onClose() }
                else -> false
            }
        },
    ) {
        TitleBar(Theme.colors.panel)
        CrashNoticeContent(program, time, summary, directory, others, onClose)
    }
}

/** What [CrashNotice] says, below its title bar: drawn apart from the dialog too, as its guide's picture is. */
@Composable
fun CrashNoticeContent(program: String, time: LocalDateTime, summary: String, directory: Path, others: Int, onClose: () -> Unit) {
    EditorTheme {
        Column(Modifier.fillMaxSize().background(Theme.colors.panel).padding(18.dp)) {
            Label("{program} closed unexpectedly".loc("program" to program), style = Theme.type.heading)
            Spacer(Modifier.height(8.dp))
            Label(
                "Its last run ended {time}: {summary}".loc("time" to time.format(WHEN), "summary" to summary),
                style = Theme.type.body, color = Theme.colors.textSecondary, maxLines = 3,
            )
            Spacer(Modifier.height(10.dp))
            Label(
                "The report, with every thread's stack and what the program was doing, is in this directory:".loc,
                style = Theme.type.body, color = Theme.colors.textSecondary, maxLines = 2,
            )
            Spacer(Modifier.height(4.dp))
            // The directory of reports on one line and the report's own directory below it: a path has no spaces to wrap
            // at, so as one line it would break at its drive's colon and lose its end, the part that names the run.
            SelectionContainer {
                Column {
                    val path = directory.toString()
                    val cut = path.lastIndexOfAny(charArrayOf('/', '\\')) + 1
                    if (cut in 1 until path.length) Label(path.substring(0, cut), style = Theme.type.mono, maxLines = 1)
                    Label(path.substring(if (cut < path.length) cut else 0), style = Theme.type.mono, maxLines = 1)
                }
            }
            if (others > 0) {
                Spacer(Modifier.height(10.dp))
                Label(
                    "An earlier crash's report is beside it, not shown before.".loc(others, "{count} earlier crashes' reports are beside it, not shown before."),
                    style = Theme.type.body, color = Theme.colors.textSecondary, maxLines = 2,
                )
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button("Copy the path".loc) { SystemClipboard.put(directory.toString()) }
                Spacer(Modifier.width(8.dp))
                Button("Show the report".loc, icon = Icons.Directory) { toolkit.shell.Outside.reveal(directory) }
                Spacer(Modifier.width(8.dp))
                Button("Close".loc, primary = true, onClick = onClose)
            }
        }
    }
}

private val WHEN = DateTimeFormatter.ofPattern("'at' HH:mm, d MMMM")

/**
 * Shows [program]'s crashes since it last ran ([toolkit.crash.Crashes.unseen]) once a process, the newest with how
 * many others there are, and marks them seen as it closes. Nothing shows off the screen or in a capture, which a check
 * runs, and such a run leaves the reports to be shown to the person.
 */
@Composable
fun LastCrashNotice(program: String) {
    var reports by remember { mutableStateOf(LastCrash.take()) }
    val newest = reports?.firstOrNull() ?: return
    CrashNotice(program, newest.time, newest.summary, newest.dir, reports!!.size - 1) {
        reports?.forEach { it.markSeen() }
        reports = null
    }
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
