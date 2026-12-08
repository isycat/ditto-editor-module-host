package toolkit.appshell.jobs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import toolkit.text.SourceText

/**
 * Every job of a program that runs longer than about a second (import, bake, compile, build, export, index), in one
 * list (docs/ux-standards.md F14): the jobs sign ([JobsSign]) counts them and opens it. A job is started here whoever
 * starts it, a person, the command line or an agent ([JobSource]); it runs off the interface's thread, reports its
 * progress, can always be cancelled, and stays in the list once it ends until it is dismissed.
 *
 * Cancelling a job cancels its coroutine. Its work must then leave nothing half-done: it writes what it makes aside
 * and puts it in place only as it finishes ([JobContext.stage] gives a directory for that, removed where the job does not
 * finish), and undoes anything else it began in `finally`.
 */
class Jobs(
    /**
     * How long a job runs before the list shows it, in milliseconds: one that ends well sooner never shows, so the many
     * short ones (a compile after a save) leave neither a flicker in the count nor a row to dismiss (F14: jobs longer
     * than about a second). One that fails shows however short.
     */
    private val shownAfter: Long = 1000,
    /** Where jobs' work and their files' moves run: the shared pools, or one a test steps. */
    private val background: CoroutineDispatcher? = null,
) {
    private val work: CoroutineDispatcher = background ?: Dispatchers.Default
    private val files: CoroutineDispatcher = background ?: Dispatchers.IO

    /** The jobs the list shows, oldest first: those running, and those ended that are not dismissed yet. */
    val all: List<Job> get() = jobs.filter { it.shown }

    private val jobs = mutableStateListOf<Job>()

    /** The jobs running that the list shows. */
    val running: List<Job> get() = all.filter { it.state == JobState.RUNNING }

    /**
     * Starts [work] as a job named [name] (what it does, "Export"), on [target] (what it works on, a file or a directory's
     * name), started by [source], in [scope], off the interface's thread. Returns the job, already in the list.
     */
    fun start(
        name: String,
        target: String?,
        scope: CoroutineScope,
        source: JobSource = JobSource.PERSON,
        work: suspend JobContext.() -> JobResult?,
    ): Job {
        val job = Job(name, target, source, System.currentTimeMillis(), scope)
        // Its run before, ended, gives way to it: the list has one row for each job, its latest run.
        jobs.removeAll { it.state != JobState.RUNNING && it.name == name && it.target == target }
        jobs += job
        if (shownAfter <= 0) job.shown = true
        else job.showing = scope.launch {
            delay(shownAfter)
            job.shown = true
        }
        job.coroutine = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val context = JobContext(job)
            try {
                // The work, and keeping or undoing what it made, all off the interface's thread, so a program closing
                // can wait for a job to stop ([stop]) on its own.
                val result = withContext(this@Jobs.work) {
                    if (!job.begin()) throw CancellationException("cancelled before it began")
                    try {
                        val result = context.work()
                        // A job cancelled while its work could not stop keeps nothing of it. Once its output starts
                        // moving into place it finishes, so that what it says it came to is what is there.
                        ensureActive()
                        withContext(NonCancellable + files) { context.keepStaged() }
                        result
                    } catch (stopped: Throwable) {
                        withContext(NonCancellable + files) { context.undo() }
                        throw stopped
                    } finally {
                        job.stopped.complete(Unit)
                    }
                }
                job.end(JobState.DONE, result)
            } catch (cancelled: CancellationException) {
                job.end(JobState.CANCELLED, context.leaves?.let { JobResult(it) })
                throw cancelled
            } catch (failure: Exception) {
                // Work cancelled may stop by failing, as a file write the cancel interrupted: it was cancelled all the same.
                if (!isActive) {
                    job.end(JobState.CANCELLED, context.leaves?.let { JobResult(it) })
                } else {
                    job.shown = true
                    job.end(JobState.FAILED, JobResult(failure.message ?: failure::class.simpleName.orEmpty(), log = job.log.toList()))
                }
            } finally {
                job.showing?.cancel()
                // One that ended well before it would have shown never does; a failure shows however quick.
                if (!job.shown) jobs.remove(job)
            }
        }
        return job
    }

    /**
     * A job whose work runs on a thread of its own, as a compiler's: its owner says how it ended through the
     * [Tracked] returned, from any thread, and is told of Cancel by [onCancel], called once, which stops the work as it
     * can. May be called from any thread; the job joins the list on the interface's ([scope]'s).
     */
    fun track(
        name: String,
        target: String?,
        scope: CoroutineScope,
        source: JobSource = JobSource.PERSON,
        step: String? = null,
        onCancel: () -> Unit,
    ): Tracked {
        val tracked = Tracked()
        scope.launch {
            tracked.job = start(name, target, scope, source) {
                progress(null, step)
                try {
                    tracked.outcome.await()
                } catch (cancelled: CancellationException) {
                    tracked.cancelled = true
                    onCancel()
                    throw cancelled
                }
            }
        }
        return tracked
    }

    /**
     * Cancels the jobs started in [scope], and the scope, and waits up to [timeoutMillis] for each to stop and undo
     * what it began: for a program closing what they work on (a project), which must not close under them. Waits on
     * no thread but its own, so it may be called on the interface's.
     */
    fun stop(scope: CoroutineScope, timeoutMillis: Long = 10_000) {
        val stopping = jobs.toList().filter { it.scope === scope && it.state == JobState.RUNNING }
        scope.cancel()
        runBlocking {
            withTimeoutOrNull(timeoutMillis) { for (job in stopping) if (job.stopping()) job.stopped.await() }
        }
    }

    /** Takes [job], ended, out of the list. */
    fun dismiss(job: Job) {
        if (job.state != JobState.RUNNING) jobs.remove(job)
    }

    /** Takes every ended job out of the list. */
    fun dismissEnded() {
        jobs.removeAll { it.state != JobState.RUNNING }
    }

    companion object {
        /** This program's jobs: one list for all its windows. */
        val program = Jobs()
    }
}

