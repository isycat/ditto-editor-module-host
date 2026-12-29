package toolkit.crash

/**
 * Crash reports for every program on the toolkit, on the JVM and natively alike (docs/native-services.md, part 2).
 * [install] at the start of `main`, and whatever ends the process leaves a report in its directory, with no tool or
 * system setting outside it: a crash in native code is caught in the process by the native handler, which writes what
 * happened and where, every thread's native stack and what the program was doing ([context]); a process killed outright
 * leaves its breadcrumbs, which the next launch gathers into a report; an exception that ends the program is reported
 * through [exception]. A run that ends well ([ended]) leaves nothing.
 */
expect object Crashes {
    /** What the program is doing, kept for the report of a crash. Written to before [install] too. */
    val context: CrashContext

    /** Whether the native handler is in place, catching crashes in native code. */
    val native: Boolean

    /**
     * Installs crash reporting for the program [app] (as `ide`, `editor` or a game's name), reporting into its own
     * directory of reports, after gathering what earlier runs left there. Idempotent; returns whether the native handler
     * is in place. Crash reporting never keeps a program from starting: where its directory cannot be used, the program
     * runs without it and says so.
     */
    fun install(app: String): Boolean

    /**
     * Ends the run cleanly, once the program's own teardown is done: the run is marked as ended well and its directory
     * removed. Its breadcrumbs live on in memory, where a crash later in the process's end still finds them.
     */
    fun ended()

    /**
     * Reports [failure] on the calling thread. One that [ends] the program is its crash report, shown on the next
     * launch; others are kept, already seen, as a record.
     */
    fun exception(failure: Throwable, ends: Boolean = true)

    /**
     * The address of a C function, `void (const char *reason)`, that reports the reason, in UTF-8, with every thread's
     * stack, then ends the process: for a native library that would end it itself. Rust's abort (a panic that cannot unwind,
     * memory it cannot do without) passes every handler on Windows, so the library's panic hook calls this instead where it is
     * to end the program. 0 where there is no native handler.
     */
    val aborts: Long

    /** Ends the process with a crash of [kind], to see that it is reported. Needs [install]. */
    fun crashOnPurpose(kind: CrashKind)
}

/** A crash made on purpose, to see that crashes are reported ([Crashes.crashOnPurpose]). */
enum class CrashKind(internal val code: Int) {
    /** A call through a null function pointer on this thread: a jump to address 0, as a freed callback makes. */
    NullCall(1),

    /** A write to address 0 on a thread of native code's own, which the runtime did not start. */
    NullWriteOnNativeThread(2),

    /** A call through a null function pointer on a thread of native code's own. */
    NullCallOnNativeThread(3),

    /** abort(), as a failed assertion in native code calls. */
    Abort(4),
}
