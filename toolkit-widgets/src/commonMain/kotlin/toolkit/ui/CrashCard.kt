package toolkit.ui

import com.isycat.compose.ditto.Button as DittoButton
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DialogWidth
import com.isycat.compose.ditto.DialogFrame
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.AnswerRow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import toolkit.text.SourceText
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

/** The cause of a run that was killed, as its launcher saw it end (toolkit-crash's gathering writes it). */
private const val KILLED: SourceText = "the process ended without running its shutdown: {how}"

/**
 * A crash's cause ([CrashShown.summary], as its report says it in English) in the language in use, where the language
 * has it: the whole sentence, or [KILLED] around how the system says the run ended. Any other, as an exception's
 * message, reads as it is; so does one with braces doubled, which a text's placeholders would lose.
 */
private fun causeShown(summary: String): String {
    if ("{{" in summary || "}}" in summary) return summary
    val whole = summary.loc
    val start = KILLED.removeSuffix("{how}")
    return if (whole == summary && summary.startsWith(start)) KILLED.loc("how" to summary.removePrefix(start)) else whole
}

/**
 * The notice of [crash], as the dialog it is: its directory's path copied ([copy]) or shown in the file manager
 * ([reveal]), and the crash submitted ([sending], none where the program sends none). Escape or Enter closes it.
 */
@Composable
fun CrashCard(program: String, crash: CrashShown, sending: CrashSending?, copy: (String) -> Unit, reveal: (String) -> Unit, onClose: () -> Unit) {
    val quiet = Ditto.colors.onSurfaceVariant
    DialogFrame(
        "{program} closed unexpectedly".loc("program" to program.loc), onClose, Modifier.width(DialogWidth.Form), closes = true, onEnter = onClose,
        mark = { com.isycat.compose.ditto.Icon(DittoIcons.Error, null, size = 24.dp, tint = Ditto.colors.error) },
        foot = {
            AnswerRow("Close".loc, onClose, gap = 8.dp) {
                DittoButton("Copy the path".loc, { copy(crash.directory) }, kind = ButtonKind.Text)
                Spacer(Modifier.weight(1f))
                DittoButton("Show the report".loc, { reveal(crash.directory) }, icon = DittoIcons.FolderOpen)
                if (sending != null) DittoButton(if (sending.sending) "Opening your browser…".loc else "Submit report".loc, sending::start, enabled = !sending.sending)
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 4.dp), Arrangement.spacedBy(10.dp)) {
            Text("Its last run ended {time}: {summary}".loc("time" to crash.time, "summary" to causeShown(crash.summary)), color = Ditto.colors.onSurface, lines = 4)
            Text("The report, with every thread's stack and what the program was doing, is in this directory:".loc, color = quiet, lines = 2)
            // The directory of reports on one line and the report's own directory below it: a path has no spaces to wrap
            // at, so as one line it would break at its drive's colon and lose its end, the part that names the run.
            SelectionContainer(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Ditto.colors.surfaceLowest).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Column {
                    val path = crash.directory
                    val cut = path.lastIndexOfAny(charArrayOf('/', '\\')) + 1
                    if (cut in 1 until path.length) Text(path.substring(0, cut), style = Ditto.type.code)
                    Text(path.substring(if (cut < path.length) cut else 0), style = Ditto.type.code)
                }
            }
            val failed = sending?.failed
            if (failed != null) Text("The crash report could not be submitted: {why}".loc("why" to failed), color = Ditto.colors.warning, lines = 2)
            else if (crash.others > 0) Text(
                "An earlier crash's report is beside it, not shown before.".loc(crash.others, "{count} earlier crashes' reports are beside it, not shown before."),
                style = Ditto.type.caption, color = quiet, lines = 2,
            )
            if (sending != null) Text(
                "Submit this report to dittoSPACE? It uploads the error, stack traces and recent log lines, with the file names and paths in them. Your user name is taken out of the paths. It becomes a task only once you file it in the browser.".loc,
                color = quiet, lines = 4,
            )
        }
    }
}

/** The notice of [crash] over the window. */
@Composable
fun CrashLayer(program: String, crash: CrashShown, sending: CrashSending?, copy: (String) -> Unit, reveal: (String) -> Unit, onClose: () -> Unit) =
    OverWindow { CrashCard(program, crash, sending, copy, reveal, onClose) }
