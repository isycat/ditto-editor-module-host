package toolkit.appshell.jobs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.isycat.compose.ditto.Job as ShownJob
import com.isycat.compose.ditto.JobsList as DittoJobsList
import com.isycat.compose.ditto.JobsSign as DittoJobsSign
import kotlinx.coroutines.delay
import toolkit.text.loc

/**
 * The jobs sign, for a window's bar or status line: the job that runs with its bar, or how many do, and a click opens the
 * list of them ([JobsList]). Where none runs it names the last that failed, until that is dismissed; one that is done
 * leaves the sign and waits in the list (from compose-lib 1.0.51).
 */
@Composable
fun JobsSign(jobs: Jobs = Jobs.program, modifier: Modifier = Modifier) =
    DittoJobsSign(shown(jobs), modifier.testTag(JOBS_SIGN_TAG), jobs::dismissEnded)

/**
 * Every job, newest first: what it does and on what, who started it where not the person, how far it is, the step it is
 * on, how long it has run, and Stop; once ended, what it came to, with its output a click away, and Dismiss. Ended jobs
 * stay until dismissed.
 */
@Composable
fun JobsList(jobs: Jobs = Jobs.program, modifier: Modifier = Modifier) =
    DittoJobsList(shown(jobs), modifier.testTag(JOBS_LIST_TAG), jobs::dismissEnded)

/** [jobs] as the design's list shows them, oldest first. */
@Composable
private fun shown(jobs: Jobs): List<ShownJob> {
    // The clock the times read, once a second while any runs.
    var now by remember { mutableLongStateOf(nowMillis()) }
    val busy = jobs.running.isNotEmpty()
    LaunchedEffect(busy) {
        while (busy) {
            now = nowMillis()
            delay(1000)
        }
    }
    return jobs.all.asReversed().map { it.shown(jobs, now) }
}

private fun Job.shown(jobs: Jobs, now: Long): ShownJob {
    val running = state == JobState.RUNNING
    val ran = duration(elapsed(now))
    val summary = result?.summary.orEmpty()
    val came = when (state) {
        JobState.RUNNING -> if (cancelling) step?.let { "Cancelling: stopping {step}".loc("step" to it.replaceFirstChar(Char::lowercase)) } ?: "Cancelling: stopping its work".loc
        else listOfNotNull(step, ran).joinToString("  ·  ")
        JobState.CANCELLED -> result?.summary?.let { "Cancelled; {summary}".loc("summary" to it) } ?: "Cancelled; nothing it began is left".loc
        else -> summary
    }
    val about = if (source != JobSource.PERSON) "{source}: {detail}".loc("source" to source.title.loc, "detail" to came) else came
    return ShownJob(
        name = listOfNotNull(name, target).joinToString(" "),
        state = when (state) {
            JobState.RUNNING -> ShownJob.State.Running
            JobState.DONE -> ShownJob.State.Done
            JobState.FAILED -> ShownJob.State.Failed
            JobState.CANCELLED -> ShownJob.State.Stopped
        },
        share = progress, why = about, at = if (running) "" else ran, about = about,
        onStop = { cancel() }.takeIf { running && !cancelling },
        onOpen = result?.output?.let { output -> { reveal(output) } },
        onDismiss = { jobs.dismiss(this) }.takeIf { !running },
    )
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
