package toolkit.appshell.jobs

import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.Progress
import com.isycat.compose.ditto.Tone
import toolkit.text.loc
import toolkit.ui.Notice

/**
 * [job] as the program's notice, for one the person waits for, as an export: under way with its bar and Cancel; done,
 * what it came to with its output a click away, gone by itself; failed, why, with [again] to run it again.
 */
class JobNotice(private val job: Job, private val again: (() -> Unit)? = null) : Notice {
    override val text: String get() = when (job.state) {
        JobState.RUNNING -> listOfNotNull(job.name, job.target).joinToString(" ")
        JobState.DONE -> job.result?.summary?.takeIf { it.isNotEmpty() } ?: "{job} is done".loc("job" to job.name)
        JobState.FAILED -> "{job} did not finish".loc("job" to job.name)
        JobState.CANCELLED -> "{job} was cancelled".loc("job" to job.name)
    }

    override val about: String get() = when (job.state) {
        JobState.RUNNING -> job.step.orEmpty()
        JobState.DONE -> job.result?.output?.text.orEmpty()
        JobState.FAILED -> job.result?.summary.orEmpty()
        JobState.CANCELLED -> job.result?.summary ?: "Nothing it began is left".loc
    }

    override val tone: Tone get() = when (job.state) {
        JobState.DONE -> Tone.Good
        JobState.FAILED -> Tone.Failed
        else -> Tone.Quiet
    }

    override val progress: Progress? get() = if (job.state == JobState.RUNNING) Progress(job.progress) else null

    override val goes: Boolean get() = job.state == JobState.DONE || job.state == JobState.CANCELLED

    override val actions: List<NoticeAction> get() = when (job.state) {
        JobState.RUNNING -> if (job.cancelling) emptyList() else listOf(NoticeAction("Cancel".loc) { job.cancel() })
        JobState.DONE -> listOfNotNull(job.result?.output?.let { output -> NoticeAction("Show".loc) { reveal(output) } })
        JobState.FAILED -> listOfNotNull(again?.let { NoticeAction("Try again".loc, ButtonKind.Text, it) })
        JobState.CANCELLED -> emptyList()
    }
}
