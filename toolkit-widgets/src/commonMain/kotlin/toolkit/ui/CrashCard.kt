package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import toolkit.text.loc

/**
 * A crash an earlier run left, as the notice of it says it: [summary] in a line, the [time] it ended as the person reads
 * it, the [directory] its report is in, and how many [others] were reported before it.
 */
class CrashShown(val time: String, val summary: String, val directory: String, val others: Int)

/**
 * Submits a crash online ([send], as `toolkit.bugs.CrashSubmitter` does, which returns once it is open in the browser)
 * as the notice's button is pressed: away from the interface's thread, once at a time, [onSent] told where it went well.
 */
class CrashSending(private val scope: CoroutineScope, private val onSent: () -> Unit, private val send: () -> Unit) {
    var sending: Boolean by mutableStateOf(false)
        private set

    /** Why it could not be submitted; null where nothing failed. */
    var failed: String? by mutableStateOf(null)
        private set

    fun start() {
        if (sending) return
        sending = true
        failed = null
        scope.launch {
            val result = filing { runCatching(send) }
            sending = false
            result.fold({ onSent() }, { failed = it.message ?: it::class.simpleName.orEmpty() })
        }
    }
}

/**
 * What the notice of [crash] says, and its buttons: its directory's path copied ([copy]) or shown in the file manager
 * ([reveal]), and the crash submitted ([sending], none where the program sends none).
 */
@Composable
fun CrashCard(program: String, crash: CrashShown, sending: CrashSending?, copy: (String) -> Unit, reveal: (String) -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Theme.colors.panel).padding(18.dp)) {
        Label("{program} closed unexpectedly".loc("program" to program.loc), style = Theme.type.heading)
        Spacer(Modifier.height(8.dp))
        Label(
            "Its last run ended {time}: {summary}".loc("time" to crash.time, "summary" to crash.summary),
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
                val path = crash.directory
                val cut = path.lastIndexOfAny(charArrayOf('/', '\\')) + 1
                if (cut in 1 until path.length) Label(path.substring(0, cut), style = Theme.type.mono, maxLines = 1)
                Label(path.substring(if (cut < path.length) cut else 0), style = Theme.type.mono, maxLines = 1)
            }
        }
        val failed = sending?.failed
        if (failed != null) {
            Spacer(Modifier.height(10.dp))
            Label("The crash report could not be submitted: {why}".loc("why" to failed), style = Theme.type.body, color = Theme.colors.warning, maxLines = 2)
        } else if (crash.others > 0) {
            Spacer(Modifier.height(10.dp))
            Label(
                "An earlier crash's report is beside it, not shown before.".loc(crash.others, "{count} earlier crashes' reports are beside it, not shown before."),
                style = Theme.type.body, color = Theme.colors.textSecondary, maxLines = 2,
            )
        }
        Spacer(Modifier.weight(1f))
        if (sending != null) {
            Label(
                "Submit this report to dittoSPACE? It uploads the error, stack traces and recent log lines, with the file names and paths in them. Your user name is taken out of the paths. It becomes a task only once you file it in the browser.".loc,
                style = Theme.type.body, color = Theme.colors.text, maxLines = 3,
            )
            Spacer(Modifier.height(10.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button("Copy the path".loc) { copy(crash.directory) }
            Spacer(Modifier.width(8.dp))
            Button("Show the report".loc, icon = Icons.Directory) { reveal(crash.directory) }
            if (sending != null) {
                Spacer(Modifier.width(8.dp))
                Button(if (sending.sending) "Opening your browser…".loc else "Submit report".loc, enabled = !sending.sending) { sending.start() }
            }
            Spacer(Modifier.width(8.dp))
            Button("Close".loc, primary = true, onClick = onClose)
        }
    }
}

/** The notice of [crash] over the window, for a program whose dialogs are layers of its one window; Escape or Enter closes it. */
@Composable
fun CrashLayer(program: String, crash: CrashShown, sending: CrashSending?, copy: (String) -> Unit, reveal: (String) -> Unit, onClose: () -> Unit) {
    val keys = { event: androidx.compose.ui.input.key.KeyEvent ->
        val closes = event.type == KeyEventType.KeyDown && (event.key == Key.Escape || event.key == Key.Enter || event.key == Key.NumPadEnter)
        if (closes) onClose()
        closes
    }
    widgetPlatform.Popup(WholeWindow, onDismissRequest = null, focusable = true, onPreviewKeyEvent = keys) {
        Box(Modifier.fillMaxSize().background(Theme.colors.scrim).pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(600.dp, 310.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, Theme.colors.borderStrong, RoundedCornerShape(8.dp))) {
                CrashCard(program, crash, sending, copy, reveal, onClose)
            }
        }
    }
}