/** A job [Jobs.track] follows: its owner ends it with [done] or [failed], and asks [cancelled] between its steps. */
class Tracked internal constructor() {
    internal val outcome = CompletableDeferred<JobResult?>()

    /** Whether Cancel stopped it: what it made then is dropped, and it ends as cancelled whatever its owner says. */
    @Volatile
    var cancelled = false
        internal set

    /** The job, once it is in the list. */
    @Volatile
    internal var job: Job? = null

    /**
     * Whether it is cancelled, or Cancel was pressed and the cancel is on its way. Asked on the interface's thread, as
     * Cancel is pressed there, it is exact: what is put in place after asking it is never cancelled under it.
     */
    val stopping: Boolean get() = cancelled || job?.cancelling == true

    /** It ended done, having come to [result]; once said, Cancel no longer reaches it. */
    fun done(result: JobResult?) {
        job?.finishing = true
        outcome.complete(result)
    }

    /** It failed, for [why]; once said, Cancel no longer reaches it. */
    fun failed(why: String) {
        job?.finishing = true
        outcome.completeExceptionally(IllegalStateException(why))
    }
}

/** Who started a job, as the list names it. */
enum class JobSource(val title: SourceText) {
    PERSON("You"),
    COMMAND_LINE("Command line"),
    AGENT("Agent"),
}

/** Where a job is. */
enum class JobState { RUNNING, DONE, FAILED, CANCELLED }

/**
 * What a job came to: a line saying so, what it made ([output], shown in its directory), and its [log], where it kept
 * one. A failure's [summary] says why.
 */
class JobResult(val summary: String, val output: Path? = null, val log: List<String> = emptyList())

