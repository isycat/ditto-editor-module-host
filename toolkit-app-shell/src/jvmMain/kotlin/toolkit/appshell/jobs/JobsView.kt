package toolkit.appshell.jobs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import toolkit.text.loc
import toolkit.files.path
import toolkit.ui.Button
import toolkit.ui.EditorPopup
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.Metrics
import toolkit.ui.ProgressBar
import toolkit.ui.Theme

/**
 * The jobs sign, in a window's bar: how many jobs run, and a click opens the list of them ([JobsList]). It always holds
 * its place, dim while nothing runs, so the bar never moves as jobs come and go.
 */
@Composable
fun JobsSign(jobs: Jobs = Jobs.program, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val running = jobs.running.size
    val ended = jobs.all.size - running
    val failed = jobs.all.any { it.state == JobState.FAILED }
    val tip = when {
        running > 0 -> "{count} job running".loc(running, "{count} jobs running")
        ended > 0 -> "{count} job ended".loc(ended, "{count} jobs ended")
        else -> "No jobs".loc
    }
    Box(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                Icons.Jobs, tip, selected = open,
                tint = when {
                    failed -> Theme.colors.error
                    running > 0 -> Theme.colors.accent
                    else -> null
                },
                modifier = Modifier.testTag(JOBS_SIGN_TAG),
            ) { open = !open }
            // The count, beside the sign, while any runs; its room is kept so nothing beside it moves.
            Box(Modifier.width(14.dp), contentAlignment = Alignment.CenterStart) {
                if (running > 0) Label(running.toString(), style = Theme.type.small, color = Theme.colors.accent)
            }
        }
        if (open) EditorPopup(onDismissRequest = { open = false }, below = true) { JobsList(jobs) }
    }
}

/**
 * Every job, newest first: what it does and on what, who started it where not the person, how far it is (a bar, or a
 * band sweeping where that is not known), the step it is on, how long it has run, and Cancel; once ended, what it came
 * to, with its output a click away, and Dismiss. Ended jobs stay until dismissed.
 */
@Composable
fun JobsList(jobs: Jobs = Jobs.program, modifier: Modifier = Modifier) {
    val colors = Theme.colors
    // The clock the times read, once a second while the list shows.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(1000)
        }
    }
    Column(
        modifier.width(380.dp).clip(RoundedCornerShape(Metrics.radius)).background(colors.panelRaised)
            .border(1.dp, colors.borderStrong, RoundedCornerShape(Metrics.radius)).padding(10.dp).testTag(JOBS_LIST_TAG),
    ) {
        // The heading keeps its height whether or not Dismiss ended shows, so the rows below never move.
        Row(Modifier.heightIn(min = Metrics.headerHeight), verticalAlignment = Alignment.CenterVertically) {
            Label("Jobs".loc, style = Theme.type.heading)
            Spacer(Modifier.weight(1f))
            if (jobs.all.any { it.state != JobState.RUNNING }) Button("Dismiss ended".loc) { jobs.dismissEnded() }
        }
        Spacer(Modifier.size(8.dp))
        if (jobs.all.isEmpty()) {
            Label("No jobs. Imports, bakes, builds and exports show here as they run.".loc, color = colors.textMuted, maxLines = 3)
            return@Column
        }
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (job in jobs.all.asReversed()) JobRow(jobs, job, now)
        }
    }
}

@Composable
private fun JobRow(jobs: Jobs, job: Job, now: Long) {
    val colors = Theme.colors
    Column(Modifier.fillMaxWidth()) {
        // Its height holds as Cancel gives way to Dismiss, so the rows below do not move as a job ends.
        Row(Modifier.heightIn(min = Metrics.headerHeight), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                when (job.state) {
                    JobState.RUNNING -> Icons.Jobs
                    JobState.DONE -> Icons.Check
                    JobState.FAILED -> Icons.Error
                    JobState.CANCELLED -> Icons.Close
                },
                tint = when (job.state) {
                    JobState.RUNNING -> colors.accent
                    JobState.DONE -> colors.success
                    JobState.FAILED -> colors.error
                    JobState.CANCELLED -> colors.textMuted
                },
                size = 14.dp,
            )
            Spacer(Modifier.width(6.dp))
            Label(job.name, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            // The target takes the room the row has; it is cut short only where it does not fit.
            Label(job.target.orEmpty(), Modifier.weight(1f), color = colors.textSecondary, maxLines = 1)
            Label(duration(job.elapsed(now)), style = Theme.type.small, color = colors.textMuted)
            Spacer(Modifier.width(6.dp))
            if (job.state == JobState.RUNNING) {
                Button("Cancel".loc, enabled = !job.cancelling) { job.cancel() }
            } else {
                IconButton(Icons.Close, "Dismiss".loc, size = 22.dp) { jobs.dismiss(job) }
            }
        }
        Spacer(Modifier.size(4.dp))
        val detail = when (job.state) {
            JobState.RUNNING -> if (job.cancelling) job.step?.let { "Cancelling: stopping {step}".loc("step" to it.replaceFirstChar(Char::lowercase)) } ?: "Cancelling: stopping its work".loc
            else listOfNotNull(job.step, job.progress?.let { "${(it * 100).toInt()}%" }).joinToString("  ·  ")
            JobState.CANCELLED -> job.result?.summary?.let { "Cancelled; {summary}".loc("summary" to it) } ?: "Cancelled; nothing it began is left".loc
            else -> job.result?.summary.orEmpty()
        }
        if (job.state == JobState.RUNNING) ProgressBar(job.progress, Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            val said = if (job.source != JobSource.PERSON) "{source}: {detail}".loc("source" to job.source.title.loc, "detail" to detail) else detail
            Label(
                said, Modifier.weight(1f), style = Theme.type.small, maxLines = 2,
                color = if (job.state == JobState.FAILED) colors.error else colors.textMuted,
            )
            job.result?.output?.let { output -> Button("Show".loc, icon = Icons.Directory) { toolkit.shell.Outside.reveal(output.path) } }
        }
    }
}

/** [millis] as the list writes a job's time: "4 s", "2 min 05 s", "1 h 03 min". */
fun duration(millis: Long): String {
    val seconds = millis / 1000
    return when {
        seconds < 60 -> "{s} s".loc("s" to seconds)
        seconds < 3600 -> "{min} min {s} s".loc("min" to seconds / 60, "s" to (seconds % 60).toString().padStart(2, '0'))
        else -> "{h} h {min} min".loc("h" to seconds / 3600, "min" to (seconds / 60 % 60).toString().padStart(2, '0'))
    }
}

/** The jobs sign and its list, as a test finds them. */
const val JOBS_SIGN_TAG = "jobs-sign"
const val JOBS_LIST_TAG = "jobs-list"
