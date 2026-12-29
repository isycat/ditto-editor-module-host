package com.isycat.editormodule.frame

/**
 * The system ends the program (a log-off, a shutdown, SIGTERM), as its window hears it: [holds] where the system asks
 * first, then [now]. Each system's own half calls them on the main thread (SystemEnd.<system>.kt).
 */
internal class SystemEnd(
    /** What the program does in the time it has ([OwnWindow.onSystemEnd]), as it stands now; null where it said nothing. */
    private val work: () -> (() -> Unit)? = { null },
    /** Why it is not to end yet ([OwnWindow.holdsSystemEnd]); null where it may. */
    private val holding: () -> String? = { null },
) {
    private var over = false

    /** Whether the program said what it does then, so that it may end without the person being asked. */
    val heard: Boolean get() = over || work() != null

    /** Why the program is not to end yet; null where it may, also where it failed to say. */
    fun holds(): String? = if (over) null else runCatching(holding).getOrElse {
        println("the program could not say whether it may end: ${it.stackTraceToString()}")
        null
    }

    /**
     * Has the program do what it does as it ends, once however often the system says so, then marks its run as ended well:
     * the next start tells of no crash. Work that fails is told as one. When this returns, the system may end the process.
     */
    fun now() {
        if (over) return
        over = true
        RunEnd.asked(RunEnd.SYSTEM)
        try {
            work()?.invoke()
        } catch (failure: Throwable) {
            RunCrashes.failed(failure)
        }
        RunCrashes.ended()
    }
}