/** One job of the list: what it does ([name]), on what ([target]), who started it, and how far it has come. */
class Job internal constructor(
    val name: String,
    val target: String?,
    val source: JobSource,
    val startedAt: Long,
    internal val scope: CoroutineScope,
) {
    /** Done once its work has stopped and what it made is kept or undone, from the thread it ran on. */
    internal val stopped = CompletableDeferred<Unit>()

    private var began = false
    private var stoppingNow = false

    /** Its work begins, unless [stopping] came first. */
    internal fun begin(): Boolean = synchronized(this) {
        if (stoppingNow) return false
        began = true
        true
    }

    /** It is stopping: whether its work began, and so has [stopped] to wait for. */
    internal fun stopping(): Boolean = synchronized(this) {
        stoppingNow = true
        began
    }

    /** Whether its work has come to its end, which Cancel then no longer stops ([Tracked.done]). */
    @Volatile
    internal var finishing = false

    /** What shows it once it has run a moment, cancelled as it ends. */
    internal var showing: kotlinx.coroutines.Job? = null

    /** How far it is, 0 to 1, or null where that is not known (the list then shows it busy). */
    var progress: Float? by mutableStateOf(null)
        internal set

    /** The step it is on, in a few words ("Compiling the game code"), or null. */
    var step: String? by mutableStateOf(null)
        internal set

    var state: JobState by mutableStateOf(JobState.RUNNING)
        private set

    /** When it ended, or null while it runs. */
    var endedAt: Long? by mutableStateOf(null)
        private set

    var result: JobResult? by mutableStateOf(null)
        private set

    /** Every step it went through, oldest first. */
    val log = mutableStateListOf<String>()

    internal var coroutine: kotlinx.coroutines.Job? = null

    /** Whether the list shows it: once it has run a moment ([Jobs]), or failed. */
    var shown: Boolean by mutableStateOf(false)
        internal set

    /** Whether it was cancelled and its work is still stopping: the list shows it stopping, with no Cancel. */
    var cancelling: Boolean by mutableStateOf(false)
        private set

    /** Cancels it, where it still runs: its work stops and leaves nothing half-done. */
    fun cancel() {
        if (state != JobState.RUNNING || finishing) return
        cancelling = true
        coroutine?.cancel()
    }

    /** Waits for it to end, however it ends. */
    suspend fun awaitEnd() {
        coroutine?.join()
    }

    internal fun end(state: JobState, result: JobResult?) {
        // State is set on the interface's thread: the coroutine ends in the scope it started in.
        this.state = state
        this.result = result
        cancelling = false
        endedAt = System.currentTimeMillis()
    }

    /** How long it has run, or ran, in milliseconds, as of [now]. */
    fun elapsed(now: Long = System.currentTimeMillis()): Long = (endedAt ?: now) - startedAt
}

/** What a job's work reports through: its progress and steps, and the directories it makes its output in. */
class JobContext internal constructor(private val job: Job) {
    private val undos = ArrayList<() -> Unit>()

    /**
     * Has [action] undo something the job did in place, where it does not end done: cancelled or failed, the job's
     * undos run, the latest first, off the interface's thread, so it leaves nothing it began. An asset it imported
     * is deleted again, for one.
     */
    fun onUndo(action: () -> Unit) {
        synchronized(undos) { undos += action }
    }

    internal fun undo() {
        val all = synchronized(undos) { undos.toList().asReversed().also { undos.clear() } }
        for (action in all) runCatching(action)
        dropStaged()
    }

    /**
     * What the job leaves where it is cancelled now, for work whose finished parts stay, each whole (a bake of the
     * stand-ins that ends before the navigation's): the list says so in place of "nothing it began is left".
     */
    @Volatile
    var leaves: String? = null

    /** Whether the job was cancelled: work that blocks rather than suspends asks this between its steps and stops. */
    val isCancelled: Boolean get() = job.coroutine?.isCancelled == true

    /** Says how far the job is ([fraction] 0 to 1, or null where not known) and, where given, the [step] it is on. */
    fun progress(fraction: Float?, step: String? = null) {
        java.awt.EventQueue.invokeLater {
            job.progress = fraction?.coerceIn(0f, 1f)
            if (step != null && step != job.step) {
                job.step = step
                job.log += step
            }
        }
    }

    /**
     * Where a job makes one output aside: [made] in a directory of its own ([directory], `.job-*`) on the same disk as
     * [destination], which the job holds locked while it runs, so another program sweeping stale ones leaves it. As
     * the job finishes, [made] goes in [destination]'s place, or, where not [whole], each thing in it into [destination].
     */
    private class Staged(val directory: Path, val destination: Path, val whole: Boolean) {
        val made: Path = Files.createDirectory(directory.resolve("made"))
        private val lock = FileChannel.open(directory.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE)

