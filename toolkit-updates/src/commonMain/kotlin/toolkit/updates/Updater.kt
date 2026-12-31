package toolkit.updates

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * A program's updates, from its own signed GitHub releases (docs/updates.md). It finds a newer version, brings it in and
 * starts it; whether to ask, when, and in what words is the program's.
 *
 * ```
 * val updater = Updater(UpdaterConfig("isycat/emoshi", publicKey = "3fa9…"), program = "emoshi", version = "1.0.0")
 *
 * fun main() {
 *     updater.start()                       // first thing
 *     …
 *     val update = updater.check()          // null: nothing newer
 *     if (update?.install() == true) {      // there from the next start on
 *         updater.restart()                 // or now
 *     }
 * }
 * ```
 *
 * Whatever goes wrong, the program that runs stays in its place and goes on. On a phone, in a browser and in a run from a
 * build there is never anything newer, so common code calls it without asking where it is.
 *
 * [program] is the program's id, which its releases are signed for, and [version] the one that runs, as "1.4.0"
 * ([UpdaterConfig.version] where that names one). [log] hears, in a line each, what was done and why something was not.
 */
class Updater internal constructor(private val machine: Machine?) {
    constructor(config: UpdaterConfig, program: String, version: String? = null, log: (String) -> Unit = {}) :
        this(machineOf(config, program, config.version ?: version, log))

    /** Whether this program can be updated at all: it is a desktop's, runs from one file (on a Mac its bundle), and has a version. */
    val canUpdate: Boolean get() = machine?.canUpdate == true

    /**
     * Called first thing in `main`, before any window and before anything of the person's is read. Mostly it does nothing.
     * It ends the run where that was only a look at whether this new version starts, or where this version did not get going
     * three times over, the one before it then put back and started with [arguments]; and after a [restart] it waits until
     * the program that asked for it is gone.
     *
     * A version that has run [settles] long has got going; where null, the program says so itself ([runsWell]).
     */
    fun start(arguments: List<String> = emptyList(), settles: Duration? = 10.seconds) {
        machine?.start(arguments, settles)
    }

    /** Says that this version got going, so the one before it can go: for a program that is done sooner than [start] sees that by itself. */
    fun runsWell() {
        machine?.runsWell()
    }

    /** Looks for a newer version, signed by the program's maker; null where there is none, or none can be had now. Downloads nothing of it. */
    suspend fun check(): Update? = machine?.check()

    /**
     * Starts the program anew, as the version now in its place, with [arguments], and ends this run at once: what is to be
     * saved is saved before. Returns only where it could not be started.
     */
    fun restart(arguments: List<String> = emptyList()) {
        if (startAnew(arguments)) machine?.end()
    }

    /** Starts the program anew as [restart] does, but leaves this run to end by itself, which the new one waits for: false where it could not be started. */
    fun startAnew(arguments: List<String> = emptyList()): Boolean = machine?.startAnew(arguments) == true
}

/** A newer version, known to be the program's maker's ([Updater.check]). A program makes one itself only to test or draw what it shows of it, [bring] standing in for the download. */
class Update internal constructor(
    /** Its version, as "1.4.0". */
    val version: String,
    private val bring: suspend ((Float) -> Unit, (UpdateStep) -> Unit) -> UpdateProblem?,
) {
    constructor(version: String, bring: suspend ((Float) -> Unit) -> UpdateProblem?) : this(version, { progress, _ -> bring(progress) })

    /** Why the last [install] did not put it in place; null where it did, or none was asked for. */
    var problem: UpdateProblem? = null
        private set

    /**
     * Downloads it, checks it, and puts it in the program's place, [progress] told how much is downloaded, from 0 to 1. The
     * program that runs goes on as it is, and the next start is the new version. False where it could not be ([problem]).
     */
    suspend fun install(progress: (Float) -> Unit = {}): Boolean = install({}, progress)

    /** Installs it as the other does, [step] told what is being done, as each step begins: what follows the download can take minutes on a busy machine. */
    suspend fun install(step: (UpdateStep) -> Unit, progress: (Float) -> Unit): Boolean {
        problem = bring(progress, step)
        return problem == null
    }
}

/** What is being done to put a new version in place. */
enum class UpdateStep {
    /** It is downloaded and checked. */
    DOWNLOADING,

    /** It is started once where nobody sees it, to know that it starts here: the first start of all, in which the system may look it over too. */
    TRYING,

    /** It takes the program's place. */
    REPLACING,
}

/** Why a new version was not put in place. */
enum class UpdateProblem {
    /** The download stopped. */
    OFFLINE,

    /** What was downloaded is not what the program's maker released. */
    DAMAGED,

    /** It does not start here; it is not offered again. */
    DOES_NOT_START,

    /** The disk is full, or something holds the program's file. */
    NOT_IN_PLACE,
}

/** What [Updater] does on a system whose programs update themselves. */
internal interface Machine {
    val canUpdate: Boolean
    fun start(arguments: List<String>, settles: Duration?)
    fun runsWell()
    suspend fun check(): Update?
    fun startAnew(arguments: List<String>): Boolean
    fun end()
}

/** This system's; null where programs get their new versions another way. */
internal expect fun machineOf(config: UpdaterConfig, program: String, version: String?, log: (String) -> Unit): Machine?