        init {
            lock.tryLock() ?: throw IllegalStateException("$directory is in use")
        }

        /** Each thing made, and where it goes. */
        fun moves(): List<Pair<Path, Path>> = if (whole) listOf(made to destination)
        else Files.list(made).use { it.toList() }.map { it to destination.resolve(it.fileName.toString()) }

        fun release() = lock.close()
    }

    private val staged = ArrayList<Staged>()

    /**
     * A new empty directory for the job to make [destination] in. As the job finishes, it takes [destination]'s place
     * (what was there before goes); where the job fails or is cancelled it is removed and [destination] is left as it
     * was. Nothing half-made is ever at [destination].
     */
    fun stage(destination: Path): Path {
        val target = destination.toAbsolutePath().normalize()
        return staged(target.parent, target, whole = true)
    }

    /**
     * A new empty directory for the job to make things in that go into [directory], which may hold others (a directory of
     * builds): as the job finishes, each thing made takes the place of the one of its name in [directory]. Where the job
     * fails or is cancelled, the things made are removed and [directory] is left as it was.
     */
    fun stageInto(directory: Path): Path {
        val target = directory.toAbsolutePath().normalize()
        // Inside the directory, so each thing moves into place on the same disk, whole, as one rename.
        return staged(target, target, whole = false)
    }

    private fun staged(beside: Path, destination: Path, whole: Boolean): Path {
        Files.createDirectories(beside)
        sweep(beside)
        val stage = Staged(Files.createTempDirectory(beside, PREFIX), destination, whole)
        synchronized(staged) { staged += stage }
        return stage.made
    }

    /**
     * Puts everything made in place, or nothing: each destination moves aside first, then each thing made in; where a
     * move fails, those done are undone, what was there goes back, and the failure is the job's.
     */
    internal fun keepStaged() = synchronized(staged) {
        val asides = ArrayList<Pair<Path, Path>>()
        val placed = ArrayList<Pair<Path, Path>>()
        try {
            for (stage in staged) {
                val aside = Files.createDirectory(stage.directory.resolve("aside"))
                for ((_, destination) in stage.moves()) {
                    if (!Files.exists(destination)) continue
                    val moved = aside.resolve(destination.fileName.toString())
                    Files.move(destination, moved, StandardCopyOption.ATOMIC_MOVE)
                    asides += destination to moved
                }
            }
            for (stage in staged) for ((made, destination) in stage.moves()) {
                Files.move(made, destination, StandardCopyOption.ATOMIC_MOVE)
                placed += made to destination
            }
        } catch (failure: Exception) {
            for ((made, destination) in placed.asReversed()) runCatching { Files.move(destination, made, StandardCopyOption.ATOMIC_MOVE) }
            for ((destination, moved) in asides.asReversed()) runCatching { Files.move(moved, destination, StandardCopyOption.ATOMIC_MOVE) }
            throw failure
        }
        for (stage in staged) {
            stage.release()
            stage.directory.toFile().deleteRecursively()
        }
        staged.clear()
    }

    internal fun dropStaged() = synchronized(staged) {
        for (stage in staged) {
            stage.release()
            stage.directory.toFile().deleteRecursively()
        }
        staged.clear()
    }

    private companion object {
        const val PREFIX = ".job-"
        const val LOCK = "job.lock"

        /**
         * Removes the staging directories in [directory] that no job holds: those of a program that stopped mid-job, which
         * nothing else would remove.
         */
        fun sweep(directory: Path) {
            val stale = Files.list(directory).use { entries -> entries.filter { it.fileName.toString().startsWith(PREFIX) && Files.isDirectory(it) }.toList() }
            for (left in stale) {
                val free = runCatching {
                    FileChannel.open(left.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { it.tryLock()?.also { lock -> lock.release() } != null }
                }.getOrDefault(false)
                if (free) left.toFile().deleteRecursively()
            }
        }
    }
}
